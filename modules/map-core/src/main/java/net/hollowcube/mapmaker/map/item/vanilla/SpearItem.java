package net.hollowcube.mapmaker.map.item.vanilla;

import net.hollowcube.mapmaker.map.MapPlayer;
import net.kyori.adventure.sound.Sound;
import net.minestom.server.component.DataComponents;
import net.minestom.server.entity.EquipmentSlotGroup;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.attribute.Attribute;
import net.minestom.server.entity.attribute.AttributeModifier;
import net.minestom.server.entity.attribute.AttributeOperation;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.AttributeList;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.item.enchant.LevelBasedValue;
import net.minestom.server.sound.SoundEvent;
import net.minestom.server.tag.Tag;
import org.jetbrains.annotations.NotNull;

import java.util.List;

import static net.hollowcube.common.math.MathConstants.TICKS_PER_SECOND;

public class SpearItem extends VanillaItemHandler {
    private static final double BASE_ATTACK_SPEED = 4.0;
    // Vanilla accepts a stab up to this many ticks before the attack is fully charged.
    private static final int ATTACK_CHARGE_TOLERANCE = 5;
    private static final LevelBasedValue LUNGE_MAGNITUDE = new LevelBasedValue.Linear(0.458f, 0.458f);
    private static final List<SoundEvent> LUNGE_SOUNDS = List.of(
        SoundEvent.ITEM_SPEAR_LUNGE_1, SoundEvent.ITEM_SPEAR_LUNGE_2, SoundEvent.ITEM_SPEAR_LUNGE_3);

    private static final Tag<Long> LAST_STAB_TICK = Tag.<Long>Transient("mapmaker:play/last_stab_tick")
        .defaultValue(Long.MIN_VALUE / 2);

    public static final SpearItem INSTANCE = new SpearItem();

    /// @param chargeTicks ticks the attack takes to charge, which the client enforces between stabs
    public static @NotNull ItemStack get(int lunge, int chargeTicks) {
        var attackSpeed = new AttributeModifier("minecraft:base_attack_speed",
            20.0 / chargeTicks - BASE_ATTACK_SPEED, AttributeOperation.ADD_VALUE);
        return INSTANCE.getItemStack(1)
            .with(DataComponents.ENCHANTMENTS, EnchantmentList.EMPTY.with(Enchantment.LUNGE, lunge))
            .with(DataComponents.ATTRIBUTE_MODIFIERS, new AttributeList(
                new AttributeList.Modifier(Attribute.ATTACK_SPEED, attackSpeed, EquipmentSlotGroup.MAIN_HAND)));
    }

    private SpearItem() {
        super(Material.IRON_SPEAR, false);
    }

    @Override
    protected void stabbed(@NotNull Click click) {
        if (!(click.player() instanceof MapPlayer player) || player.getGameMode() == GameMode.SPECTATOR) return;

        // Again an inlining of the lunge `post_piercing_attack` effect, we could perhaps just execute the enchant
        // at some point idk. for now its fine.

        long ticksSinceStab = player.getAliveTicks() - player.getTag(LAST_STAB_TICK);
        float chargeTicks = (float) (1.0 / player.getAttributeValue(Attribute.ATTACK_SPEED) * 20.0);
        float requiredCharge = click.itemStack().get(DataComponents.MINIMUM_ATTACK_CHARGE, 0f);
        if (requiredCharge > 0 && (ticksSinceStab + ATTACK_CHARGE_TOLERANCE) / chargeTicks < requiredCharge) return;
        player.setTag(LAST_STAB_TICK, player.getAliveTicks());

        int lunge = click.itemStack().get(DataComponents.ENCHANTMENTS, EnchantmentList.EMPTY).level(Enchantment.LUNGE);
        if (lunge < 1 || !canLunge(player)) return;

        var direction = player.getPosition().direction().withY(0);
        player.setVelocity(player.getVelocity().add(direction.mul(LUNGE_MAGNITUDE.calc(lunge) * TICKS_PER_SECOND)));

        var sound = LUNGE_SOUNDS.get(Math.clamp(lunge - 1, 0, LUNGE_SOUNDS.size() - 1));
        player.playSound(Sound.sound(sound, Sound.Source.PLAYER, 1, 1), player.getPosition());
    }

    private static boolean canLunge(MapPlayer player) {
        return player.getVehicle() == null
            && !player.isFlyingWithElytra()
            && !player.isInWater();
    }
}
