package net.hollowcube.apiserver.obstacle;

import net.hollowcube.apiserver.db.ApiDatabase;
import net.hollowcube.ipc.Blob;
import net.hollowcube.ipc.map.MapDifficulty;
import net.hollowcube.ipc.map.MapQuality;
import net.hollowcube.ipc.obstacle.ObstacleAttempt;
import net.hollowcube.ipc.obstacle.ObstacleInfo;
import net.hollowcube.ipc.obstacle.ObstacleReview;
import net.hollowcube.ipc.obstacle.ObstacleSubmission;
import net.hollowcube.ipc.obstacle.RaceLayout;
import net.hollowcube.ipc.obstacle.RaceResult;
import net.hollowcube.sqlgen.testing.TestDb;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ObstacleServiceImplTest {

    @RegisterExtension
    static final TestDb TEST_DB = TestDb.of("../../modules/api/src/main/sql/migrations");

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID MOD = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000003");

    private static final ObstacleReview ACCEPT = new ObstacleReview(
        ObstacleReview.Verdict.ACCEPT,
        MapQuality.GOOD,
        MapDifficulty.HARD
    );
    private static final ObstacleReview DENY = new ObstacleReview(
        ObstacleReview.Verdict.DENY,
        MapQuality.UNRATED,
        MapDifficulty.UNRATED
    );

    private static final ObstacleReview SKIP = new ObstacleReview(
        ObstacleReview.Verdict.SKIP,
        MapQuality.UNRATED,
        MapDifficulty.NIGHTMARE
    );

    private ObstacleServiceImpl obstacles;

    @BeforeEach
    void setup() {
        TEST_DB.seed(
            """
            insert into player_data (id, username, first_join, last_online, online, settings, role) values
                ('%s', 'player', now(), now(), false, '{}', 'default'),
                ('%s', 'mod', now(), now(), false, '{}', 'mod_1'),
                ('%s', 'other', now(), now(), false, '{}', 'default')"""
                .formatted(PLAYER, MOD, OTHER)
        );
        obstacles = new ObstacleServiceImpl(TEST_DB.database(ApiDatabase::new));
    }

    @Test
    void review_queuesTheLeastTrustedReviewsAndIsReplacedByTheirNext() {
        int first = submit("first"), second = submit("second");
        assertEquals(first, next(PLAYER));
        assertEquals(first, next(MOD));

        obstacles.completeReview(first, PLAYER, DENY, attempt());
        assertEquals(second, next(PLAYER));
        assertEquals(first, next(MOD));

        obstacles.completeReview(first, MOD, ACCEPT, null);
        assertEquals(second, next(OTHER));
        assertEquals(List.of("player deny", "mod accept trusted"), reviews(first));
        obstacles.completeReview(first, MOD, SKIP, null);
        assertEquals(List.of("player deny", "mod skip trusted"), reviews(first));

        assertEquals(second, next(MOD));
        obstacles.completeReview(second, MOD, DENY, null);
        assertNull(next(MOD));
        assertEquals(second, next(PLAYER));
    }

    @Test
    void race_usesEveryObstacleBeforeRepeating() throws IOException {
        int a = submit("a"), b = submit("bb"), c = submit("ccc"), deleted = submit("deleted");
        TEST_DB.seed("update obstacles set accepted_at = now()");
        TEST_DB.seed("update obstacles set deleted_at = now() where id = " + deleted);
        submit("pending");

        var config = new RaceConfig();
        config.rounds = 2;
        config.obstaclesPerRound = 2;
        config.finalObstacles = 3;
        config.roundSeconds = List.of(60);
        var rounds = obstacles.createRace(config).rounds();
        assertEquals(List.of(2, 2, 3), rounds.stream().map(it -> it.obstacles().size()).toList());

        assertEquals(
            List.of(60, 60, config.finalSeconds),
            rounds.stream().map(RaceLayout.Round::seconds).toList()
        );

        var ids = rounds.stream()
            .flatMap(it -> it.obstacles().stream())
            .map(ObstacleInfo::id)
            .toList();
        assertEquals(Set.of(a, b, c), Set.copyOf(ids.subList(0, 3)));
        assertEquals(Set.of(a, b, c), Set.copyOf(ids.subList(3, 6)));

        var blocks = obstacles.getBlocks(List.of(c, a)).readAllBytes();
        assertEquals("ccca", new String(blocks, StandardCharsets.UTF_8));
    }

    @Test
    void recordRace_keepsTheFirstOfARepeatAndTagsItsAttempts() {
        int obstacle = submit("a");
        obstacles.completeReview(obstacle, PLAYER, ACCEPT, attempt());

        var layout = new RaceResult.Layout(
            List.of(new RaceResult.Round(List.of(obstacle, obstacle), 60, 50)),
            5,
            5,
            3
        );
        var id = UUID.randomUUID();
        var start = Instant.parse("2027-01-01T00:00:00Z");
        var won = new RaceResult.PlayerResult(
            PLAYER,
            1,
            1,
            400,
            9,
            1,
            List.of(
                new RaceResult.Attempt(obstacle, 0, attempt()),
                new RaceResult.Attempt(obstacle, 1, attempt())
            )
        );
        var race = new RaceResult(id, layout, start, start.plusSeconds(60), List.of(won));
        obstacles.recordRace(race);
        obstacles.recordRace(race);

        assertEquals(1, count("race_match_players where match_id = '" + id + "'"));
        assertEquals(2, count("obstacle_attempts where match_id = '" + id + "'"));
        assertEquals(1, count("obstacle_attempts where match_id is null"));
    }

    private static ObstacleAttempt attempt() {
        return new ObstacleAttempt(UUID.randomUUID(), 1, 200, 80, 3, 1);
    }

    private static int count(String from) {
        try (
            var statement = TEST_DB.conn().createStatement();
            var rows = statement.executeQuery("select count(*) from " + from)
        ) {
            rows.next();
            return rows.getInt(1);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private int submit(String name) {
        var submission = new ObstacleSubmission(PLAYER, name, List.of("mace"), 40, 16);
        return obstacles.submit(submission, Blob.of(name.getBytes(StandardCharsets.UTF_8)));
    }

    private @Nullable Integer next(UUID player) {
        var next = obstacles.beginReview(player);
        return next == null ? null : next.id();
    }

    private static List<String> reviews(int id) {
        try (
            var statement = TEST_DB.conn().createStatement();
            var rows = statement.executeQuery(
                """
                select username, verdict, trusted
                from obstacle_reviews
                         join player_data on player_data.id = player_id
                where obstacle_id = %d
                order by player_id"""
                    .formatted(id)
            )
        ) {
            var reviews = new ArrayList<String>();
            while (rows.next()) {
                reviews.add(
                    rows.getString("username") + " " + rows.getString("verdict")
                        + (rows.getBoolean("trusted") ? " trusted" : "")
                );
            }
            return reviews;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
