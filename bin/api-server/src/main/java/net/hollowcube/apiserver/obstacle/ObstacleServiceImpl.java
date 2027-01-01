package net.hollowcube.apiserver.obstacle;

import net.hollowcube.apiserver.db.ApiDatabase;
import net.hollowcube.apiserver.db.ObstacleVerdict;
import net.hollowcube.apiserver.db.ObstaclesQueries.CreateObstacleAttemptParams;
import net.hollowcube.apiserver.db.ObstaclesQueries.CreateObstacleParams;
import net.hollowcube.apiserver.db.ObstaclesQueries.CreateRaceMatchPlayerParams;
import net.hollowcube.apiserver.db.ObstaclesQueries.UpsertObstacleReviewParams;
import net.hollowcube.apiserver.player.Players;
import net.hollowcube.apiserver.player.Roles;
import net.hollowcube.ipc.Blob;
import net.hollowcube.ipc.Wire;
import net.hollowcube.ipc.map.MapDifficulty;
import net.hollowcube.ipc.map.MapQuality;
import net.hollowcube.ipc.obstacle.*;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.util.*;

import static java.util.Objects.requireNonNull;
import static net.hollowcube.ipc.util.IpcException.badRequest;
import static net.hollowcube.ipc.util.IpcException.notFound;

public final class ObstacleServiceImpl implements ObstacleService {
    private static final int MAX_BLOCKS_BYTES = 1 << 20;

    private final ApiDatabase db;

    public ObstacleServiceImpl(ApiDatabase db) {
        this.db = db;
    }

    @Override
    public int submit(ObstacleSubmission submission, Blob blocks) {
        var bytes = blocks.readMax(MAX_BLOCKS_BYTES, "obstacle");
        if (submission.name().isBlank()) throw badRequest("an obstacle needs a name");

        return requireNonNull(
            db.obstacles.createObstacle(
                new CreateObstacleParams(
                    submission.owner(),
                    submission.name(),
                    submission.gameplayTags(),
                    bytes,
                    submission.endX(),
                    submission.endY()
                )
            )
        );
    }

    @Override
    public Blob getBlocks(List<Integer> obstacleIds) {
        var blocks = new HashMap<Integer, byte[]>();
        for (var row : db.obstacles.getObstacleBlocks(obstacleIds))
            blocks.put(row.id(), row.blocks());

        var out = new ByteArrayOutputStream();
        for (int id : obstacleIds) {
            var bytes = blocks.get(id);
            if (bytes == null) throw notFound("no such obstacle: " + id);
            out.writeBytes(bytes);
        }
        return Blob.of(out.toByteArray());
    }

    @Override
    public RaceLayout createRace() {
        return createRace(RaceConfig.load());
    }

    RaceLayout createRace(RaceConfig config) {
        int total = config.rounds * config.obstaclesPerRound + config.finalObstacles;

        var available = new ArrayList<ObstacleInfo>();
        for (var row : db.obstacles.getRandomAcceptedObstacles(total)) {
            var owner = requireNonNull(db.players.getPlayerById(row.owner()));
            available.add(
                new ObstacleInfo(row.id(), Players.stub(owner), row.name(), row.endX(), row.endY())
            );
        }
        if (available.isEmpty()) throw new IllegalStateException("no accepted obstacles");

        var chosen = new ArrayList<ObstacleInfo>();
        while (chosen.size() < total) {
            Collections.shuffle(available);
            chosen.addAll(available);
        }

        var rounds = new ArrayList<RaceLayout.Round>();
        for (int i = 0; i < config.rounds; i++) {
            int start = i * config.obstaclesPerRound;
            rounds.add(
                new RaceLayout.Round(
                    chosen.subList(start, start + config.obstaclesPerRound),
                    config.roundSeconds.get(Math.min(i, config.roundSeconds.size() - 1)),
                    config.requiredPercent
                )
            );
        }
        rounds.add(
            new RaceLayout.Round(
                chosen.subList(total - config.finalObstacles, total),
                config.finalSeconds,
                config.requiredPercent
            )
        );
        return new RaceLayout(
            rounds,
            config.intermissionSeconds,
            config.countdownSeconds,
            config.lateHeartSeconds,
            config.resultsSeconds
        );
    }

    @Override
    public void recordRace(RaceResult result) {
        db.tx(tx -> {
            long created = tx.obstacles.createRaceMatch(
                result.id(),
                Wire.gson().toJson(result.layout()),
                result.startedAt(),
                result.endedAt()
            );
            if (created == 0) return;

            for (var player : result.players()) {
                tx.obstacles.createRaceMatchPlayer(
                    new CreateRaceMatchPlayerParams(
                        result.id(),
                        player.playerId(),
                        player.place(),
                        player.round(),
                        player.playtimeTicks(),
                        player.hearts(),
                        player.protocolVersion()
                    )
                );
                for (var it : player.attempts()) {
                    tx.obstacles.createObstacleAttempt(
                        attemptParams(
                            it.obstacleId(),
                            player.playerId(),
                            it.attempt(),
                            result.id(),
                            it.courseIndex()
                        )
                    );
                }
            }
        });
    }

    @Override
    public @Nullable ObstacleData beginReview(UUID playerId) {
        var next = db.obstacles.getNextObstacleToReview(playerId);
        if (next == null) return null;

        var row = db.obstacles.getObstacle(next);
        if (row == null) throw notFound("no such obstacle: " + next);

        var owner = requireNonNull(db.players.getPlayerById(row.owner()));
        return new ObstacleData(
            row.id(),
            Players.stub(owner),
            row.name(),
            Blob.of(row.blocks()),
            row.endX(),
            row.endY()
        );
    }

    @Override
    public void completeReview(
        int obstacleId,
        UUID playerId,
        ObstacleReview review,
        @Nullable ObstacleAttempt attempt
    ) {
        if (review.verdict() == ObstacleReview.Verdict.UNKNOWN) throw badRequest("unknown verdict");
        if (review.quality() == MapQuality.UNKNOWN || review.difficulty() == MapDifficulty.UNKNOWN)
            throw badRequest("unknown quality or difficulty");

        var verdict = ObstacleVerdict.valueOf(review.verdict().name());
        var quality = net.hollowcube.apiserver.db.MapQuality.valueOf(review.quality().name());
        var difficulty = net.hollowcube.apiserver.db.MapDifficulty.valueOf(
            review.difficulty().name()
        );

        var player = db.players.getPlayerById(playerId);
        if (player == null) throw notFound("no such player: " + playerId);

        db.tx(tx -> {
            if (attempt != null) {
                tx.obstacles.createObstacleAttempt(
                    attemptParams(obstacleId, playerId, attempt, null, null)
                );
            }

            tx.obstacles.upsertObstacleReview(
                new UpsertObstacleReviewParams(
                    obstacleId,
                    playerId,
                    attempt == null ? null : attempt.id(),
                    Roles.isStaff(player.role(), player.hypercubeEnd()),
                    verdict,
                    quality,
                    difficulty
                )
            );
        });
    }

    private static CreateObstacleAttemptParams attemptParams(
        int obstacleId,
        UUID playerId,
        ObstacleAttempt attempt,
        @Nullable UUID matchId,
        @Nullable Integer courseIndex
    ) {
        return new CreateObstacleAttemptParams(
            attempt.id(),
            obstacleId,
            playerId,
            (float) attempt.progress(),
            attempt.playtimeTicks(),
            attempt.completionTicks(),
            attempt.resets(),
            attempt.protocolVersion(),
            matchId,
            courseIndex
        );
    }
}
