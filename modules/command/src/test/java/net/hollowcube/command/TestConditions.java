package net.hollowcube.command;

import org.junit.jupiter.api.Test;

class TestConditions extends BaseCommandTest {

    @Test
    void allow() {
        registerWithCondition(condAllow);
        assertSuggestions("test ", "a");
        assertSuccess("test");
    }

    @Test
    void denyStillSuggests() {
        registerWithCondition(condDeny);
        assertSuggestions("test ", "a");
        assertDenied("test");
    }

    @Test
    void hide() {
        registerWithCondition(condHide);
        assertSuggestions("test ");
        assertNotFound("test");
    }

    @Test
    void subTreeSuggestRegression() {
        manager.register("map", map -> map
                .child("list", list -> list.executes(mockExecutor()))
                .child("alter", alter -> alter
                        .condition(condHide)
                        .child("name", name -> name.executes(mockExecutor()))
                ));

        assertSuggestions("map ", "list");
    }

    private void registerWithCondition(CommandCondition condition) {
        manager.register("test", test -> test
                .condition(condition)
                .executes(mockExecutor())
                .child("a", a -> {
                }));
    }
}
