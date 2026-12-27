package com.combatwalkers.firecontrol.policy;

import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/**
 * Implemented by stations that can be driven by the walker's autonomous
 * engagement layer. The station adapter owns the weapon-specific geometry
 * (range, elevation, muzzle speed, ballistics); the neutral allocator only
 * compares the returned scores and applies the walker-wide greedy assignment.
 */
public interface AutonomousStation extends WeaponStation {
    /**
     * Hard filter + ranking for one track on this station. Returns
     * {@code null} when the track is not engageable by this station right now
     * (wrong family, out of range, outside elevation limits, ...). A predicted
     * track may stay feasible for extrapolated tracking; the station's tick is
     * still responsible for refusing to fire on it. Must be cheap and
     * side-effect free: the allocator calls it for every candidate track.
     */
    @Nullable
    EngagementScore scoreEngagement(ServerLevel level, SharedTrackTable.TrackView track, long gameTime);
}
