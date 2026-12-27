package com.combatwalkers.content;

import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.TriggerGroup;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Fire binding assigned to one mounted cannon station (PLAN 4.1 / 4.2).
 *
 * <p>The wire ids and serialized names are a persistent and network contract:
 * existing entries must never be renumbered or renamed, new entries may only
 * be appended. Values of {@link #serializedName()} are the lower-case names
 * written to the optional {@code Assignment} NBT tag of a cannon entry.</p>
 *
 * <p>Binding matrix (architecture doc §14.2 — trigger axis only; the aim
 * source is the independent {@link AimSource} axis):</p>
 * <ul>
 *     <li>{@link #FOLLOW_LEFT} / {@link #FOLLOW_RIGHT}: wire ids 0 / 1, held
 *     with the legacy left/right mouse trigger ({@code PRIMARY}/{@code SECONDARY}),
 *     allowed for both cannon families.</li>
 *     <li>{@link #AUTONOMOUS_1}..{@link #AUTONOMOUS_4}: wire ids 10..13,
 *     latched {@code TOGGLE} on {@code AUTONOMOUS_1..4} (displayed as fire
 *     groups), allowed for both cannon families.</li>
 *     <li>{@link #FIRE_GROUP_1}..{@link #FIRE_GROUP_4}: wire ids 20..23,
 *     held {@code HOLD} on {@code FIRE_1..4} (displayed as auto-fire groups),
 *     autocannons only.</li>
 * </ul>
 */
public enum FireAssignment {
    FOLLOW_LEFT(0, "follow_left", "PRIMARY", ActivationMode.HOLD),
    FOLLOW_RIGHT(1, "follow_right", "SECONDARY", ActivationMode.HOLD),
    AUTONOMOUS_1(10, "autonomous_1", "AUTONOMOUS_1", ActivationMode.TOGGLE),
    AUTONOMOUS_2(11, "autonomous_2", "AUTONOMOUS_2", ActivationMode.TOGGLE),
    AUTONOMOUS_3(12, "autonomous_3", "AUTONOMOUS_3", ActivationMode.TOGGLE),
    AUTONOMOUS_4(13, "autonomous_4", "AUTONOMOUS_4", ActivationMode.TOGGLE),
    FIRE_GROUP_1(20, "fire_group_1", "FIRE_1", ActivationMode.HOLD),
    FIRE_GROUP_2(21, "fire_group_2", "FIRE_2", ActivationMode.HOLD),
    FIRE_GROUP_3(22, "fire_group_3", "FIRE_3", ActivationMode.HOLD),
    FIRE_GROUP_4(23, "fire_group_4", "FIRE_4", ActivationMode.HOLD);

    /** Number of autonomous groups available to autocannons. */
    public static final int AUTONOMOUS_GROUP_COUNT = 4;
    /** Number of held fire groups available to autocannons. */
    public static final int FIRE_GROUP_COUNT = 4;

    /** All ten trigger bindings are legal for autocannons (§14.2). */
    private static final List<FireAssignment> AUTOCANNON_ALLOWED = List.of(
            FOLLOW_LEFT, FOLLOW_RIGHT,
            AUTONOMOUS_1, AUTONOMOUS_2, AUTONOMOUS_3, AUTONOMOUS_4,
            FIRE_GROUP_1, FIRE_GROUP_2, FIRE_GROUP_3, FIRE_GROUP_4);
    /** Big cannons use held left/right and the latched groups; never FIRE_GROUP_n. */
    private static final List<FireAssignment> BIG_CANNON_ALLOWED = List.of(
            FOLLOW_LEFT, FOLLOW_RIGHT,
            AUTONOMOUS_1, AUTONOMOUS_2, AUTONOMOUS_3, AUTONOMOUS_4);

    private static final Map<Integer, FireAssignment> BY_WIRE_ID;
    private static final Map<String, FireAssignment> BY_NAME;

    static {
        Map<Integer, FireAssignment> byWireId = new HashMap<>();
        Map<String, FireAssignment> byName = new HashMap<>();
        for (FireAssignment assignment : values()) {
            if (byWireId.putIfAbsent(assignment.wireId, assignment) != null) {
                throw new IllegalStateException("Duplicate FireAssignment wire id: " + assignment.wireId);
            }
            if (byName.putIfAbsent(assignment.serializedName, assignment) != null) {
                throw new IllegalStateException("Duplicate FireAssignment name: " + assignment.serializedName);
            }
        }
        BY_WIRE_ID = Map.copyOf(byWireId);
        BY_NAME = Map.copyOf(byName);
    }

    private final int wireId;
    private final String serializedName;
    private final String triggerGroupName;
    private final ActivationMode activationMode;

    FireAssignment(int wireId, String serializedName, String triggerGroupName, ActivationMode activationMode) {
        if (wireId < 0) {
            throw new IllegalArgumentException("wireId must not be negative: " + wireId);
        }
        if (serializedName == null || serializedName.isBlank()) {
            throw new IllegalArgumentException("serializedName must not be blank");
        }
        if (triggerGroupName == null || triggerGroupName.isBlank()) {
            throw new IllegalArgumentException("triggerGroupName must not be blank");
        }
        this.wireId = wireId;
        this.serializedName = serializedName;
        this.triggerGroupName = triggerGroupName;
        this.activationMode = Objects.requireNonNull(activationMode, "activationMode");
    }

    /** Stable numeric wire id; persisted/networked and never renumbered. */
    public int wireId() {
        return wireId;
    }

    /** Stable lower-case NBT name such as {@code fire_group_2}; never renamed. */
    public String serializedName() {
        return serializedName;
    }

    /**
     * Name of the bound {@link TriggerGroup} constant ({@code PRIMARY},
     * {@code SECONDARY}, {@code AUTONOMOUS_1..4} or {@code FIRE_1..4}).
     */
    public String triggerGroupName() {
        return triggerGroupName;
    }

    /**
     * Logical trigger group driven by this binding. Follow bindings map to the
     * legacy {@code PRIMARY}/{@code SECONDARY} groups; autonomous and fire group
     * bindings map to the constants appended to {@link TriggerGroup}.
     *
     * @throws IllegalStateException if the referenced {@link TriggerGroup}
     *                               constant has not been defined yet
     */
    public TriggerGroup triggerGroup() {
        try {
            return TriggerGroup.valueOf(triggerGroupName);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("TriggerGroup." + triggerGroupName
                    + " is not defined; the trigger group extension must be applied before resolving "
                    + name() + " (" + serializedName + ")", ex);
        }
    }

    /** How the bound trigger group's intent is interpreted for this binding. */
    public ActivationMode activationMode() {
        return activationMode;
    }

    /** True for the latched groups {@code AUTONOMOUS_1..4}. */
    public boolean isAuto() {
        return this == AUTONOMOUS_1 || this == AUTONOMOUS_2 || this == AUTONOMOUS_3 || this == AUTONOMOUS_4;
    }

    /** True for the held autocannon groups {@code FIRE_GROUP_1..4}. */
    public boolean isFireGroup() {
        return this == FIRE_GROUP_1 || this == FIRE_GROUP_2 || this == FIRE_GROUP_3 || this == FIRE_GROUP_4;
    }

    /** True for {@link #FOLLOW_LEFT} and {@link #FOLLOW_RIGHT}. */
    public boolean isFollow() {
        return this == FOLLOW_LEFT || this == FOLLOW_RIGHT;
    }

    /**
     * Whether this binding may be attached to a cannon of the given family.
     * Autocannons accept all ten bindings; big cannons accept held left/right
     * and the latched {@code AUTONOMOUS_1..4} groups, never {@code FIRE_GROUP_n}.
     */
    public boolean isAllowedFor(CannonMountInfo.Family family) {
        Objects.requireNonNull(family, "family");
        return switch (this) {
            case FOLLOW_LEFT, FOLLOW_RIGHT -> true;
            case AUTONOMOUS_1, AUTONOMOUS_2, AUTONOMOUS_3, AUTONOMOUS_4 -> true;
            case FIRE_GROUP_1, FIRE_GROUP_2, FIRE_GROUP_3, FIRE_GROUP_4 ->
                    family == CannonMountInfo.Family.AUTOCANNON;
        };
    }

    /**
     * All legal bindings for a cannon family, in canonical UI cycling order:
     * follow-left, follow-right, then the latched and the held group bindings
     * that are legal for the family.
     */
    public static List<FireAssignment> allowedFor(CannonMountInfo.Family family) {
        Objects.requireNonNull(family, "family");
        return switch (family) {
            case AUTOCANNON -> AUTOCANNON_ALLOWED;
            case BIG_CANNON -> BIG_CANNON_ALLOWED;
        };
    }

    /**
     * Looks up a binding by wire id.
     *
     * @return the matching binding, or {@code null} if the id is unknown
     */
    public static FireAssignment byWireId(int wireId) {
        return BY_WIRE_ID.get(wireId);
    }

    /**
     * Looks up a binding by its serialized NBT name. Matching is exact and
     * case-sensitive; unknown or {@code null} names yield {@code null} so
     * callers can treat the saved assignment as absent without losing the rest
     * of the cannon entry.
     */
    public static FireAssignment byName(String serializedName) {
        return serializedName == null ? null : BY_NAME.get(serializedName);
    }
}
