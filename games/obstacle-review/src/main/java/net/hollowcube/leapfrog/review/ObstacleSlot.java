package net.hollowcube.leapfrog.review;

import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.mapmaker.map.block.handler.BlockHandlers;
import net.hollowcube.mapmaker.map.instance.ChunkExt;
import net.hollowcube.mapmaker.player.Permission;
import net.hollowcube.mapmaker.runtime.hub.entity.NpcPlayer;
import net.hollowcube.mapmaker.runtime.hub.entity.NpcTextModel;
import net.hollowcube.terraform.apply.ApplyEngine;
import net.hollowcube.terraform.apply.UnloadedChunkPolicy;
import net.hollowcube.terraform.buffer.EditBuffer;
import net.hollowcube.terraform.clipboard.Clipboard;
import net.hollowcube.terraform.entity.EntityAccessor;
import net.hollowcube.terraform.legacy.entity.TerraformEntityAccessor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.network.player.ResolvableProfile;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;

final class ObstacleSlot {
    static final int PLATFORM_LENGTH = 5;

    static final Pos START = new Pos(
        0.5 - PLATFORM_LENGTH,
        Obstacle.START_Y,
        Obstacle.WIDTH / 2.0,
        -90,
        0
    );
    private static final Pos AUTHOR = START.add(3, 0, 2).withYaw(90);
    private static final Pos TEXTS = START.add(2.5, 1.5, -4.5).withYaw(40);
    private static final Vec TEXTS_SCALE = new Vec(0.75);

    private static final EntityAccessor ENTITIES = new TerraformEntityAccessor();
    private static final ApplyEngine APPLY = ApplyEngine.builder()
        .blockHandlers(BlockHandlers.byBlock())
        .heightmap(
            chunk -> chunk instanceof ChunkExt ext ? ext.heightmaps().asTerraformViews() : List.of()
        )
        .entities(ENTITIES)
        .build();

    private final Instance instance;
    private final BlockVec origin;

    private @Nullable Obstacle obstacle;
    private @Nullable NpcPlayer author;
    private @Nullable NpcTextModel texts;
    private final List<EditBuffer> undo = new ArrayList<>();

    ObstacleSlot(Instance instance, BlockVec origin) {
        this.instance = instance;
        this.origin = origin;
        apply(platform(-PLATFORM_LENGTH, Obstacle.START_Y, Block.STONE_BRICKS));
    }

    @Nullable Obstacle obstacle() {
        return obstacle;
    }

    void place(Obstacle obstacle) {
        if (this.obstacle != null) throw new IllegalStateException("slot already has an obstacle");

        this.obstacle = obstacle;
        apply(obstacle.blocks());
        apply(platform(obstacle.endX(), obstacle.endY(), Block.LIME_CONCRETE));

        this.author = new NpcPlayer(
            new ResolvableProfile(
                new ResolvableProfile.Partial(null, obstacle.owner().id(), List.of())
            )
        );
        this.author.setNameTag(
            Component.textOfChildren(
                Component.text(obstacle.name()),
                Component.newline(),
                Component.text("by ", TextColor.color(0xB0B0B0)),
                obstacle.owner().displayName().render()
            )
        );
        var _ = this.author.setInstance(instance, AUTHOR.add(origin));

        texts = new NpcTextModel();
        texts.updateViewableRule(viewer -> localPlayer(viewer).has(Permission.GENERIC_STAFF));
        var meta = texts.getEntityMeta();
        meta.setText(textList(TextFinder.find(obstacle.blocks())));
        meta.setAlignLeft(true);
        meta.setScale(TEXTS_SCALE);
        var _ = texts.setInstance(instance, TEXTS.add(origin));
    }

    void clear() {
        for (var blocks : undo.reversed()) APPLY.apply(instance, blocks, UnloadedChunkPolicy.LOAD);
        undo.clear();
        if (author != null) author.remove();
        if (texts != null) texts.remove();
    }

    Pos start() {
        return START.add(origin);
    }

    /// The top is open
    boolean contains(Pos position) {
        var pos = position.sub(origin);
        int length = obstacle == null ? 0 : obstacle.endX() + PLATFORM_LENGTH;
        return pos.y() >= 0
            && pos.x() >= -PLATFORM_LENGTH
            && pos.x() <= length
            && pos.z() >= 0
            && pos.z() <= Obstacle.WIDTH;
    }

    double progress(Pos position) {
        if (obstacle == null) return 0;
        return Math.clamp((position.x() - origin.x()) / obstacle.endX(), 0, 1);
    }

    boolean isEnd(Pos position) {
        var pos = position.sub(origin);
        return obstacle != null
            && contains(position)
            && pos.x() >= obstacle.endX()
            && pos.y() >= obstacle.endY();
    }

    private void apply(EditBuffer blocks) {
        var placed = new Clipboard(blocks, BlockVec.ZERO).pasteBuffer(origin, true, ENTITIES);
        undo.add(APPLY.apply(instance, placed, UnloadedChunkPolicy.LOAD).undo());
    }

    private static Component textList(List<String> texts) {
        if (texts.isEmpty()) return Component.text("No text found", NamedTextColor.GRAY);

        var list = Component.text().append(
            Component.text("Text in this obstacle", NamedTextColor.YELLOW)
        );
        for (var text : texts) {
            list.appendNewline()
                .append(Component.text("- ", NamedTextColor.GRAY))
                .append(Component.text(text));
        }
        return list.build();
    }

    /// Makes a little 5x5 dummy platform out of the block
    ///
    /// Probably can replace these with nicer schematics pasted later.
    private static EditBuffer platform(int minX, int y, Block block) {
        var blocks = EditBuffer.builder();
        int center = Obstacle.WIDTH / 2;
        for (int x = minX; x < minX + PLATFORM_LENGTH; x++) {
            for (int z = center - 2; z <= center + 2; z++) {
                blocks.setBlockState(x, y - 1, z, block);
            }
        }
        return blocks.build();
    }
}
