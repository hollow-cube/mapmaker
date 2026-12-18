package net.hollowcube.command.full;

import net.hollowcube.command.BaseCommandTest;
import net.hollowcube.command.CommandBuilder;
import net.hollowcube.command.arg.Argument;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class GameRuleCommandTest extends BaseCommandTest {

    @Test
    void parseAndSuggest() {
        var boolArg = Argument.Word("value").with("true", "false");
        var intArg = Argument.Word("value");

        manager.register("gamerule", new CommandBuilder()
                .child("doDaylightCycle", doDaylightCycle -> doDaylightCycle
                        .executes(mockExecutor())
                        .executes(mockExecutor(), boolArg))
                .child("randomTickSpeed", randomTickSpeed -> randomTickSpeed
                        .executes(mockExecutor())
                        .executes(mockExecutor(), intArg))
                .node());

        assertSuccess("gamerule doDaylightCycle");
        assertSuccess("gamerule doDaylightCycle true");
        assertSuccess("gamerule randomTickSpeed");
        assertSuccess("gamerule randomTickSpeed 1");

        assertEquals(8, assertSyntaxError("gamerule").start());
        assertEquals(25, assertSyntaxError("gamerule doDaylightCycle 1").start());

        assertSuggestions("gamerule ", "doDaylightCycle", "randomTickSpeed");
        assertSuggestions("gamerule doDaylightCy", "doDaylightCycle");
        assertSuggestions("gamerule doDaylightCycle ", "true", "false");
    }
}
