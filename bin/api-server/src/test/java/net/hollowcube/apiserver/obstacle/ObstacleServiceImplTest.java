package net.hollowcube.apiserver.obstacle;

import net.hollowcube.apiserver.db.ApiDatabase;
import net.hollowcube.ipc.Blob;
import net.hollowcube.ipc.map.MapDifficulty;
import net.hollowcube.ipc.map.MapQuality;
import net.hollowcube.ipc.obstacle.ObstacleAttempt;
import net.hollowcube.ipc.obstacle.ObstacleReview;
import net.hollowcube.ipc.obstacle.ObstacleSubmission;
import net.hollowcube.sqlgen.testing.TestDb;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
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

        var attempt = new ObstacleAttempt(UUID.randomUUID(), 1, 200, 80, 3, 1);
        obstacles.completeReview(first, PLAYER, DENY, attempt);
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

    private int submit(String name) {
        var submission = new ObstacleSubmission(PLAYER, name, List.of("mace"), 40, 16);
        return obstacles.submit(submission, Blob.of(new byte[] {1}));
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
