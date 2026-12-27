package com.combatwalkers.firecontrol.policy;

import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Walker-wide, deterministic greedy target allocation (§14.6).
 *
 * <p>The allocator is neutral: stations expose {@link AutonomousStation} and
 * return a {@link EngagementScore} per feasible track or {@code null}. It
 * keeps only transient memory: the last assigned key and the tick it was
 * assigned for each station. Stations are visited by stable id. An existing
 * assignment is sticky while it remains feasible and either the minimum
 * residency has not elapsed or no challenger is clearly better; otherwise the
 * station takes the best feasible track not already assigned to another
 * station. When every feasible track is taken, remaining stations focus the
 * single best track.</p>
 */
public final class EngagementAllocator {
    /** Minimum ticks an assignment stays before a merely-better challenger may replace it. */
    public static final int MIN_RESIDENCY_TICKS = 20;

    private static final class Assignment {
        AssistTargetKey key;
        long sinceTick;
    }

    private final Map<String, Assignment> assignments = new LinkedHashMap<>();

    public void clear() {
        assignments.clear();
    }

    /** Forgets one station's assignment (station detached or reconfigured). */
    public void clearStation(String stationKey) {
        assignments.remove(stationKey);
    }

    @Nullable
    public AssistTargetKey assignedKey(String stationKey) {
        Assignment assignment = assignments.get(stationKey);
        return assignment == null ? null : assignment.key;
    }

    public long assignedSince(String stationKey) {
        Assignment assignment = assignments.get(stationKey);
        return assignment == null ? -1L : assignment.sinceTick;
    }

    /**
     * Computes this tick's assignment for every participant and returns the
     * chosen track per station id. Participants not present in the returned
     * map have no assignment; stale entries are pruned.
     */
    public Map<StationId, SharedTrackTable.TrackView> allocate(ServerLevel level, long gameTime,
                                                              List<SharedTrackTable.TrackView> tracks,
                                                              List<AutonomousStation> participants) {
        List<AutonomousStation> stations = new ArrayList<>(participants);
        stations.sort(Comparator.comparing(station -> station.descriptor().id().value()));
        Map<String, List<Scored>> feasibleByStation = new LinkedHashMap<>();
        for (AutonomousStation station : stations) {
            List<Scored> feasible = new ArrayList<>();
            for (SharedTrackTable.TrackView track : tracks) {
                EngagementScore score = station.scoreEngagement(level, track, gameTime);
                if (score != null) {
                    feasible.add(new Scored(track, score));
                }
            }
            feasible.sort(Scored.ORDER);
            feasibleByStation.put(station.descriptor().id().value(), feasible);
        }

        // Prune stations that are no longer participants or whose track vanished.
        Set<String> activeIds = new HashSet<>(feasibleByStation.keySet());
        assignments.keySet().removeIf(id -> !activeIds.contains(id));

        // Phase 1: keep sticky assignments that are still feasible, and mark
        // which tracks they reserve so later stations prefer fresh targets.
        Map<StationId, Scored> chosen = new LinkedHashMap<>();
        Map<String, Scored> sticky = new HashMap<>();
        Set<AssistTargetKey> reserved = new HashSet<>();
        for (AutonomousStation station : stations) {
            String id = station.descriptor().id().value();
            Assignment current = assignments.get(id);
            if (current == null) {
                continue;
            }
            List<Scored> feasible = feasibleByStation.get(id);
            Scored incumbent = null;
            Scored best = feasible.isEmpty() ? null : feasible.get(0);
            for (Scored candidate : feasible) {
                if (candidate.track.key().equals(current.key)) {
                    incumbent = candidate;
                    break;
                }
            }
            if (incumbent == null) {
                // Track expired or left this station's envelope.
                continue;
            }
            long residentFor = gameTime - current.sinceTick;
            boolean keep = best == null || best == incumbent
                    || residentFor < MIN_RESIDENCY_TICKS
                    || !EngagementScore.clearlyBetter(best.score, incumbent.score);
            if (keep) {
                sticky.put(id, incumbent);
                chosen.put(station.descriptor().id(), incumbent);
                reserved.add(incumbent.track.key());
            }
        }

        // Phase 2: greedy fill in stable station order.
        for (AutonomousStation station : stations) {
            StationId stationId = station.descriptor().id();
            if (chosen.containsKey(stationId)) {
                continue;
            }
            List<Scored> feasible = feasibleByStation.get(stationId.value());
            if (feasible.isEmpty()) {
                continue;
            }
            Scored pick = null;
            for (Scored candidate : feasible) {
                if (!reserved.contains(candidate.track.key())) {
                    pick = candidate;
                    break;
                }
            }
            if (pick == null) {
                // Every feasible track is already taken: focus fire on the
                // highest-priority target.
                pick = feasible.get(0);
            }
            chosen.put(stationId, pick);
            reserved.add(pick.track.key());
        }

        // Apply: a changed key restarts the residency clock.
        Map<StationId, SharedTrackTable.TrackView> result = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        for (AutonomousStation station : stations) {
            StationId stationId = station.descriptor().id();
            Scored pick = chosen.get(stationId);
            if (pick == null) {
                assignments.remove(stationId.value());
                continue;
            }
            seen.add(stationId.value());
            Assignment assignment = assignments.get(stationId.value());
            if (assignment == null || !assignment.key.equals(pick.track.key())) {
                assignment = new Assignment();
                assignment.key = pick.track.key();
                assignment.sinceTick = gameTime;
                assignments.put(stationId.value(), assignment);
            }
            result.put(stationId, pick.track);
        }
        assignments.keySet().removeIf(id -> activeIds.contains(id) && !seen.contains(id));
        return result;
    }

    private record Scored(SharedTrackTable.TrackView track, EngagementScore score) {
        static final Comparator<Scored> ORDER = Comparator
                .comparing((Scored scored) -> scored.score)
                .thenComparing(scored -> scored.track.key().kind())
                .thenComparing(scored -> scored.track.key().id());
    }
}
