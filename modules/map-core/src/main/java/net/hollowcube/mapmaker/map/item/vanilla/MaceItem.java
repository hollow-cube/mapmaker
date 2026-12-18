package net.hollowcube.mapmaker.map.item.vanilla;

import net.hollowcube.mapmaker.map.MapPlayer;
import net.hollowcube.mapmaker.map.entity.impl.base.AbstractLivingEntity;
import net.hollowcube.mapmaker.map.entity.impl.projectile.WindChargeEntity;
import net.hollowcube.mapmaker.map.entity.interaction.InteractionEntity;
import net.kyori.adventure.sound.Sound;
import net.minestom.server.component.DataComponents;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityPose;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.item.enchant.LevelBasedValue;
import net.minestom.server.network.packet.server.play.WorldEventPacket;
import net.minestom.server.particle.Particle;
import net.minestom.server.sound.SoundEvent;
import net.minestom.server.tag.Tag;
import net.minestom.server.worldevent.WorldEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

import static net.hollowcube.common.math.MathConstants.TICKS_PER_SECOND;

public class MaceItem extends VanillaItemHandler {
    private static final float EXPLOSION_RADIUS = 3.5f;
    private static final LevelBasedValue KNOCKBACK_MULTIPLIER = new LevelBasedValue.Lookup(
            List.of(1.2f, 1.75f, 2.2f), new LevelBasedValue.Linear(1.5f, 0.35f));

    private record SmashedEntityInfo(int entityId, int ping) {
    }

    private static final Tag<@NotNull SmashedEntityInfo> SMASHED_ENTITY_INFO = Tag.<SmashedEntityInfo>Transient("mapmaker:play/smashed_entity_info")
            .defaultValue(new SmashedEntityInfo(-1, -1));

    public static final MaceItem INSTANCE = new MaceItem();

    public static @NotNull ItemStack get(int windBurst) {
        var stack = INSTANCE.getItemStack(1);
        stack = stack.with(DataComponents.ENCHANTMENTS,
                        EnchantmentList.EMPTY.with(Enchantment.WIND_BURST, windBurst))
                // Remove attribute modifiers to remove cooldown. Will eventually add
                // a cooldown seconds option to the checkpoint item.
                .without(DataComponents.ATTRIBUTE_MODIFIERS);
        return stack;
    }

    private MaceItem() {
        super(Material.MACE, false, LEFT_CLICK_ENTITY);
    }

    @Override
    protected void leftClicked(@NotNull Click click) {
        var entity = click.entity();
        if (!isSmashable(entity)) return;

        if (!(click.player() instanceof MapPlayer player))
            return;

        // This is an inlined version of the explode enchantment effect. At some point
        // we should just implement enchantment effects properly so this isnt necessary.

        if (player.isFlying() || player.getPose() == EntityPose.FALL_FLYING || player.fallDistance() <= 1.5)
            return; // Cannot smash

        var lastSmash = player.getTag(SMASHED_ENTITY_INFO);
        if (lastSmash.entityId == entity.getEntityId() && lastSmash.ping > player.lastReceivedPingId())
            return; // They have not responded to smashing this entity, dont allow another one.

        player.setVelocity(player.getVelocity().withY(0.01 * TICKS_PER_SECOND));
//        player.trackImpulsePosition(, true); todo

        SoundEvent sound;
        if (entity.isOnGround()) {
            player.spawnExtraParticlesOnLanding();
            sound = player.fallDistance() > 5.0 ? SoundEvent.ITEM_MACE_SMASH_GROUND_HEAVY : SoundEvent.ITEM_MACE_SMASH_GROUND;
        } else {
            sound = SoundEvent.ITEM_MACE_SMASH_AIR;
        }
        player.playSound(Sound.sound(sound, Sound.Source.PLAYER, 1, 1), player.getPosition());
        player.sendPacket(new WorldEventPacket(WorldEvent.PARTICLES_SMASH_ATTACK.id(),
                entity.getPosition().sub(0, 0.2, 0).asBlockVec(), 750, false));

        int windBurstLevel = click.itemStack().get(DataComponents.ENCHANTMENTS, EnchantmentList.EMPTY)
                .level(Enchantment.WIND_BURST);
        if (windBurstLevel > 0) {
            float kbMult = KNOCKBACK_MULTIPLIER.calc(windBurstLevel);
            WindChargeEntity.sendExplosion(List.of(click.player()), player.getPosition(), EXPLOSION_RADIUS,
                    kbMult, SoundEvent.ENTITY_WIND_CHARGE_WIND_BURST, Particle.GUST_EMITTER_SMALL,
                    Particle.GUST_EMITTER_LARGE, false, false);
        }

        player.resetFallDistance();
        player.setTag(SMASHED_ENTITY_INFO, new SmashedEntityInfo(entity.getEntityId(), player.ping()));
    }

    /// Vanilla is a LivingEntity check but we also want to allow interaction entities for
    /// people making their own smash targets out of display entities or whatnot.
    /// This does expose a terrible map of hitting invisible targets but it is what it is :-(
    private static boolean isSmashable(@Nullable Entity entity) {
        return entity instanceof AbstractLivingEntity<?> || entity instanceof InteractionEntity;
    }
}
