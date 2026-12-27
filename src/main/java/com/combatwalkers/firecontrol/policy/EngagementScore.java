package com.combatwalkers.firecontrol.policy;

import java.util.Objects;

/**
 * Neutral, deterministic engagement ranking key (§14.6). Ordered by threat
 * class (higher first), estimated response time in ticks (lower first),
 * flight time in ticks (lower first), remaining threat/health (lower first),
 * and finally the stable target key, which the allocator appends.
 */
public record EngagementScore(int threat, double responseTicks, double flightTicks, double remainingHealth)
        implements Comparable<EngagementScore> {
    /** Currently attacking this walker or its pilot. */
    public static final int THREAT_ATTACKING = 3;
    /** Other armed combat walkers. */
    public static final int THREAT_ARMED_WALKER = 2;
    /** Ordinary hostile creatures / SableLife creatures. */
    public static final int THREAT_HOSTILE_LIVING = 1;
    /** Everything else (other players when a policy allows them, etc.). */
    public static final int THREAT_OTHER = 0;

    public EngagementScore {
        Objects.requireNonNull(responseTicks, "responseTicks");
        if (!Double.isFinite(responseTicks) || !Double.isFinite(flightTicks) || !Double.isFinite(remainingHealth)) {
            throw new IllegalArgumentException("engagement score components must be finite");
        }
    }

    @Override
    public int compareTo(EngagementScore other) {
        int byThreat = Integer.compare(other.threat, threat);
        if (byThreat != 0) {
            return byThreat;
        }
        int byResponse = Double.compare(responseTicks, other.responseTicks);
        if (byResponse != 0) {
            return byResponse;
        }
        int byFlight = Double.compare(flightTicks, other.flightTicks);
        if (byFlight != 0) {
            return byFlight;
        }
        return Double.compare(remainingHealth, other.remainingHealth);
    }

    /**
     * Whether {@code challenger} beats {@code incumbent} clearly enough to
     * justify switching away from a resident assignment: a higher threat
     * class, or the same class with a response time at least 25% shorter.
     */
    public static boolean clearlyBetter(EngagementScore challenger, EngagementScore incumbent) {
        if (challenger.threat != incumbent.threat) {
            return challenger.threat > incumbent.threat;
        }
        if (incumbent.responseTicks <= 0.0D) {
            return false;
        }
        return challenger.responseTicks < incumbent.responseTicks * 0.75D;
    }
}
