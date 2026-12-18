package net.hollowcube.datafix.fixes;

import net.hollowcube.datafix.DataFix;
import net.hollowcube.datafix.util.DataFixUtils;
import net.hollowcube.datafix.util.Value;

import java.util.List;
import java.util.function.Function;

public record DataComponentRename(
        String oldName,
        String newName,
        Function<Value, Value> transformer
) implements DataFix {

    @Override
    public Value fix(Value dataComponents) {
        // Only used before tooltip_display existed, so hidden_components never needs renaming.
        DataFixUtils.fixComponentIdReferences(dataComponents, oldName, List.of(newName), false);
        var oldComponent = dataComponents.remove(oldName);
        if (oldComponent.isNull()) return null;

        var newComponent = transformer.apply(oldComponent);
        if (newComponent != null) dataComponents.put(newName, newComponent);

        return null;
    }

}
