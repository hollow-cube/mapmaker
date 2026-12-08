package net.hollowcube.mapmaker.cosmetic;

import net.hollowcube.common.lang.LanguageProviderV2;
import net.hollowcube.mapmaker.cosmetic.impl.particle.AbstractParticleImpl;
import net.hollowcube.mapmaker.player.PlayerSetting;
import net.hollowcube.mapmaker.to_be_refactored.BadSprite;
import net.hollowcube.mapmaker.util.ItemUtils;
import net.kyori.adventure.text.Component;
import net.minestom.server.component.DataComponents;
import net.minestom.server.entity.EquipmentSlot;
import net.minestom.server.entity.Player;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.Equippable;
import net.minestom.server.sound.SoundEvent;
import net.minestom.server.tag.Tag;
import net.minestom.server.utils.inventory.PlayerInventoryUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

public enum CosmeticType {
    // Note: The order here is relevant to the cosmetic selector GUI.
    // Be careful when changing it.

    HAT("hat", PlayerInventoryUtils.HELMET_SLOT, "empty_helmet", EquipmentSlot.HELMET),
    BACKWEAR("backwear", PlayerInventoryUtils.CHESTPLATE_SLOT, "empty_chestplate", EquipmentSlot.CHESTPLATE),
    // Do not add empty icon for accessory because it would force you to always see it in hand.
    ACCESSORY("accessory", PlayerInventoryUtils.OFFHAND_SLOT, null),
    PET("pet", PlayerInventoryUtils.LEGGINGS_SLOT, "empty_leggings", EquipmentSlot.LEGGINGS),
    EMOTE("emote", PlayerInventoryUtils.CRAFT_SLOT_1, "empty_emote"),
    PARTICLE("particle", PlayerInventoryUtils.BOOTS_SLOT, "empty_boots", EquipmentSlot.BOOTS, AbstractParticleImpl::reset),
    VICTORY_EFFECT("victory_effect", PlayerInventoryUtils.CRAFT_SLOT_2, "empty_victory_effect"),
    EMOJI("emoji", -1, null),
    ;

    public static final CosmeticType[] VALUES = values();

    public static @Nullable CosmeticType byIconSlot(int slot) {
        for (var type : VALUES) {
            if (type.iconSlot == slot) {
                return type;
            }
        }
        return null;
    }

    private final String id;
    private final PlayerSetting<String> setting;
    private final Tag<CosmeticType> tag;
    private final int iconSlot;
    private final ItemStack blankIcon;
    private final Consumer<Player> onReset;

    CosmeticType(String id, int iconSlot, String emptyIcon) {
        this(id, iconSlot, emptyIcon, null);
    }

    CosmeticType(String id, int iconSlot, String emptyIcon, @Nullable EquipmentSlot equipmentSlot) {
        this(id, iconSlot, emptyIcon, equipmentSlot, _ -> {});
    }

    CosmeticType(
            String id, int iconSlot, String emptyIcon, @Nullable EquipmentSlot equipmentSlot, Consumer<Player> onReset) {
        this.id = id;
        this.setting = PlayerSetting.String("cosmetic." + id, "");
        this.tag = Tag.Transient("cosmetic." + id);
        this.iconSlot = iconSlot;
        this.onReset = onReset;

        var baseTranslation = "cosmetic.type." + id + ".blank";

        Tag<Boolean> COSMETIC_TAG = Tag.Boolean("cosmetic");
        if (emptyIcon == null) {
            this.blankIcon = ItemStack.AIR;
        } else {
            var builder = ItemStack.builder(Material.STICK)
                    .set(DataComponents.ITEM_MODEL, BadSprite.require("icon/inventory/" + emptyIcon).model())
                    .set(DataComponents.CUSTOM_NAME, Component.translatable(baseTranslation + ".name"))
                    .set(DataComponents.LORE, LanguageProviderV2.translateMulti(baseTranslation + ".lore", List.of()))
                    .set(DataComponents.TOOLTIP_DISPLAY, ItemUtils.UNSPLIT_TOOLTIP);
            if (equipmentSlot != null) {
                builder.set(DataComponents.EQUIPPABLE, new Equippable(equipmentSlot, SoundEvent.ITEM_ARMOR_EQUIP_GENERIC,
                        null, null, null, false, false, false, false, false, SoundEvent.ITEM_SHEARS_SNIP));
            }
            this.blankIcon = builder.build().withTag(COSMETIC_TAG, true);
        }
    }

    public @NotNull String id() {
        return id;
    }

    public @NotNull PlayerSetting<String> setting() {
        return setting;
    }

    public @NotNull Tag<CosmeticType> tag() {
        return tag;
    }

    public int iconSlot() {
        return iconSlot;
    }

    public boolean isEquippable() {
        return iconSlot >= 0;
    }

    public @NotNull ItemStack blankIcon() {
        return blankIcon;
    }

    public void reset(@NotNull Player player) {
        onReset.accept(player);
    }
}
