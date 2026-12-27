package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.firecontrol.ballistics.BallisticSolver;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Bounded cache of verified CBC round profiles. Entries contain only the
 * immutable numbers resolved by a probe plus a defensive single-round sample
 * used as the lookup key; no temporary projectile entity is retained.
 *
 * <p>Identity covers the exact resolved round (item + components, including
 * the first round polled read-only from an ammo container) and the dimension,
 * whose gravity/drag multipliers are part of the profile. Datapack reloads
 * invalidate the whole cache. Unknown rounds are cached as unresolved too, so
 * repeated ticks do not repeatedly construct throwaway projectiles.</p>
 */
public final class CbcBallisticsCache {
    private static final int MAX_ENTRIES = 64;
    private static final Object LOCK = new Object();
    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static long generation;
    private static long probes;

    private record Entry(ResourceKey<Level> dimension, ItemStack round, @Nullable BallisticSolver.Profile profile,
                         long generation) {
    }

    private CbcBallisticsCache() {
    }

    /** Looks up or probes the profile for the next round in {@code rawRound}. */
    @Nullable
    public static BallisticSolver.Profile get(ServerLevel level, @Nullable ItemStack rawRound) {
        if (level == null || rawRound == null || rawRound.isEmpty()) {
            return null;
        }
        ItemStack round = CbcRoundBallistics.currentRound(rawRound);
        if (round.isEmpty()) {
            return null;
        }
        ResourceKey<Level> dimension = level.dimension();
        synchronized (LOCK) {
            for (int i = 0; i < ENTRIES.size(); i++) {
                Entry entry = ENTRIES.get(i);
                if (entry.generation == generation && entry.dimension.equals(dimension)
                        && ItemStack.matches(entry.round, round)) {
                    if (i != ENTRIES.size() - 1) {
                        ENTRIES.add(ENTRIES.remove(i));
                    }
                    return entry.profile;
                }
            }
            // Probe outside the lock would allow duplicate concurrent misses;
            // server ticks are single-threaded and the bounded work is tiny.
            BallisticSolver.Profile profile = CbcRoundBallistics.probeRound(level, round);
            probes++;
            if (ENTRIES.size() >= MAX_ENTRIES) {
                ENTRIES.remove(0);
            }
            ENTRIES.add(new Entry(dimension, round.copyWithCount(1), profile, generation));
            return profile;
        }
    }

    /** Drops every profile after a datapack/server lifecycle boundary. */
    public static void invalidateAll() {
        synchronized (LOCK) {
            generation++;
            ENTRIES.clear();
        }
    }

    /** Number of real live probes performed since process start (diagnostics/tests). */
    public static long probeCount() {
        synchronized (LOCK) {
            return probes;
        }
    }

    public static int size() {
        synchronized (LOCK) {
            return ENTRIES.size();
        }
    }
}
