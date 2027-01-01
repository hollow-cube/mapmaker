package net.hollowcube.ipc.obstacle;

import net.hollowcube.ipc.Blob;
import net.hollowcube.ipc.util.Ipc;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

@Ipc
public interface ObstacleService {

    /// @param blocks zstd compressed `EditBuffer`
    int submit(ObstacleSubmission submission, Blob blocks);

    /// The zstd compressed `EditBuffer`s of each obstacle sequentially.
    /// or an error if one or more doesnt exist or something goes wrong.
    Blob getBlocks(List<Integer> obstacleIds);

    RaceLayout createRace();

    /// Repeating it with the same id does nothing.
    void recordRace(RaceResult result);

    /// The next available obstacle to review, or null if there are none pending.
    @Nullable ObstacleData beginReview(UUID playerId);

    void completeReview(
        int obstacleId,
        UUID playerId,
        ObstacleReview review,
        @Nullable ObstacleAttempt attempt
    );
}
