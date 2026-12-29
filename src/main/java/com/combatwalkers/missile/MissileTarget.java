package com.combatwalkers.missile;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** An entity or a specific local point carried by a Sable sublevel. */
public final class MissileTarget {
    private static final String TYPE_KEY = "target_type";
    private static final String UUID_KEY = "target_uuid";
    private static final String X_KEY = "target_local_x";
    private static final String Y_KEY = "target_local_y";
    private static final String Z_KEY = "target_local_z";
    private static final byte ENTITY = 1;
    private static final byte SUBLEVEL = 2;

    @Nullable private final Entity entity;
    @Nullable private final ServerSubLevel subLevel;
    private final Vec3 localPoint;

    private MissileTarget(Entity entity) {
        this.entity = entity;
        this.subLevel = null;
        this.localPoint = Vec3.ZERO;
    }

    private MissileTarget(ServerSubLevel subLevel, Vec3 localPoint) {
        this.entity = null;
        this.subLevel = subLevel;
        this.localPoint = localPoint;
    }

    public static MissileTarget entity(Entity entity) {
        return new MissileTarget(entity);
    }

    public static MissileTarget subLevel(ServerSubLevel member, Vec3 localPoint) {
        return new MissileTarget(member, localPoint);
    }

    public Vec3 center() {
        if (entity != null) return entity.getBoundingBox().getCenter();
        if (subLevel != null && !subLevel.isRemoved()) return subLevel.logicalPose().transformPosition(localPoint);
        return Vec3.ZERO;
    }

    /** Returns the target point's estimated world velocity in blocks per game tick. */
    public Vec3 velocity() {
        if (entity != null) return entity.getDeltaMovement();
        if (subLevel == null || subLevel.isRemoved()) return Vec3.ZERO;
        Vec3 now = subLevel.logicalPose().transformPosition(localPoint);
        Vec3 previous = subLevel.lastPose().transformPosition(localPoint);
        return now.subtract(previous);
    }

    public boolean isValid() {
        if (entity != null) return entity.isAlive() && !entity.isRemoved();
        return subLevel != null && !subLevel.isRemoved();
    }

    public boolean isIn(Level level) {
        if (entity != null) return entity.level() == level;
        return subLevel != null && subLevel.getLevel() == level;
    }

    @Nullable
    public Entity entity() {
        return entity;
    }

    @Nullable
    UUID memberId() {
        return subLevel == null ? null : subLevel.getUniqueId();
    }

    /** Stores a stable UUID and local coordinates, never a stale runtime object reference. */
    public void save(CompoundTag tag) {
        if (entity != null) {
            tag.putByte(TYPE_KEY, ENTITY);
            tag.putUUID(UUID_KEY, entity.getUUID());
        } else if (subLevel != null) {
            tag.putByte(TYPE_KEY, SUBLEVEL);
            tag.putUUID(UUID_KEY, subLevel.getUniqueId());
            tag.putDouble(X_KEY, localPoint.x);
            tag.putDouble(Y_KEY, localPoint.y);
            tag.putDouble(Z_KEY, localPoint.z);
        }
    }

    @Nullable
    public static MissileTarget load(Level level, CompoundTag tag) {
        if (!(level instanceof ServerLevel server) || !tag.hasUUID(UUID_KEY)) return null;
        UUID id = tag.getUUID(UUID_KEY);
        if (tag.getByte(TYPE_KEY) == ENTITY) {
            Entity entity = server.getEntity(id);
            return entity == null || !entity.isAlive() ? null : entity(entity);
        }
        if (tag.getByte(TYPE_KEY) != SUBLEVEL) return null;
        var container = ServerSubLevelContainer.getContainer(server);
        if (container == null) return null;
        SubLevel found = container.getSubLevel(id);
        if (!(found instanceof ServerSubLevel member) || member.isRemoved()) return null;
        Vec3 localPoint = new Vec3(tag.getDouble(X_KEY), tag.getDouble(Y_KEY), tag.getDouble(Z_KEY));
        return subLevel(member, localPoint);
    }
}
