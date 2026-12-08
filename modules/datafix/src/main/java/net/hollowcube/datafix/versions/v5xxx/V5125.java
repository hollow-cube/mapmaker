package net.hollowcube.datafix.versions.v5xxx;

import net.hollowcube.datafix.DataTypes;
import net.hollowcube.datafix.DataVersion;
import net.hollowcube.datafix.util.Value;

public class V5125 extends DataVersion {

    public V5125() {
        super(5125);

        addFix(DataTypes.DATA_COMPONENTS, V5125::fixDefaultComponentSounds);
    }

    private static Value fixDefaultComponentSounds(Value dataComponents) {
        var equippable = dataComponents.get("minecraft:equippable");
        putIfAbsent(equippable, "equip_sound", "minecraft:item.armor.equip_generic");
        putIfAbsent(equippable, "shearing_sound", "minecraft:item.shears.snip");
        putIfAbsent(dataComponents.get("minecraft:consumable"), "sound", "minecraft:entity.generic.eat");
        return null;
    }

    private static void putIfAbsent(Value component, String key, String value) {
        if (component.isMapLike() && component.get(key).isNull())
            component.put(key, value);
    }

}
