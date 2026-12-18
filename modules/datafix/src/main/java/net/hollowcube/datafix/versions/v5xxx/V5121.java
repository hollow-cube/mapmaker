package net.hollowcube.datafix.versions.v5xxx;

import net.hollowcube.datafix.DataTypes;
import net.hollowcube.datafix.DataVersion;

public class V5121 extends DataVersion {

    public V5121() {
        super(5121);

        addReference(DataTypes.ENTITY, "minecraft:frostbite");
        addReference(DataTypes.ENTITY, "minecraft:ice_ball", field -> field
                .single("Item", DataTypes.ITEM_STACK));
    }

}
