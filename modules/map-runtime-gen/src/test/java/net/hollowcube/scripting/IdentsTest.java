package net.hollowcube.scripting;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.*;

class IdentsTest {

    @Test
    void atomsAssignSequentialValuesStartingAtOne() {
        var ids = new Idents();
        assertEquals((short) 1, ids.atomFor("a"));
        assertEquals((short) 2, ids.atomFor("b"));
        assertEquals((short) 3, ids.atomFor("c"));
    }

    @Test
    void atomsDeduplicateByName() {
        var ids = new Idents();
        short first = ids.atomFor("foo");
        ids.atomFor("bar");
        short second = ids.atomFor("foo");
        assertEquals(first, second);
    }

    @Test
    void atomEntriesReturnedSortedByValue() {
        var ids = new Idents();
        ids.atomFor("zebra");   // 1
        ids.atomFor("apple");   // 2
        ids.atomFor("mango");   // 3
        var entries = ids.entries();
        assertEquals(List.of(
            new Idents.StringAtom("zebra", (short) 1),
            new Idents.StringAtom("apple", (short) 2),
            new Idents.StringAtom("mango", (short) 3)
        ), entries);
    }

    @Test
    void atomOverflowAtShortMaxValue() {
        var ids = new Idents();
        for (int i = 1; i < Short.MAX_VALUE; i++)
            ids.atomFor("a" + i);
        assertThrows(IllegalStateException.class, () -> ids.atomFor("overflow"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void userDataTagsAllocateFromOneUntil255(boolean light) {
        var ids = new Idents();
        ToIntFunction<Idents> alloc = light ? Idents::allocLightUserDataTag : Idents::allocUserDataTag;
        for (int i = 1; i < 255; i++) assertEquals(i, alloc.applyAsInt(ids));
        assertThrows(IllegalStateException.class, () -> alloc.applyAsInt(ids));
    }
}
