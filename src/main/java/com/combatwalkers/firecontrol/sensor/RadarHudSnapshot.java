package com.combatwalkers.firecontrol.sensor;

import java.util.List;
import java.util.Objects;

/**
 * Immutable server-generated radar display snapshot. It is transient and is
 * replaced only by a new radar scan; it never contains target UUIDs.
 */
public record RadarHudSnapshot(double range, float fovDegrees, float frameYaw, List<RadarHudContact> contacts) {
    public RadarHudSnapshot {
        if (!Double.isFinite(range) || range <= 0.0D) {
            throw new IllegalArgumentException("range must be finite and positive: " + range);
        }
        if (!Float.isFinite(fovDegrees) || fovDegrees <= 0.0F || fovDegrees > 360.0F) {
            throw new IllegalArgumentException("fovDegrees must be in (0, 360]: " + fovDegrees);
        }
        if (!Float.isFinite(frameYaw)) {
            throw new IllegalArgumentException("frameYaw must be finite: " + frameYaw);
        }
        Objects.requireNonNull(contacts, "contacts");
        if (contacts.size() > RadarCapability.DEFAULT_MAX_TRACKS) {
            throw new IllegalArgumentException("too many radar HUD contacts: " + contacts.size());
        }
        contacts = List.copyOf(contacts);
    }
}
