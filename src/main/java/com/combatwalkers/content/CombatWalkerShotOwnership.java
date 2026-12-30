package com.combatwalkers.content;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Explosion;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Ownership trail for ordnance fired by a combat walker's CBC stations.
 *
 * <p>CBC 5.11.7 spawns cannon projectiles without a vanilla owner. The station
 * dispatch arms a transient shooter context around the synchronous native
 * shot; every projectile, fragment burst and explosion produced inside that
 * call inherits the firing walker's UUID. Projectiles keep the UUID in their
 * persistent data, bursts keep it through their tick, and explosions keep it
 * both through their source projectile and an identity map while they run.</p>
 *
 * <p>{@link #isOwnedBy(UUID, CombatWalkerHit, DamageSource)} is the single
 * rejection gate used by {@link CombatWalkerDamage}: a walker's own ordnance
 * can never settle damage against that same walker, while ordnance fired by
 * another walker, another mod or a player remains unaffected.</p>
 */
public final class CombatWalkerShotOwnership {
    private static final String OWNER_TAG = "CombatWalkersShotOwner";
    private static final UUID NO_OWNER = new UUID(0L, 0L);
    private static final ThreadLocal<Deque<UUID>> CONTEXTS = ThreadLocal.withInitial(ArrayDeque::new);
    private static final Map<Explosion, UUID> EXPLOSION_OWNERS = new IdentityHashMap<>();

    private CombatWalkerShotOwnership() {
    }

    /** Marks an effect entity (cannon projectile, burst, ...) as fired by {@code walkerId}. */
    public static void tag(@Nullable Entity effect, @Nullable UUID walkerId) {
        if (effect == null || walkerId == null) {
            return;
        }
        effect.getPersistentData().putUUID(OWNER_TAG, walkerId);
    }

    @Nullable
    public static UUID ownerOf(@Nullable Entity entity) {
        if (entity == null) {
            return null;
        }
        var data = entity.getPersistentData();
        return data.hasUUID(OWNER_TAG) ? data.getUUID(OWNER_TAG) : null;
    }

    /** Copies the owning walker from a projectile to a secondary effect such as a burst. */
    public static void copyOwner(@Nullable Entity source, @Nullable Entity effect) {
        tag(effect, ownerOf(source));
    }

    /** Registers an explosion whose vanilla source entity may be null (for example CBC flak). */
    public static void tagExplosion(@Nullable Explosion explosion, @Nullable Entity projectile) {
        UUID owner = ownerOf(projectile);
        if (explosion != null && owner != null) {
            EXPLOSION_OWNERS.put(explosion, owner);
        }
    }

    @Nullable
    public static UUID ownerOf(@Nullable Explosion explosion) {
        if (explosion == null) {
            return null;
        }
        UUID explicit = EXPLOSION_OWNERS.get(explosion);
        return explicit != null ? explicit : ownerOf(explosion.getDirectSourceEntity());
    }

    public static void forgetExplosion(@Nullable Explosion explosion) {
        if (explosion != null) {
            EXPLOSION_OWNERS.remove(explosion);
        }
    }

    public static void pushContext(@Nullable UUID owner) {
        CONTEXTS.get().push(owner == null ? NO_OWNER : owner);
    }

    public static void popContext() {
        Deque<UUID> stack = CONTEXTS.get();
        if (!stack.isEmpty()) {
            stack.pop();
        }
    }

    @Nullable
    public static UUID currentContext() {
        UUID owner = CONTEXTS.get().peek();
        return owner == null || owner.equals(NO_OWNER) ? null : owner;
    }

    /**
     * Any projectile spawned while a walker shot context is active inherits the
     * shooter. This covers CBC fragment bursts created by a shell or flak
     * detonation, which are added to the level during the same synchronous call.
     */
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        Entity entity = event.getEntity();
        UUID owner = currentContext();
        if (owner != null && entity instanceof Projectile && ownerOf(entity) == null) {
            tag(entity, owner);
        }
    }

    /**
     * True when {@code hit} or {@code source} belongs to the walker identified
     * by {@code walkerId}, either directly through a tagged entity/explosion or
     * transitively while that ordnance is executing on this thread.
     */
    public static boolean isOwnedBy(@Nullable UUID walkerId, @Nullable CombatWalkerHit hit,
                                    @Nullable DamageSource source) {
        if (walkerId == null) {
            return false;
        }
        if (walkerId.equals(currentContext())) {
            return true;
        }
        if (hit != null) {
            if (walkerId.equals(ownerOf(hit.sourceEntity()))
                    || walkerId.equals(ownerOf(hit.directEntity()))) {
                return true;
            }
            if (hit.attackToken() instanceof Explosion explosion
                    && walkerId.equals(ownerOf(explosion))) {
                return true;
            }
        }
        return source != null
                && (walkerId.equals(ownerOf(source.getEntity()))
                || walkerId.equals(ownerOf(source.getDirectEntity())));
    }

    public static void clearAll() {
        CONTEXTS.remove();
        EXPLOSION_OWNERS.clear();
    }
}
