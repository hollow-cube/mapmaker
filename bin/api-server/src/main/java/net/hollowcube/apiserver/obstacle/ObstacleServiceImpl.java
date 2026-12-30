package net.hollowcube.apiserver.obstacle;

import net.hollowcube.apiserver.db.ApiDatabase;
import net.hollowcube.apiserver.db.ObstacleVerdict;
import net.hollowcube.apiserver.db.ObstaclesQueries.CreateObstacleAttemptParams;
import net.hollowcube.apiserver.db.ObstaclesQueries.CreateObstacleParams;
import net.hollowcube.apiserver.db.ObstaclesQueries.UpsertObstacleReviewParams;
import net.hollowcube.apiserver.player.Players;
import net.hollowcube.apiserver.player.Roles;
import net.hollowcube.ipc.Blob;
import net.hollowcube.ipc.map.MapDifficulty;
import net.hollowcube.ipc.map.MapQuality;
import net.hollowcube.ipc.obstacle.*;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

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
    public @Nullable ObstacleData beginReview(UUID playerId) {
        var row = db.obstacles.getNextObstacleToReview(playerId);
        if (row == null) return null;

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
                tx.obstacles.createObstacleAttempt(attemptParams(obstacleId, playerId, attempt));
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
        ObstacleAttempt attempt
    ) {
        return new CreateObstacleAttemptParams(
            attempt.id(),
            obstacleId,
            playerId,
            (float) attempt.progress(),
            attempt.playtimeTicks(),
            attempt.completionTicks(),
            attempt.resets(),
            attempt.protocolVersion()
        );
    }
}
