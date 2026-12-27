package com.combatwalkers.firecontrol.track;

import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.sensor.TargetObservation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Per-walker, in-memory shared track table (architecture doc §14.5).
 *
 * <p>All stations of one walker read the same tracks. Tracks never touch the
 * disk: they are rebuilt from the observation sources after a reload,
 * dimension change or seat change. Observation sources call
 * {@link #beginScan()}, then {@link #observe(long, TargetObservation)} for
 * every candidate they saw this cycle, then {@link #endScan(long)}. Tracks
 * not seen in a scan become {@link State#PREDICTED} (extrapolated, decaying
 * quality, never allowed to fire) and are removed once they have been lost
 * longer than {@link #LOST_TIMEOUT_TICKS}.</p>
 */
public final class SharedTrackTable {
    /** Upper bound of simultaneously tracked targets per walker. */
    public static final int MAX_TRACKS = 16;
    /** A target lost for more than this many ticks is removed. */
    public static final int LOST_TIMEOUT_TICKS = 10;
    /** Number of ticks an observation stays fresh enough to be "observed". */
    public static final int OBSERVED_WINDOW_TICKS = 5;
    /** Nominal interval between sensor scans. */
    public static final int SCAN_INTERVAL_TICKS = 5;
    /** Velocity smoothing factor shared with the crosshair tracker. */
    public static final double VELOCITY_SMOOTHING = 0.35D;
    /** Hard cap on estimated target speed, blocks per tick. */
    public static final double MAX_SPEED_PER_TICK = 3.0D;
    private static final double RANGE_EPSILON = 1.0E-6D;

    public enum State {
        /** Seen by the latest scan and still inside the freshness window. */
        OBSERVED,
        /** Not seen by the latest scan: extrapolated from velocity, cannot fire. */
        PREDICTED
    }

    /**
     * Immutable per-tick view of one track. {@code center}/{@code bounds} are
     * the extrapolated values at the requested tick: the last observation for
     * an observed track, last observation plus velocity times age for a
     * predicted one.
     */
    public record TrackView(AssistTargetKey key, AssistTargetKind kind, Vec3 center, AABB bounds,
                            Vec3 velocityPerTick, long firstSeenTick, long lastSeenTick,
                            State state, int observedTicks, String nameKey) {
        public TrackView {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(center, "center");
            Objects.requireNonNull(bounds, "bounds");
            Objects.requireNonNull(velocityPerTick, "velocityPerTick");
            Objects.requireNonNull(state, "state");
            nameKey = nameKey == null ? "" : nameKey;
        }

        /** True when the track was observed recently enough to be fired on. */
        public boolean observable(long now) {
            return state == State.OBSERVED && now >= lastSeenTick
                    && now - lastSeenTick <= OBSERVED_WINDOW_TICKS;
        }

        /** Freshness/visibility quality in {@code [0, 1]}. */
        public double quality(long now) {
            long age = Math.max(0L, now - lastSeenTick);
            double freshness = Math.max(0.0D, 1.0D - (double) age / (double) LOST_TIMEOUT_TICKS);
            if (state == State.PREDICTED) {
                freshness *= 0.5D;
            }
            double continuity = Math.min(1.0D, observedTicks / 20.0D);
            return freshness * (0.5D + 0.5D * continuity);
        }
    }

    private static final class Entry {
        final AssistTargetKey key;
        Vec3 lastCenter;
        AABB lastBounds;
        Vec3 velocity = Vec3.ZERO;
        long firstSeenTick;
        long lastSeenTick;
        State state = State.OBSERVED;
        int observedTicks = 1;
        String nameKey;

        Entry(TargetObservation observation, long now) {
            this.key = observation.key();
            this.lastCenter = observation.center();
            this.lastBounds = observation.bounds();
            this.firstSeenTick = now;
            this.lastSeenTick = now;
            this.nameKey = observation.nameKey();
        }
    }

    private final Map<AssistTargetKey, Entry> tracks = new LinkedHashMap<>();

    public void clear() {
        tracks.clear();
    }

    public int size() {
        return tracks.size();
    }

    public void beginScan() {
        // A scan cycle is defined by its game time: any observation source
        // (look-around scan or crosshair source) that recorded a track at the
        // cycle's tick counts as "seen". Nothing to reset here.
    }

    /**
     * Records one observation of the current scan cycle. A new target starts
     * with zero velocity; an existing one updates its smoothed velocity from
     * the centre delta since the previous observation (0.35 smoothing, 3
     * blocks/tick cap). Calling twice for the same key in one cycle only
     * refreshes position, bounds and tick.
     */
    public void observe(long gameTime, TargetObservation observation) {
        Objects.requireNonNull(observation, "observation");
        Entry entry = tracks.get(observation.key());
        if (entry == null) {
            if (tracks.size() >= MAX_TRACKS) {
                evictOne();
            }
            entry = new Entry(observation, gameTime);
            tracks.put(entry.key, entry);
            return;
        }
        Vec3 center = observation.center();
        if (entry.lastSeenTick != gameTime) {
            // Velocity estimation uses consecutive observations, whether or
            // not the previous cycle was missed (predicted tracks resume).
            long dt = gameTime - entry.lastSeenTick;
            if (dt > 0L && dt <= LOST_TIMEOUT_TICKS) {
                Vec3 instant = center.subtract(entry.lastCenter).scale(1.0D / (double) dt);
                if (!finite(instant)) {
                    instant = Vec3.ZERO;
                }
                double speed = instant.length();
                if (speed > MAX_SPEED_PER_TICK) {
                    instant = instant.scale(MAX_SPEED_PER_TICK / speed);
                }
                entry.velocity = entry.velocity.scale(1.0D - VELOCITY_SMOOTHING)
                        .add(instant.scale(VELOCITY_SMOOTHING));
            }
            entry.observedTicks = entry.state == State.OBSERVED ? entry.observedTicks + 1 : 1;
        }
        entry.lastCenter = center;
        entry.lastBounds = observation.bounds();
        if (!observation.nameKey().isEmpty()) {
            entry.nameKey = observation.nameKey();
        }
        entry.lastSeenTick = gameTime;
        entry.state = State.OBSERVED;
    }

    /**
     * Closes a scan cycle: tracks that were not observed in this cycle become
     * predicted (if they were observed) and tracks lost longer than the
     * timeout are removed.
     */
    public void endScan(long gameTime) {
        Iterator<Map.Entry<AssistTargetKey, Entry>> iterator = tracks.entrySet().iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next().getValue();
            if (entry.lastSeenTick == gameTime) {
                continue;
            }
            if (entry.state == State.OBSERVED) {
                entry.state = State.PREDICTED;
                entry.observedTicks = 0;
            }
            if (gameTime - entry.lastSeenTick > LOST_TIMEOUT_TICKS) {
                iterator.remove();
            }
        }
    }

    /**
     * Advances the table by one tick: observed tracks whose observation went
     * stale (for example because no autonomous station was active and the
     * scanner did not run) become predicted, and expired tracks are removed.
     */
    public void advance(long gameTime) {
        Iterator<Map.Entry<AssistTargetKey, Entry>> iterator = tracks.entrySet().iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next().getValue();
            long age = gameTime - entry.lastSeenTick;
            if (age > LOST_TIMEOUT_TICKS) {
                iterator.remove();
                continue;
            }
            if (entry.state == State.OBSERVED && age > OBSERVED_WINDOW_TICKS) {
                entry.state = State.PREDICTED;
                entry.observedTicks = 0;
            }
        }
    }

    /** Immutable snapshot of every track evaluated at {@code gameTime}. */
    public List<TrackView> snapshot(long gameTime) {
        List<TrackView> views = new ArrayList<>(tracks.size());
        for (Entry entry : tracks.values()) {
            views.add(view(entry, gameTime));
        }
        return views;
    }

    @Nullable
    public TrackView track(AssistTargetKey key, long gameTime) {
        Entry entry = tracks.get(key);
        return entry == null ? null : view(entry, gameTime);
    }

    private static TrackView view(Entry entry, long gameTime) {
        long age = Math.max(0L, gameTime - entry.lastSeenTick);
        Vec3 center = entry.lastCenter;
        AABB bounds = entry.lastBounds;
        if (entry.state == State.PREDICTED && age > 0L) {
            Vec3 offset = entry.velocity.scale((double) age);
            center = entry.lastCenter.add(offset);
            bounds = entry.lastBounds.move(offset);
        }
        return new TrackView(entry.key, entry.key.kind(), center, bounds, entry.velocity,
                entry.firstSeenTick, entry.lastSeenTick, entry.state,
                entry.state == State.OBSERVED ? entry.observedTicks : 0, entry.nameKey);
    }

    private void evictOne() {
        Entry worst = null;
        for (Entry entry : tracks.values()) {
            if (worst == null) {
                worst = entry;
                continue;
            }
            int compare = Long.compare(entry.lastSeenTick, worst.lastSeenTick);
            if (compare < 0 || compare == 0 && entry.state == State.PREDICTED && worst.state == State.OBSERVED) {
                worst = entry;
            }
        }
        if (worst != null) {
            tracks.remove(worst.key);
        }
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }

    /** Deterministic display/diagnostic order: observed first, then key. */
    public static Comparator<TrackView> displayOrder(long gameTime) {
        return Comparator.comparing((TrackView view) -> view.state() != State.OBSERVED)
                .thenComparing(view -> view.key().kind())
                .thenComparing(view -> view.key().id());
    }
}
