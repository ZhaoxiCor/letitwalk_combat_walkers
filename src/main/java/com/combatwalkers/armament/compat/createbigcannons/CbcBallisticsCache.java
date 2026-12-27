package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.armament.contract.BallisticDiagnostic;
import com.combatwalkers.armament.contract.BallisticResolution;
import com.combatwalkers.firecontrol.ballistics.BallisticSolver;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Bounded cache of autocannon ballistic probe outcomes. Entries contain only
 * the immutable numbers resolved by a probe, its structured diagnostic and a
 * defensive single-round sample used as the lookup key; no temporary
 * projectile entity is retained.
 *
 * <p>Identity covers the exact resolved round (item + components, including
 * the first round polled read-only from an ammo container) and the dimension,
 * whose gravity/drag multipliers are part of the profile. Datapack reloads
 * invalidate the whole cache. Unknown rounds are cached as unresolved too, so
 * repeated ticks do not repeatedly construct throwaway projectiles or re-log
 * the same explanation.</p>
 */
public final class CbcBallisticsCache {
    private static final int MAX_ENTRIES = 64;
    private static final Object LOCK = new Object();
    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static long generation;
    private static long probes;

    /** Profile and diagnostic produced by one cached live probe. */
    public record Result(@Nullable BallisticSolver.Profile profile, BallisticDiagnostic diagnostic) {
        public Result {
            if (diagnostic == null) {
                throw new IllegalArgumentException("diagnostic is required");
            }
            if (diagnostic.resolution() == BallisticResolution.FULL && profile == null) {
                throw new IllegalArgumentException("FULL diagnostic requires a verified profile");
            }
        }
    }

    private record Entry(ResourceKey<Level> dimension, ItemStack round, @Nullable BallisticSolver.Profile profile,
                         BallisticDiagnostic diagnostic, long generation) {
    }

    private CbcBallisticsCache() {
    }

    /** Looks up or probes the profile for the next round in {@code rawRound}. */
    @Nullable
    public static BallisticSolver.Profile get(ServerLevel level, @Nullable ItemStack rawRound) {
        return resolve(level, rawRound).profile();
    }

    /**
     * Resolves the next round and returns both the verified profile (or null)
     * and the bounded server-side diagnostic. Verified and rejected non-empty
     * rounds are cached identically, so repeated diagnostics never re-probe
     * per tick.
     */
    public static Result resolve(@Nullable ServerLevel level, @Nullable ItemStack rawRound) {
        if (level == null || rawRound == null || rawRound.isEmpty()) {
            return unresolved(BallisticResolution.NO_ROUND, "");
        }
        CbcRoundBallistics.RoundRead read = CbcRoundBallistics.readNextRound(rawRound);
        if (read.failure() != null) {
            return unresolved(read.failure(), CbcRoundBallistics.registeredId(rawRound));
        }
        ItemStack round = read.round();
        ResourceKey<Level> dimension = level.dimension();
        synchronized (LOCK) {
            for (int i = 0; i < ENTRIES.size(); i++) {
                Entry entry = ENTRIES.get(i);
                if (entry.generation == generation && entry.dimension.equals(dimension)
                        && ItemStack.matches(entry.round, round)) {
                    if (i != ENTRIES.size() - 1) {
                        ENTRIES.add(ENTRIES.remove(i));
                    }
                    return new Result(entry.profile(), entry.diagnostic());
                }
            }
            // Probe outside the lock would allow duplicate concurrent misses;
            // server ticks are single-threaded and the bounded work is tiny.
            CbcRoundBallistics.ProbeResult probe = CbcRoundBallistics.probeRoundDetailed(level, round);
            probes++;
            if (ENTRIES.size() >= MAX_ENTRIES) {
                ENTRIES.remove(0);
            }
            ENTRIES.add(new Entry(dimension, round.copyWithCount(1), probe.profile(), probe.diagnostic(), generation));
            return new Result(probe.profile(), probe.diagnostic());
        }
    }

    private static Result unresolved(BallisticResolution resolution, String roundId) {
        return new Result(null, new BallisticDiagnostic(resolution, roundId));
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
