package net.hollowcube.mapmaker.runtime.hub.gui.create;

import net.hollowcube.common.lang.LanguageProviderV2;
import net.hollowcube.common.util.ProtocolVersions;
import net.hollowcube.ipc.map.CreateMapResult;
import net.hollowcube.ipc.map.MapData;
import net.hollowcube.ipc.map.MapSize;
import net.hollowcube.mapmaker.ExceptionReporter;
import net.hollowcube.mapmaker.api.maps.MapClient;
import net.hollowcube.mapmaker.api.maps.MapWriteMessages;
import net.hollowcube.mapmaker.gui.store.StoreView;
import net.hollowcube.mapmaker.panels.*;
import net.hollowcube.mapmaker.panels.buttons.LockedButton;
import net.hollowcube.mapmaker.player.AccountService;
import net.kyori.adventure.text.Component;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static net.hollowcube.mapmaker.gui.common.ExtraPanels.*;
import static net.hollowcube.mapmaker.panels.RadioSelect.ButtonUpdater.SQUARE_BACKGROUND_EX;
import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;

public class NewMapView extends Panel {

    private final MapClient maps;
    private final AccountService accountService;
    private final Consumer<MapData> onNewMap;

    private final AtomicBoolean submitting = new AtomicBoolean();

    private final RadioSelect<MapSize> sizeSelect;
    private final Button confirmButton;

    public NewMapView(MapClient maps, AccountService accountService, Consumer<MapData> onNewMap) {
        super(9, 10);
        this.maps = maps;
        this.accountService = accountService;
        this.onNewMap = onNewMap;

        background("create_maps2/new/container", -10, -31);
        add(0, 0, title(LanguageProviderV2.translateToPlain("gui.create_maps.new.name")));

        add(0, 0, backOrClose());

        add(1, 1, infoText(4, "normal sizes"));
        sizeSelect = add(
            1,
            2,
            new RadioSelect<>(4, 1, MapSize.NORMAL)
        ).onChange(this::updateConfirmButton);

        confirmButton = add(
            2,
            4,
            new Text(5, 1, "Create")
                .align(Text.CENTER, Text.CENTER)
                .background("generic2/btn/success/5_1")
                .lorePostfix(LORE_POSTFIX_CLICKCREATE)
                .onLeftClickAsync(this::handleSubmit)
        );

        updateConfirmButton(sizeSelect.selected()); // Update to initial
    }

    @Override
    protected void mount(InventoryHost host, boolean isInitial) {
        sizeSelect.clear();
        var maxMapSize = localPlayer(host.player()).maxMapSize();

        for (var mapSize : MapSize.GUI_SIZES) {
            boolean locked = !maxMapSize.unlocks(mapSize);
            Button.Constructor makeButton = (tk, slotWidth, slotHeight) -> {
                var button = locked
                    ? new LockedButton(tk, slotWidth, slotHeight)
                    : new Button(tk, slotWidth, slotHeight);
                return button.sprite(
                    "icon2/1_1/" + net.hollowcube.mapmaker.map.MapPresentation.sizeIcon(mapSize),
                    1,
                    1
                );
            };

            RadioSelect.ButtonUpdater updateButton = (button, selected) -> {
                SQUARE_BACKGROUND_EX.update(button, selected);
                if (locked) {
                    button.translationKey(
                        "gui.create_maps.new.size." + mapSize.name().toLowerCase() + ".locked"
                    );
                } else {
                    button.translationKey(
                        "gui.create_maps.new.size." + mapSize.name().toLowerCase()
                            + (selected ? ".on" : ".off")
                    );
                }
            };

            if (locked) {
                var button = makeButton.construct(null, 1, 1).onLeftClick(this::handleOpenStore);
                updateButton.update(button, false);
                sizeSelect.addUnselectableOption(button);
            } else {
                sizeSelect.addOption(mapSize, updateButton, makeButton);
            }
        }

        super.mount(host, isInitial);
    }

    private void handleSubmit() {
        if (!submitting.compareAndSet(false, true)) return;
        var player = host.player();
        try {
            var result = maps.create(
                localPlayer(player).id().toString(),
                sizeSelect.selected(),
                ProtocolVersions.getProtocolVersion(player)
            );
            if (!(result instanceof CreateMapResult.Success(var map))) {
                player.sendMessage(MapWriteMessages.failure(result));
                return;
            }
            sync(() -> {
                onNewMap.accept(map);
                if (host.canPopView()) host.popView();
            });
        } catch (RuntimeException e) {
            player.sendMessage(Component.translatable("map.write.create_failed"));
            ExceptionReporter.reportException(e, player);
        } finally {
            submitting.set(false);
        }
    }

    private void handleOpenStore() {
        host.pushView(new StoreView(accountService, StoreView.TAB_ADDONS));
    }

    private void updateConfirmButton(MapSize size) {
        var sizeNameKey = "gui.create_maps.new.size." + size.name().toLowerCase() + ".on.name";
        var actualSizeKey = "gui.create_maps.new.size." + size.name().toLowerCase() + ".size";
        confirmButton.translationKey(
            "gui.create_maps.new.confirm",
            Component.translatable(sizeNameKey),
            Component.translatable(actualSizeKey)
        );
    }

}
