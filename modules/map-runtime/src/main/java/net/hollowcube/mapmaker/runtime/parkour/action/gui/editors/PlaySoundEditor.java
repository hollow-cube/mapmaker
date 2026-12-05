package net.hollowcube.mapmaker.runtime.parkour.action.gui.editors;

import net.hollowcube.common.util.FontUtil;
import net.hollowcube.common.util.OpUtils;
import net.hollowcube.mapmaker.panels.AnvilSearchView;
import net.hollowcube.mapmaker.panels.Button;
import net.hollowcube.mapmaker.panels.Sprite;
import net.hollowcube.mapmaker.panels.Text;
import net.hollowcube.mapmaker.runtime.parkour.action.ActionList;
import net.hollowcube.mapmaker.runtime.parkour.action.gui.AbstractActionEditorPanel;
import net.hollowcube.mapmaker.runtime.parkour.action.gui.ControlledNumberInput;
import net.hollowcube.mapmaker.runtime.parkour.action.impl.PlaySoundAction;
import net.hollowcube.mapmaker.runtime.parkour.action.impl.SoundDurations;
import net.hollowcube.mapmaker.util.Autocompletors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.TranslationArgument;
import net.kyori.adventure.text.format.TextDecoration;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.sound.SoundEvent;
import net.minestom.server.timer.Task;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.List;

import static net.hollowcube.mapmaker.gui.common.ExtraPanels.LORE_POSTFIX_CLICKEDIT;

public class PlaySoundEditor extends AbstractActionEditorPanel<@NotNull PlaySoundAction> {

    private static final Sprite TEST_PLAY_SPRITE = new Sprite("icon2/1_1/volume_max", 1, 1);
    private static final Sprite TEST_STOP_SPRITE = new Sprite("icon2/1_1/volume_x", 1, 1);

    private final Text soundInput;
    private final Button testButton;
    private final ControlledNumberInput volumeInput;
    private final ControlledNumberInput pitchInput;

    private @Nullable PlaySoundAction testing;
    private @Nullable Task testEndTask;

    public PlaySoundEditor(ActionList.Ref ref) {
        super(ref);

        background("action/editor/container", -10, -31);

        add(
            1,
            1,
            AbstractActionEditorPanel.groupText(7, "Sound")
                .translationKey("gui.action.play_sound.sound")
        );
        this.soundInput = add(1, 2, new Text("gui.action.play_sound.sound", 6, 1, ""));
        this.soundInput.align(6, 5);
        this.soundInput.background("generic2/input/6_1_shadow");
        this.soundInput.lorePostfix(LORE_POSTFIX_CLICKEDIT);
        this.soundInput.onLeftClick(
            () -> host.pushView(
                AnvilSearchView.simple(
                    "action/anvil/search_icon",
                    "Search Sounds",
                    Autocompletors::searchSounds,
                    PlaySoundEditor::makeSoundButton,
                    update(PlaySoundAction::withEvent)
                )
            )
        );

        this.testButton = add(
            7,
            2,
            new Button(1, 1)
                .background("generic2/btn/default/1_1_shadow")
                .onLeftClick(this::toggleTest)
        );
        resetTestButton();

        this.volumeInput = add(
            1,
            3,
            new ControlledNumberInput(
                4,
                "play_sound.volume",
                update(PlaySoundAction::withVolume),
                false,
                true
            )
        );
        this.volumeInput.range(1, 100);
        this.volumeInput.stepped(5, 10);

        this.pitchInput = add(
            6,
            3,
            new ControlledNumberInput(
                2,
                "play_sound.pitch",
                update((v, i) -> v.withPitch(i / 100f)),
                false,
                false
            )
        );
        this.pitchInput.parsed(
            i -> String.valueOf(i / 100f),
            s -> (int) (Float.parseFloat(s) * 100)
        );
        this.pitchInput.formatted(i -> String.valueOf(i / 100f));
        this.pitchInput.range(0, 200);
    }

    @Override
    protected void update(PlaySoundAction data) {
        if (data.event() == null) {
            this.soundInput.text("");
        } else {
            var name = data.event().key().asMinimalString();
            this.soundInput.text(FontUtil.shorten(name, 97, 5));
        }
        this.volumeInput.update((int) (data.volume() * 100));
        this.pitchInput.update((int) (data.pitch() * 100));
    }

    @Override
    protected void unmount() {
        stopTest();
        super.unmount();
    }

    private void toggleTest() {
        if (this.testing != null) {
            stopTest();
            return;
        }

        var action = this.ref.<PlaySoundAction>cast();
        if (action.event() == null) return;

        var player = host.player();
        action.play(player);
        this.testing = action;
        this.testButton.translationKey("gui.action.play_sound.test.stop").sprite(TEST_STOP_SPRITE);

        // Unknown durations stay in the stop state until clicked or the menu is left.
        int durationMs = SoundDurations.durationMs(action.event(), action.pitch());
        if (durationMs >= 0) {
            this.testEndTask = player.scheduler()
                .buildTask(() -> {
                    this.testEndTask = null;
                    resetTestButton();
                })
                .delay(Duration.ofMillis(durationMs))
                .schedule();
        }
    }

    private void stopTest() {
        if (this.testing == null) return;
        this.testing.stop(host.player());
        resetTestButton();
    }

    private void resetTestButton() {
        this.testing = null;
        if (this.testEndTask != null) {
            this.testEndTask.cancel();
            this.testEndTask = null;
        }
        this.testButton.translationKey("gui.action.play_sound.test").sprite(TEST_PLAY_SPRITE);
    }

    public static Button makeSoundButton(@Nullable SoundEvent sound) {
        if (sound == null) {
            return new Button(null, 1, 1)
                .from(ItemStack.of(Material.BARRIER))
                .text(Component.text("All").decoration(TextDecoration.ITALIC, false), List.of());
        }

        var id = sound.key().asMinimalString();

        // Some sound keys have no category prefix (e.g. "intentionally_empty"), so there may
        // be no '.' to split on. Treat the whole id as the key, which falls through to the
        // default icon in the switch below.
        var firstDot = id.indexOf('.');
        var key = firstDot == -1 ? id : id.substring(0, firstDot);
        var secondDot = firstDot == -1 ? -1 : id.indexOf('.', firstDot + 1);
        var path = firstDot == -1
            ? ""
            : secondDot != -1 ? id.substring(firstDot + 1, secondDot) : id.substring(firstDot + 1);
        var icon = switch (key) {
            case "block" -> OpUtils.mapOr(Block.fromKey(path), Block::material, Material.BARRIER);
            case "entity" -> {
                if (path.equals("player")) {
                    yield Material.PLAYER_HEAD;
                } else {
                    yield OpUtils.firstNonNull(
                        Material.fromKey(path + "_spawn_egg"),
                        Material.fromKey(path),
                        Material.BLUE_EGG
                    );
                }
            }
            case "item" -> OpUtils.firstNonNull(Material.fromKey(path), Material.BARRIER);
            case "music_disc" ->
                OpUtils.firstNonNull(Material.fromKey("music_disc_" + path), Material.BARRIER);
            case "music" -> Material.JUKEBOX;
            case "ambient" -> Material.FIREFLY_BUSH;
            default -> Material.BARRIER;
        };

        return new Button(null, 1, 1)
            .from(ItemStack.of(icon))
            .text(Component.text(sound.name()).decoration(TextDecoration.ITALIC, false), List.of());
    }

    public static TranslatableComponent makeThumbnail(@Nullable PlaySoundAction action) {
        if (action == null || action.event() == null)
            return Component.translatable("gui.action.play_sound.thumbnail.empty");
        return Component.translatable(
            "gui.action.play_sound.thumbnail",
            List.of(
                Component.text(action.event().key().asMinimalString()),
                TranslationArgument.numeric((int) (action.volume() * 100)),
                TranslationArgument.numeric(action.pitch())
            )
        );
    }
}
