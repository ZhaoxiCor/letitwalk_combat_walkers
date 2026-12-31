package com.combatwalkers.missile;

import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.firecontrol.sensor.SubLevelIndex;
import com.combatwalkers.iff.IffRelation;
import com.combatwalkers.iff.IffService;
import com.combatwalkers.network.PilotAuthority;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Server-only contacts. No pilot, rendering-distance or network-watcher prerequisite. */
public final class AutonomousTargets {
    private AutonomousTargets() {}

    public record Key(UUID id, boolean body) {
        public Key unit(ServerLevel level) {
            return body ? new Key(IffService.groupId(level, id), true) : this;
        }
    }
    public record Contact(Key key, IffRelation relation, Vec3 center, double distanceSq) {}

    public static List<Contact> scan(ServerLevel level, BlockPos computer, Set<UUID> own, Vec3 origin, double range) {
        List<Contact> result = new ArrayList<>();
        Iterable<? extends LivingEntity> entities = CombatWalkersConfig.IFF_LOCK_MOBS.get()
                ? level.getEntitiesOfClass(LivingEntity.class, new AABB(origin, origin).inflate(range)) : level.players();
        for (LivingEntity entity : entities) {
            Vec3 center = entity.getBoundingBox().getCenter();
            double d = center.distanceToSqr(origin);
            if (d > range * range || !entity.isAlive() || entity.isSpectator() || !entity.isPickable()
                    || MissileTargets.blacklisted(entity)) continue;
            IffRelation relation = IffService.relation(level, computer, entity);
            if (relation.canLock()) result.add(new Contact(new Key(entity.getUUID(), false), relation, center, d));
        }
        var container = SubLevelContainer.getContainer(level);
        if (container != null) {
            for (UUID id : SubLevelIndex.bodies(level, container)) {
                if (own.contains(id) || !(container.getSubLevel(id) instanceof ServerSubLevel body) || body.isRemoved()) continue;
                AABB box = body.boundingBox().toMojang();
                double d = box.distanceToSqr(origin);
                if (d > range * range) continue;
                IffRelation relation = IffService.relation(level, computer, id);
                if (relation.canLock()) result.add(new Contact(new Key(id, true), relation, box.getCenter(), d));
            }
        }
        result.sort(java.util.Comparator.comparingDouble(Contact::distanceSq).thenComparing(c -> c.key().id()));
        return result;
    }

    /** Repeat authorization and sight from the live muzzle even between sweeps. */
    public static @Nullable MissileTarget resolve(ServerLevel level, BlockPos computer, Set<UUID> own,
            Key key, Vec3 origin, double range, boolean hostileOnly) {
        if (!key.body()) {
            if (!(level.getEntity(key.id()) instanceof LivingEntity living) || !living.isAlive()
                    || !living.isPickable() || living.isSpectator() || MissileTargets.blacklisted(living)) return null;
            IffRelation relation = IffService.relation(level, computer, living);
            if (!relation.canLock() || hostileOnly && relation != IffRelation.HOSTILE) return null;
            Vec3 center = living.getBoundingBox().getCenter();
            if (origin.distanceToSqr(center) > range * range || !PilotAuthority.loadedRayEnd(level, origin, center).equals(center)) return null;
            return level.clip(ray(origin, center, own)).getType() == HitResult.Type.MISS
                    ? MissileTarget.entity(living) : null;
        }
        var container = SubLevelContainer.getContainer(level);
        if (container == null || own.contains(key.id())
                || !(container.getSubLevel(key.id()) instanceof ServerSubLevel body) || body.isRemoved()) return null;
        IffRelation relation = IffService.relation(level, computer, key.id());
        if (!relation.canLock() || hostileOnly && relation != IffRelation.HOSTILE) return null;
        AABB box = body.boundingBox().toMojang();
        if (box.distanceToSqr(origin) > range * range) return null;
        // Prefer a real surface point, including on hollow frames and off-centre turrets.
        for (int i = 0; i < 7; i++) {
            double side = (i % 2 == 0 ? -0.4 : 0.4);
            Vec3 offset = box.getCenter().subtract(origin);
            Vec3 direction = switch (i) {
                case 1, 2 -> offset.add(side * box.getXsize(), 0, 0);
                case 3, 4 -> offset.add(0, side * box.getYsize(), 0);
                case 5, 6 -> offset.add(0, 0, side * box.getZsize());
                default -> offset;
            };
            Vec3 end = origin.add(direction.normalize().scale(Math.min(range, direction.length() + box.getSize() * 3 + 1)));
            var hit = level.clip(ray(origin, PilotAuthority.loadedRayEnd(level, origin, end), own));
            if (hit.getType() == HitResult.Type.BLOCK && Sable.HELPER.getContaining(level, hit.getBlockPos()) == body) {
                return MissileTarget.subLevel(body, hit.getLocation());
            }
        }
        return null;
    }

    private static ClipContext ray(Vec3 from, Vec3 to, Set<UUID> own) {
        var clip = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
        if (clip instanceof ClipContextExtension ext) {
            ext.sable$setSubLevelIgnoring(sub -> own.contains(sub.getUniqueId()));
        }
        return clip;
    }

    public static void report(ServerLevel level, MissileTarget target, boolean locked) {
        MissileThreats.track(level, target, locked);
    }
}
