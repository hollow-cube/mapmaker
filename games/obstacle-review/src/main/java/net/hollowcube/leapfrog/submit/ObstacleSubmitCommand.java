package net.hollowcube.leapfrog.submit;

import net.hollowcube.command.CommandContext;
import net.hollowcube.command.arg.Argument;
import net.hollowcube.command.dsl.CommandDsl;
import net.hollowcube.ipc.Blob;
import net.hollowcube.ipc.obstacle.ObstacleService;
import net.hollowcube.ipc.obstacle.ObstacleSubmission;
import net.hollowcube.ipc.player.PlayerData;
import net.hollowcube.ipc.player.PlayerService;
import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.mapmaker.ExceptionReporter;
import net.hollowcube.mapmaker.command.arg.CoreArgument;
import net.hollowcube.terraform.apply.CaptureEngine;
import net.hollowcube.terraform.buffer.EditBuffer;
import net.hollowcube.terraform.clipboard.Clipboard;
import net.hollowcube.terraform.entity.EntityAccessor;
import net.hollowcube.terraform.legacy.entity.TerraformEntityAccessor;
import net.hollowcube.terraform.legacy.selection.Selection;
import net.hollowcube.terraform.legacy.selection.region.CuboidRegion;
import net.hollowcube.terraform.legacy.session.LocalSession;
import net.hollowcube.terraform.legacy.util.Messages;
import net.hollowcube.terraform.util.Transform;
import net.minestom.server.coordinate.Area;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;

import java.util.List;

/// Temp command for submitting boxes until we have the proper editor
final class ObstacleSubmitCommand extends CommandDsl {
    private static final EntityAccessor ENTITIES = new TerraformEntityAccessor();

    private final Argument<PlayerData> creatorArg;
    private final Argument<Integer> endHeightArg = Argument.Int("end height")
        .clamp(-Obstacle.MAX_END_OFFSET, Obstacle.MAX_END_OFFSET)
        .description("How many blocks higher the end platform is than the start platform");
    private final Argument<String> nameArg = Argument.GreedyString("name")
        .description("The name of the obstacle");

    private final ObstacleService obstacles;

    ObstacleSubmitCommand(PlayerService players, ObstacleService obstacles) {
        super("submit");
        this.obstacles = obstacles;

        description = "Submit your selection for review. Select everything between the start and end platforms,"
            + " then stand on the start platform looking towards the end";
        examples = List.of("/obstacle submit iTMG 0 Slime Time");
        creatorArg = CoreArgument.AnyPlayerData("creator", players)
            .description("The player who built the obstacle");

        addSyntax(playerOnly(this::submit), creatorArg, endHeightArg, nameArg);
    }

    private void submit(Player player, CommandContext context) {
        var creator = context.get(creatorArg);
        if (creator == null) {
            player.sendMessage("No such player: " + context.getRaw(creatorArg));
            return;
        }

        var session = LocalSession.forPlayer(player);
        var region = session.selection(Selection.DEFAULT).region();
        if (region == null) {
            player.sendMessage(Messages.GENERIC_NO_SELECTION);
            return;
        }
        if (!(region instanceof CuboidRegion)) {
            player.sendMessage(Messages.REGION_NOT_CUBOID);
            return;
        }

        var start = player.getPosition();
        var box = Area.cuboid(region.min(), region.max().sub(1, 1, 1));
        var size = size(box, start);
        int bottom = box.min().blockY() - start.blockY() + Obstacle.START_Y;
        int top = bottom + size.blockY();
        if (size.blockX() > Obstacle.MAX_LENGTH || size.blockZ() > Obstacle.WIDTH) {
            player.sendMessage(
                "Too big: the selection is %d long and %d wide the way you are facing, the limit is %d by %d".formatted(
                    size.blockX(),
                    size.blockZ(),
                    Obstacle.MAX_LENGTH,
                    Obstacle.WIDTH
                )
            );
            return;
        }
        if (bottom < 0 || top > Obstacle.HEIGHT) {
            player.sendMessage(
                "Too tall: the selection can go %d blocks below your feet and %d above, it goes %d and %d".formatted(
                    Obstacle.START_Y,
                    Obstacle.HEIGHT - Obstacle.START_Y,
                    Obstacle.START_Y - bottom,
                    top - Obstacle.START_Y
                )
            );
            return;
        }

        var name = context.get(nameArg).trim();
        int endY = Obstacle.START_Y + context.get(endHeightArg);
        try {
            var blocks = capture(session.instance(), box, start);
            if (blocks.sectionCount() == 0) {
                player.sendMessage("The selection is empty");
                return;
            }

            var submission = new ObstacleSubmission(
                creator.id(),
                name,
                List.of(),
                size.blockX(),
                endY
            );
            int id = obstacles.submit(submission, Blob.of(Obstacle.encode(blocks)));
            player.sendMessage(
                "Submitted %s by %s as obstacle %s (%d blocks long, %d entities)".formatted(
                    name,
                    creator.username(),
                    Obstacle.toShortId(id),
                    size.blockX(),
                    blocks.entities().size()
                )
            );
        } catch (Exception e) {
            player.sendMessage("Failed to submit the obstacle");
            ExceptionReporter.reportException(e, player);
        }
    }

    /// Everything in the box, turned so that the way `start` faces is +x and centred across the width.
    static EditBuffer capture(Instance instance, Area.Cuboid box, Pos start) {
        var min = box.min();
        var size = size(box, start);
        var turn = Transform.rotateY(-90 - 90 * quarterTurns(start));

        // The box turns around its min corner, which may leave it on the negative side of either axis
        var corner = turn.applyDirection(
            box.max().blockX() - min.blockX(),
            0,
            box.max().blockZ() - min.blockZ()
        );
        var anchor = new BlockVec(
            -Math.min(0, corner.blockX()),
            Obstacle.START_Y + min.blockY() - start.blockY(),
            (Obstacle.WIDTH - size.blockZ()) / 2 - Math.min(0, corner.blockZ())
        );

        var captured = CaptureEngine.capture(instance, box)
            .withEntities(ENTITIES.entitiesIn(instance, box));
        return new Clipboard(captured, min).withTransform(turn).pasteBuffer(anchor, true, ENTITIES);
    }

    /// x is the length the way `start` faces, z the width.
    private static BlockVec size(Area.Cuboid box, Pos start) {
        int x = box.max().blockX() - box.min().blockX() + 1;
        int y = box.max().blockY() - box.min().blockY() + 1;
        int z = box.max().blockZ() - box.min().blockZ() + 1;
        return quarterTurns(start) % 2 == 0 ? new BlockVec(z, y, x) : new BlockVec(x, y, z);
    }

    /// Clockwise from south, as yaw is.
    private static int quarterTurns(Pos start) {
        return Math.floorMod(Math.round(start.yaw() / 90), 4);
    }
}
