package net.hollowcube.mapmaker.panels;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

class RadioSelectTest {

    @Test
    void addingMoreOptionsThanTheSelectorCanHoldFailsImmediately() {
        var select = new RadioSelect<String>(2, 1, "normal");
        for (int i = 0; i < 2; i++) {
            select.clear();
            select.addOption("normal", (_, _) -> {
            });
            select.addUnselectableOption(button());
        }

        assertThrows(IllegalStateException.class, () -> select.addUnselectableOption(button()));
    }

    private static Button button() {
        return new Button(null, 1, 1);
    }
}
