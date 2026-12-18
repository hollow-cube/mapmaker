package net.hollowcube.mapmaker.map.util.datafix.versions;

import com.google.auto.service.AutoService;
import net.hollowcube.datafix.DataTypes;
import net.hollowcube.datafix.DataVersion;
import net.hollowcube.datafix.ExternalDataFix;
import net.hollowcube.datafix.util.Value;

import java.util.Locale;

import static net.hollowcube.datafix.util.DataFixUtils.namespaced;

/// Sits at 5136 rather than vanilla's last fix (5125) so that worlds saved by 26.4 release candidates
/// (stamped 5135) are upgraded too. Both fixes are idempotent.
@AutoService(ExternalDataFix.class)
public class V5136_1 extends DataVersion implements ExternalDataFix {

    public V5136_1() {
        super(5136, 1);

        addFix(DataTypes.DATA_COMPONENTS, V5136_1::fixUnsplitTooltip);
        addFix(DataTypes.ENTITY, "minecraft:marker", V5136_1::fixRemovedEmitterParticle);
    }

    /// Keeps named and lored items rendering their tooltips unwrapped, as they did before 26.4 added
    /// `split_lines` (default true) to `tooltip_display`.
    private static Value fixUnsplitTooltip(Value dataComponents) {
        if (dataComponents.get("minecraft:custom_name").isNull() && dataComponents.get("minecraft:lore").isNull())
            return null;

        var tooltipDisplay = dataComponents.get("minecraft:tooltip_display");
        if (tooltipDisplay.isMapLike()) {
            tooltipDisplay.put("split_lines", false);
        } else {
            var unsplit = Value.emptyMap();
            unsplit.put("split_lines", false);
            dataComponents.put("minecraft:tooltip_display", unsplit);
        }
        return null;
    }

    /// 26.4 removed the `item_snowball` particle; vanilla snowballs now spawn `item` particles of a snowball.
    private static Value fixRemovedEmitterParticle(Value marker) {
        var data = marker.get("data");
        if (!data.isMapLike() || !"mapmaker:particle_emitter".equals(data.get("type").as(String.class, null)))
            return null;

        var particle = data.get("particle").as(String.class, null);
        if (particle == null || !"minecraft:item_snowball".equals(namespaced(particle.toLowerCase(Locale.ROOT))))
            return null;

        data.put("particle", "minecraft:item");
        data.put("item", "minecraft:snowball");
        return null;
    }
}
