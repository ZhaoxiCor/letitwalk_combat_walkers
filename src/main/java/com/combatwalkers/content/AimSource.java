package com.combatwalkers.content;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Aiming source of one assembled CBC cannon mount (architecture doc §14.2).
 *
 * <p>This is the first axis of the two-axis cannon configuration and is
 * persisted independently from the trigger binding ({@link FireAssignment}).
 * Wire ids and serialized names are a persistent and network contract:
 * existing entries are never renumbered or renamed.</p>
 *
 * <ul>
 *     <li>{@link #FOLLOW_MOUSE}: the barrel follows the pilot crosshair
 *     (direct, or assisted lock when fire control 2 is active). Legal for every
 *     cannon family.</li>
 *     <li>{@link #AUTONOMOUS}: self-directed engagement from the walker's
 *     shared track table. Autocannons only.</li>
 * </ul>
 */
public enum AimSource {
    FOLLOW_MOUSE(0, "follow_mouse"),
    AUTONOMOUS(1, "autonomous");

    private static final List<AimSource> AUTOCANNON_ALLOWED = List.of(FOLLOW_MOUSE, AUTONOMOUS);
    private static final List<AimSource> BIG_CANNON_ALLOWED = List.of(FOLLOW_MOUSE);

    private static final Map<Integer, AimSource> BY_WIRE_ID;
    private static final Map<String, AimSource> BY_NAME;

    static {
        Map<Integer, AimSource> byWireId = new HashMap<>();
        Map<String, AimSource> byName = new HashMap<>();
        for (AimSource source : values()) {
            if (byWireId.putIfAbsent(source.wireId, source) != null) {
                throw new IllegalStateException("Duplicate AimSource wire id: " + source.wireId);
            }
            if (byName.putIfAbsent(source.serializedName, source) != null) {
                throw new IllegalStateException("Duplicate AimSource name: " + source.serializedName);
            }
        }
        BY_WIRE_ID = Map.copyOf(byWireId);
        BY_NAME = Map.copyOf(byName);
    }

    private final int wireId;
    private final String serializedName;

    AimSource(int wireId, String serializedName) {
        if (wireId < 0) {
            throw new IllegalArgumentException("wireId must not be negative: " + wireId);
        }
        if (serializedName == null || serializedName.isBlank()) {
            throw new IllegalArgumentException("serializedName must not be blank");
        }
        this.wireId = wireId;
        this.serializedName = serializedName;
    }

    /** Stable numeric wire id; persisted/networked and never renumbered. */
    public int wireId() {
        return wireId;
    }

    /** Stable lower-case NBT name such as {@code follow_mouse}; never renamed. */
    public String serializedName() {
        return serializedName;
    }

    /** True for {@link #AUTONOMOUS}. */
    public boolean isAutonomous() {
        return this == AUTONOMOUS;
    }

    /** Whether this aim source may be attached to a cannon of the given family. */
    public boolean isAllowedFor(CannonMountInfo.Family family) {
        Objects.requireNonNull(family, "family");
        return switch (this) {
            case FOLLOW_MOUSE -> true;
            case AUTONOMOUS -> family == CannonMountInfo.Family.AUTOCANNON;
        };
    }

    /** All legal aim sources for a cannon family, in canonical cycling order. */
    public static List<AimSource> allowedFor(CannonMountInfo.Family family) {
        Objects.requireNonNull(family, "family");
        return switch (family) {
            case AUTOCANNON -> AUTOCANNON_ALLOWED;
            case BIG_CANNON -> BIG_CANNON_ALLOWED;
        };
    }

    /**
     * Looks up an aim source by wire id.
     *
     * @return the matching source, or {@code null} if the id is unknown
     */
    public static AimSource byWireId(int wireId) {
        return BY_WIRE_ID.get(wireId);
    }

    /**
     * Looks up an aim source by its serialized NBT name. Unknown or
     * {@code null} names yield {@code null}; a missing {@code AimSource} tag on
     * an old save is read as {@link #FOLLOW_MOUSE} and never as autonomous.
     */
    public static AimSource byName(String serializedName) {
        return serializedName == null ? null : BY_NAME.get(serializedName);
    }
}
