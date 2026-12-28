package com.combatwalkers.firecontrol.sensor;

import org.jetbrains.annotations.Nullable;

/**
 * Persistent walker radar range modes. Degrees are the total horizontal field
 * of view; wider modes trade scan radius for coverage:
 * 120 deg = 64 blocks, 180 deg = 48 blocks, 360 deg = 32 blocks.
 */
public enum RadarMode {
    FOV_120("fov_120", 120.0F, 1.0D),
    FOV_180("fov_180", 180.0F, 0.75D),
    FOV_360("fov_360", 360.0F, 0.5D);

    public static final RadarMode DEFAULT_MODE = FOV_120;

    private final String serializedName;
    private final float fovDegrees;
    private final double radiusMultiplier;

    RadarMode(String serializedName, float fovDegrees, double radiusMultiplier) {
        this.serializedName = serializedName;
        this.fovDegrees = fovDegrees;
        this.radiusMultiplier = radiusMultiplier;
    }

    /** Stable NBT name; never renamed. */
    public String serializedName() {
        return serializedName;
    }

    public float fovDegrees() {
        return fovDegrees;
    }

    public double radiusMultiplier() {
        return radiusMultiplier;
    }

    public double range() {
        return RadarCapability.DEFAULT_RANGE * radiusMultiplier;
    }

    public RadarCapability capability() {
        return new RadarCapability(range(), fovDegrees,
                RadarCapability.DEFAULT_SCAN_INTERVAL_TICKS, RadarCapability.DEFAULT_MAX_TRACKS);
    }

    public RadarMode next() {
        RadarMode[] modes = values();
        return modes[(ordinal() + 1) % modes.length];
    }

    @Nullable
    public static RadarMode byName(@Nullable String serializedName) {
        if (serializedName == null) {
            return null;
        }
        for (RadarMode mode : values()) {
            if (mode.serializedName.equals(serializedName) || mode.name().equals(serializedName)) {
                return mode;
            }
        }
        return null;
    }
}
