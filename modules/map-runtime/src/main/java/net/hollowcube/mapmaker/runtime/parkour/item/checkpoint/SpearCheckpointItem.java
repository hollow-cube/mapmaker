package net.hollowcube.mapmaker.runtime.parkour.item.checkpoint;

import net.hollowcube.common.util.dfu.ExtraCodecs;
import net.hollowcube.mapmaker.map.item.vanilla.SpearItem;
import net.hollowcube.mapmaker.runtime.parkour.action.ActionList;
import net.hollowcube.mapmaker.runtime.parkour.action.gui.ControlledNumberInput;
import net.hollowcube.mapmaker.runtime.parkour.action.impl.GiveItemAction;
import net.hollowcube.mapmaker.util.NumberUtil;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.minestom.server.codec.StructCodec;
import net.minestom.server.item.ItemStack;

import java.util.List;

public record SpearCheckpointItem(int lunge, int cooldown) implements CheckpointItem {
    public static final int MIN_LUNGE = 1;
    public static final int MAX_LUNGE = 10;
    private static final int MIN_COOLDOWN = 1;
    private static final int MAX_COOLDOWN = 60 * 60 * 20; // 1h in ticks
    private static final int DEFAULT_COOLDOWN = 19; // iron spear default

    public static final Key ID = Key.key("spear");
    public static final StructCodec<SpearCheckpointItem> CODEC = StructCodec.struct(
        "lunge", ExtraCodecs.clamppedInt(MIN_LUNGE, MAX_LUNGE).optional(MIN_LUNGE), SpearCheckpointItem::lunge,
        "cooldown", ExtraCodecs.clamppedInt(MIN_COOLDOWN, MAX_COOLDOWN).optional(DEFAULT_COOLDOWN), SpearCheckpointItem::cooldown,
        SpearCheckpointItem::new
    );

    public SpearCheckpointItem withLunge(int lunge) {
        return new SpearCheckpointItem(lunge, this.cooldown);
    }

    public SpearCheckpointItem withCooldown(int cooldown) {
        return new SpearCheckpointItem(this.lunge, cooldown);
    }

    @Override
    public StructCodec<? extends CheckpointItem> codec() {
        return CODEC;
    }

    @Override
    public ItemStack createItemStack() {
        return SpearItem.get(this.lunge, this.cooldown);
    }

    @Override
    public TranslatableComponent thumbnail() {
        return Component.translatable(
            "gui.action.give_item.spear.thumbnail",
            List.of(
                Component.text(this.lunge),
                Component.text(NumberUtil.formatDuration(this.cooldown * 50L))
            )
        );
    }

    @Override
    public GiveItemAction.AbstractItemEditor<?> createEditor(ActionList.Ref ref) {
        return new Editor(ref);
    }

    private static class Editor extends GiveItemAction.AbstractItemEditor<SpearCheckpointItem> {
        private final ControlledNumberInput lungeInput;
        private final ControlledNumberInput cooldownInput;

        public Editor(ActionList.Ref ref) {
            super(ref, true);

            background("action/editor/container_lg", -10, -31);

            this.lungeInput = add(
                1,
                3,
                new ControlledNumberInput(
                    "give_item.spear.lunge",
                    updateItem(SpearCheckpointItem::withLunge)
                )
                    .range(MIN_LUNGE, MAX_LUNGE)
            );
            this.cooldownInput = add(
                1,
                5,
                makeGenericCooldown(SpearCheckpointItem::withCooldown, true)
            );
        }

        @Override
        protected void updateItem(SpearCheckpointItem item) {
            this.lungeInput.update(item.lunge);
            this.cooldownInput.update(item.cooldown);
        }
    }
}
