package com.combatwalkers.content;

import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Collapses one physical attack that reaches a walker through more than one
 * channel in the same game tick (for example a projectile that is reported
 * both by a block-hit event and by an entity hitbox proxy).
 *
 * <p>Deduplication rules per hit type:</p>
 * <ul>
 *   <li>{@code EXPLOSION}: at most one explosion settlement per walker per tick,
 *   whichever channel reports it first. The entity channel and the block channel
 *   receive different damage sources for the same blast, so they cannot share an
 *   entity or token key. Two distinct explosions hitting the same walker in the
 *   same tick also collapse into one.</li>
 *   <li>{@code BLOCK}: at most one block-change fallback per walker per tick.
 *   A block-change fallback is additionally skipped when any other hit already
 *   settled for that walker in the same tick (for example the blast's own
 *   entity channel, or a fast-projectile sweep that already charged the same
 *   shot), so one physical attack is never billed twice.</li>
 *   <li>{@code PROJECTILE}: the direct entity UUID (the projectile itself).</li>
 *   <li>{@code MELEE}: the attacker UUID (source entity, falling back to the
 *   direct entity).</li>
 *   <li>{@code OTHER}: only an explicit identity token. Without one every call is
 *   kept, so multi-hit spells sharing a damage source keep all their hits.</li>
 * </ul>
 *
 * <p>Windows are kept per walker and per game tick only; advancing the tick
 * discards stale windows. The shared instance is meant for the server thread.
 * All methods are safe to call from tests with any game time.</p>
 */
public final class CombatWalkerHitDedup {
    /** Upper bound of distinct attacks remembered per walker in one tick; beyond it dedup fails open. */
    public static final int MAX_ATTACKS_PER_WALKER_PER_TICK = 256;

    private static final CombatWalkerHitDedup SHARED = new CombatWalkerHitDedup();

    private final Map<UUID, Window> windows = new HashMap<>();
    private long lastGameTime = Long.MIN_VALUE;

    public static CombatWalkerHitDedup shared() {
        return SHARED;
    }

    /**
     * Records an attack if it is new for this walker in this tick.
     *
     * @return true when the attack should be settled, false when it is a duplicate
     */
    public boolean accept(UUID walkerId, long gameTime, CombatWalkerHit hit) {
        Entity source = hit.sourceEntity();
        Entity direct = hit.directEntity();
        return accept(walkerId, gameTime, hit.type(),
                direct != null ? direct.getUUID() : null,
                source != null ? source.getUUID() : null,
                hit.attackToken());
    }

    /**
     * UUID-based variant used by {@link #accept(UUID, long, CombatWalkerHit)} and
     * by tests; {@code attackToken} is compared by identity.
     */
    public boolean accept(UUID walkerId, long gameTime, CombatWalkerHitType type,
                          @Nullable UUID directEntityId, @Nullable UUID sourceEntityId,
                          @Nullable Object attackToken) {
        if (walkerId == null || type == null) {
            return true;
        }
        pruneToTick(gameTime);
        AttackKey key = AttackKey.of(type, directEntityId, sourceEntityId, attackToken);
        if (key == null) {
            return true;
        }
        Window window = windows.get(walkerId);
        if (window == null || window.gameTime != gameTime) {
            window = new Window(gameTime);
            windows.put(walkerId, window);
        }
        if (window.keys.size() >= MAX_ATTACKS_PER_WALKER_PER_TICK) {
            return true;
        }
        if (type == CombatWalkerHitType.BLOCK && !window.keys.isEmpty()) {
            return false;
        }
        return window.keys.add(key);
    }

    /**
     * True when an attack with this exact key was already recorded for the
     * walker in {@code gameTime}. Read-only: does not create a window.
     */
    public boolean has(UUID walkerId, long gameTime, CombatWalkerHitType type,
                       @Nullable UUID directEntityId, @Nullable UUID sourceEntityId,
                       @Nullable Object attackToken) {
        if (walkerId == null || type == null) {
            return false;
        }
        Window window = windows.get(walkerId);
        if (window == null || window.gameTime != gameTime) {
            return false;
        }
        AttackKey key = AttackKey.of(type, directEntityId, sourceEntityId, attackToken);
        return key != null && window.keys.contains(key);
    }

    /**
     * True when a collapsed hit of {@code type} ({@code EXPLOSION} or
     * {@code BLOCK}) was already recorded for the walker in {@code gameTime}.
     */
    public boolean hasCollapsed(UUID walkerId, long gameTime, CombatWalkerHitType type) {
        if (walkerId == null || (type != CombatWalkerHitType.EXPLOSION && type != CombatWalkerHitType.BLOCK)) {
            return false;
        }
        Window window = windows.get(walkerId);
        return window != null && window.gameTime == gameTime
                && window.keys.contains(AttackKey.collapsed(type));
    }

    /** Drops every window that is not from {@code gameTime}. */
    public void prune(long gameTime) {
        Iterator<Window> iterator = windows.values().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().gameTime != gameTime) {
                iterator.remove();
            }
        }
        lastGameTime = gameTime;
    }

    /** Forgets every remembered attack. */
    public void clear() {
        windows.clear();
        lastGameTime = Long.MIN_VALUE;
    }

    /** Number of walkers with a remembered window in the current tick; for diagnostics and tests. */
    public int trackedWalkers() {
        return windows.size();
    }

    private void pruneToTick(long gameTime) {
        if (gameTime != lastGameTime) {
            prune(gameTime);
        }
    }

    private static final class Window {
        private final long gameTime;
        private final Set<AttackKey> keys = new HashSet<>();

        private Window(long gameTime) {
            this.gameTime = gameTime;
        }
    }

    private enum KeyKind {
        /** One settlement per walker per tick for blast-like or anonymous block-change hits. */
        COLLAPSED,
        TOKEN,
        DIRECT_ENTITY,
        SOURCE_ENTITY
    }

    private record AttackKey(CombatWalkerHitType type, KeyKind kind, Object value) {
        private static AttackKey collapsed(CombatWalkerHitType type) {
            return new AttackKey(type, KeyKind.COLLAPSED, Boolean.TRUE);
        }

        private static @Nullable AttackKey of(CombatWalkerHitType type, @Nullable UUID directEntityId,
                                              @Nullable UUID sourceEntityId, @Nullable Object attackToken) {
            if (type == CombatWalkerHitType.EXPLOSION || type == CombatWalkerHitType.BLOCK) {
                return collapsed(type);
            }
            if (attackToken != null) {
                return new AttackKey(type, KeyKind.TOKEN, new IdentityToken(attackToken));
            }
            if (type == CombatWalkerHitType.MELEE) {
                UUID attacker = sourceEntityId != null ? sourceEntityId : directEntityId;
                return attacker != null ? new AttackKey(type, KeyKind.SOURCE_ENTITY, attacker) : null;
            }
            if (type == CombatWalkerHitType.PROJECTILE && directEntityId != null) {
                return new AttackKey(type, KeyKind.DIRECT_ENTITY, directEntityId);
            }
            return null;
        }
    }

    private static final class IdentityToken {
        private final Object token;

        private IdentityToken(Object token) {
            this.token = token;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof IdentityToken identity && identity.token == this.token;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(token);
        }
    }
}
