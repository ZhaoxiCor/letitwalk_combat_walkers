package com.combatwalkers.armament.contract;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable collection of station display snapshots published by the armament
 * coordinator (PLAN 4.2). It is a presentation snapshot only and must never be
 * used to drive stations or the network back.
 *
 * @param stations station readouts in the coordinator's stable station order
 */
public record ArmamentReadout(List<StationReadout> stations) {
    /** A readout with no active stations; also used when armament is cleared. */
    public static final ArmamentReadout EMPTY = new ArmamentReadout(List.of());

    public ArmamentReadout {
        stations = List.copyOf(Objects.requireNonNull(stations, "stations"));
    }

    /**
     * Returns the stations that follow the held trigger of the given side, in
     * the same stable order as {@link #stations()}. Only stations whose
     * {@link StationReadout#followsTrigger()} is {@code true} and whose group is
     * exactly {@code PRIMARY} (left) or {@code SECONDARY} (right) are listed;
     * autonomous and fire-group bindings never follow a HUD side, and passing
     * any group other than those two yields an empty list. Hand weapons are
     * not represented here by this method.
     *
     * <p>The list is immutable. Size limiting, if any, is the caller's
     * responsibility.</p>
     */
    public List<StationReadout> followers(TriggerGroup side) {
        Objects.requireNonNull(side, "side");
        if (side != TriggerGroup.PRIMARY && side != TriggerGroup.SECONDARY) {
            return List.of();
        }
        List<StationReadout> result = new ArrayList<>();
        for (StationReadout station : stations) {
            if (station.followsTrigger() && station.group() == side) {
                result.add(station);
            }
        }
        return List.copyOf(result);
    }
}
