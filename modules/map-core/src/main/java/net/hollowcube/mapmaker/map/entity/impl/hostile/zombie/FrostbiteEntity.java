package net.hollowcube.mapmaker.map.entity.impl.hostile.zombie;

import net.hollowcube.mapmaker.map.entity.info.MapEntityInfo;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.metadata.monster.zombie.FrostbiteMeta;

import java.util.UUID;

public class FrostbiteEntity extends AbstractZombieEntity<FrostbiteMeta> {

    public static final MapEntityInfo<FrostbiteEntity> INFO = MapEntityInfo.<FrostbiteEntity>builder(AbstractZombieEntity.INFO)
        .build();

    public FrostbiteEntity(UUID uuid) {
        super(EntityType.FROSTBITE, uuid);
    }
}
