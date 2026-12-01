package net.hollowcube.mapmaker.event.christmas;

import net.hollowcube.mapmaker.cosmetic.Hats;
import net.hollowcube.mapmaker.map.setting.TimeOfDay;
import net.hollowcube.mapmaker.runtime.freeform.FreeformMapWorld;
import net.hollowcube.mapmaker.runtime.hub.entity.NpcItemModel;
import net.hollowcube.mapmaker.runtime.hub.entity.NpcPlayer;
import net.hollowcube.mapmaker.to_be_refactored.BadSprite;
import net.kyori.adventure.text.Component;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EquipmentSlot;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerSkin;
import net.minestom.server.item.ItemStack;
import net.minestom.server.property.ServerProperties;
import net.minestom.server.timer.TaskSchedule;
import org.jetbrains.annotations.Nullable;

/// The calendar NPC, the big present and the hotbar calendar, present in the hub only while the
/// event is running. Hubs live across the start and end, so this re-checks periodically.
public final class ChristmasHub {
    private static final int CALENDAR_SLOT = 5;

    private static final Pos NPC_POS = new Pos(-37.5, 40, 47.5, 180, 10);
    private static final Pos PRESENT_POS = new Pos(-37.5, 45, 54.5);
    private static final Pos PRESENT_INTERACTION_OFFSET = new Pos(0, -3, 0);

    private static final PlayerSkin NPC_SKIN = new PlayerSkin(
        "ewogICJ0aW1lc3RhbXAiIDogMTc2NDQwNjAxMDIwNCwKICAicHJvZmlsZUlkIiA6ICIyYmQyZTAxNGI5YWE0YzRjYmRmMzdmZjc5MzE2NDE5MSIsCiAgInByb2ZpbGVOYW1lIiA6ICJBdXRvU2tpbiIsCiAgInNpZ25hdHVyZVJlcXVpcmVkIiA6IHRydWUsCiAgInRleHR1cmVzIiA6IHsKICAgICJTS0lOIiA6IHsKICAgICAgInVybCIgOiAiaHR0cDovL3RleHR1cmVzLm1pbmVjcmFmdC5uZXQvdGV4dHVyZS81Y2Y2MjM2YTE4MjExNzU4N2EwMDllNTk4MDBiMDJlN2MxMmI2ZTdkMzJkYWFiY2RmODY5YzIxNGU0YzQwZGIxIgogICAgfQogIH0KfQ==",
        "cm0ILLMjTaT58Jq8wxgxUkLwHSZLVKJYCXe/COo0EjBjj8i5GDZ7f7h+sQ71YKvV4jM00AYMfeBFUCqlJcoJ2DkJs7vTQ4S2+NoVmJWjRbLq6lJSJjq9eqs/n865kA8b4QkL/peL32/xh8Hn8Gop5P6ENebFj/ige+m6uhRWGIOL2s9xe76LFtimJC6KtuZ8Jydq3/+RYwi1wdfZBUxouFbSe8LvRbAR6Jy/jBaGJm/a8ckwZQUoq1vPKeS7FG3khWfq+pWoTXJLxxucsXrr3Fin0asU9zoSRUnIEannF7+zUT/VPRPwxxFMZ/v4M313a32jFDdBSwGCd+GPTZ++Jm6p2rKsl7SSECINnxd5/pLMUCTfp92/TZbirNpTNMEec9rDxe7QmtI0xh5WxqpJbal7COTejcyBif984fYX8DCTfhdo4vuSAe/WsrrP3zV0rbEmQ5x6ei8onIIll+hhszA0bS+0AygFbchHvc7LR5ukj2yDGMl+Ky276YrvaxbTTpce4fJcZtRaINFXA/ixIJwD0oZsVVjvBZEaIokNdGAEwzgzt6F05ZvquZac68Vb/Ae+CIYjAwMmoZA00c5tg1+cexbTjNntPn+EnlKX3UK89RHzvlWxwy4kns300KPYdwt/K1Jw/0Fu+RABPCj3XdC5SVjFZ8th9QSdU3maup4="
    );

    private final FreeformMapWorld world;

    private @Nullable NpcPlayer npc;
    private @Nullable NpcItemModel present;
    private float presentRotation = 0;
    private boolean calendarGiven = false;

    public static void load(FreeformMapWorld world) {
        world.itemRegistry().register(new AdventCalendarItem());

        var hub = new ChristmasHub(world);
        world.scheduler().submitTask(() -> {
            hub.update();
            return TaskSchedule.seconds(30);
        });
        world.scheduler().submitTask(() -> {
            hub.rotatePresent();
            return TaskSchedule.seconds(5);
        });
    }

    public static void configurePlayer(FreeformMapWorld world, Player player) {
        if (ChristmasEvent.current() != null)
            world.itemRegistry().setItemStack(player, AdventCalendarItem.ID, CALENDAR_SLOT);
    }

    private ChristmasHub(FreeformMapWorld world) {
        this.world = world;
    }

    private void update() {
        var time = ChristmasEvent.isHubNight() ? TimeOfDay.NIGHT : TimeOfDay.NOON;
        if (world.instance().getTime() != time.time()) world.instance().setTime(time.time());

        var decorated = ChristmasEvent.isHubDecorated();
        if (decorated && npc == null) spawn();
        else if (!decorated && npc != null) despawn();

        var active = ChristmasEvent.current() != null;
        if (active == calendarGiven) return;
        calendarGiven = active;
        if (active) {
            for (var player : world.players()) configurePlayer(world, player);
        } else {
            for (var player : world.players()) {
                if (AdventCalendarItem.ID.asString().equals(
                    world.itemRegistry().getItemId(player, CALENDAR_SLOT)
                ))
                    player.getInventory().setItemStack(CALENDAR_SLOT, ItemStack.AIR);
            }
        }
    }

    private void spawn() {
        var npc = new NpcPlayer("Advent Calendar", NPC_SKIN);
        npc.setNameTag(
            Component.text(
                BadSprite.require("icon/mouse_right").fontChar() + " View Advent Calendar"
            )
        );
        npc.setEquipment(EquipmentSlot.HELMET, Hats.SANTA_HAT.impl().iconItem());
        npc.setInstance(world.instance(), NPC_POS);
        npc.setInteractionBox(3, 3);
        npc.setHandler((player, _, _, _) -> AdventCalendarPanel.open(player));
        this.npc = npc;

        var present = new NpcItemModel();
        present.setModel(PresentModels.RED_GOLD_GREEN);
        present.getEntityMeta().setScale(new Vec(5));
        present.setInstance(world.instance(), PRESENT_POS);
        present.setInteractionBox(5, 5, PRESENT_INTERACTION_OFFSET);
        present.setStatic(true);
        present.setHandler((player, _, _, _) -> AdventCalendarPanel.open(player));
        this.present = present;
    }

    private void despawn() {
        if (npc != null) npc.remove();
        if (present != null) present.remove();
        npc = null;
        present = null;
    }

    private void rotatePresent() {
        var present = this.present;
        if (present == null) return;

        var meta = present.getEntityMeta();
        meta.setNotifyAboutChanges(false);
        meta.setTransformationInterpolationStartDelta(0);
        meta.setTransformationInterpolationDuration(
            5 * ServerProperties.SERVER_TICKS_PER_SECOND.get()
        );
        meta.setLeftRotation(
            new float[] {
                0f,
                (float) Math.sin(presentRotation / 2f),
                0f,
                (float) Math.cos(presentRotation / 2f),
            }
        );
        meta.setNotifyAboutChanges(true);
        presentRotation += (float) Math.toRadians(90);
    }
}
