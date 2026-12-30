package net.hollowcube.common.dialogs;

import net.hollowcube.common.lang.LanguageProviderV2;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.text.Component;
import net.minestom.server.dialog.Dialog;
import net.minestom.server.dialog.DialogActionButton;
import net.minestom.server.dialog.DialogAfterAction;
import net.minestom.server.dialog.DialogMetadata;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

public class DialogBuilder {

    private final DialogInputsBuilder inputs = DialogInputsBuilder.create();
    private final DialogBodyBuilder body = DialogBodyBuilder.create();

    private Component title = Component.empty();
    private boolean closeOnEscape = false;

    public static DialogBuilder create() {
        return new DialogBuilder();
    }

    public DialogBuilder title(Component title) {
        this.title = LanguageProviderV2.translate(title);
        return this;
    }

    public DialogBuilder closeOnEscape() {
        this.closeOnEscape = true;
        return this;
    }

    public DialogBuilder inputs(Consumer<DialogInputsBuilder> consumer) {
        consumer.accept(this.inputs);
        return this;
    }

    public DialogBuilder body(Consumer<DialogBodyBuilder> consumer) {
        consumer.accept(this.body);
        return this;
    }

    private DialogMetadata metadata(@NotNull DialogAfterAction action) {
        return new DialogMetadata(
            this.title, this.title,
            this.closeOnEscape, false, action,
            this.body.build(), this.inputs.build()
        );
    }

    public Dialog buildSaveConfirmation(@NotNull Key key, @Nullable CompoundBinaryTag extra) {
        return new Dialog.Confirmation(
            this.metadata(DialogAfterAction.NONE),
            DialogButtons.button(Component.translatable("dialog.generic.save"), 150, key, extra),
            DialogButtons.close(Component.translatable("dialog.generic.close"), 150)
        );
    }

    public Dialog buildSubmitConfirmation(@NotNull Key key, @Nullable CompoundBinaryTag extra) {
        return new Dialog.Confirmation(
            this.metadata(DialogAfterAction.CLOSE),
            DialogButtons.button(Component.translatable("dialog.generic.submit"), 150, key, extra),
            DialogButtons.close(Component.translatable("dialog.generic.close"), 150)
        );
    }

    public Dialog buildNotice(@NotNull Key key, @Nullable CompoundBinaryTag extra) {
        return new Dialog.Notice(
            this.metadata(DialogAfterAction.CLOSE),
            DialogButtons.button(Component.translatable("dialog.generic.close"), 150, key, extra)
        );
    }

    public Dialog buildNotice(@NotNull DialogActionButton action) {
        return new Dialog.Notice(this.metadata(DialogAfterAction.CLOSE), action);
    }

    public Dialog buildActions(List<DialogActionButton> buttons, int columns) {
        return buildActions(buttons, DialogButtons.close(Component.translatable("dialog.generic.close"), 150), columns);
    }

    public Dialog buildActions(List<DialogActionButton> buttons, @Nullable DialogActionButton exit, int columns) {
        return buildActions(buttons, exit, columns, DialogAfterAction.CLOSE);
    }

    public Dialog buildActions(List<DialogActionButton> buttons, @Nullable DialogActionButton exit, int columns, DialogAfterAction afterAction) {
        return new Dialog.MultiAction(this.metadata(afterAction), buttons, exit, columns);
    }
}
