package net.hollowcube.command;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TestBadExecution extends BaseCommandTest {

    @Test
    void singleChildUnexpectedEndOfInput() {
        manager.register("test", new CommandBuilder()
                .child("a", a -> {
                })
                .node());

        var err = assertSyntaxError("test a");
        assertEquals(6, err.start());
    }

    @Test
    void multiChildInvalidArg() {
        manager.register("single", new CommandBuilder()
                .child("a", a -> {
                })
                .node());
        manager.register("test", new CommandBuilder()
                .child("a", a -> {
                })
                .child("b", b -> {
                })
                .node());

        var err = assertSyntaxError("single b");
        assertEquals(7, err.start());

        err = assertSyntaxError("test c");
        assertEquals(5, err.start());
        // Should be an error on the first argument
        assertEquals("a", err.arg().id());
    }

}
