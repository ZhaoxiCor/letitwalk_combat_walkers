package com.combatwalkers.armament.contract;

import com.combatwalkers.content.AimSource;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Immutable, read-only fire-control presentation snapshot of one station
 * (architecture doc §14.9). Every value is a server-side enum or a translation
 * key; the client localises it and never parses localized strings back.
 *
 * <p>The station name is carried alongside the fire-control values so the
 * snapshot is self-contained even for autonomous or fire-group stations that
 * are deliberately absent from the held left/right follower lists.</p>
 *
 * @param stationKey         stable key of the contributing station
 * @param nameKey            translation key of the station display name
 * @param nameArgs           immutable translation arguments, bounded like
 *                           {@link StationReadout#nameArgs()}
 * @param aimSource          configured aiming source (follow mouse / autonomous)
 * @param triggerGroup       logical trigger group bound to the station
 * @param activationMode     how the trigger group is interpreted (hold / toggle)
 * @param admitted           whether CPU / power-grid admission currently holds
 * @param status             last tick's server outcome category
 * @param reason             last tick's server reason, {@link ExecutionReason#NONE}
 *                           when there is no block / idle reason to show
 * @param targetKind         assigned target category, or {@code null} when no
 *                           target is currently assigned
 * @param targetNameKey      translation key of the target name (for example an
 *                           entity description id), empty when there is no target
 * @param trackState         shared-track state of the assigned target, or
 *                           {@code null} when no track is currently assigned
 * @param ballisticDiagnostic bounded explanation of the latest autocannon
 *                           ballistic check, or {@code null} for stations
 *                           without one / before a probe; read-only display data
 */
public record StationFireControlReadout(String stationKey, String nameKey, List<String> nameArgs,
                                         AimSource aimSource, TriggerGroup triggerGroup,
                                         ActivationMode activationMode, boolean admitted,
                                         ExecutionStatus status, ExecutionReason reason,
                                         @Nullable AssistTargetKind targetKind, String targetNameKey,
                                         @Nullable SharedTrackTable.State trackState,
                                         @Nullable BallisticDiagnostic ballisticDiagnostic) {
    /** Maximum number of translation arguments a fire-control readout may carry. */
    public static final int MAX_NAME_ARGS = StationReadout.MAX_NAME_ARGS;
    /** Maximum length of one translation argument, in {@code String.length()} units. */
    public static final int MAX_NAME_ARG_LENGTH = StationReadout.MAX_NAME_ARG_LENGTH;
    /** Maximum length of the target name translation key, in {@code String.length()} units. */
    public static final int MAX_TARGET_NAME_KEY_LENGTH = 160;

    public StationFireControlReadout {
        Objects.requireNonNull(stationKey, "stationKey");
        Objects.requireNonNull(nameKey, "nameKey");
        Objects.requireNonNull(nameArgs, "nameArgs");
        Objects.requireNonNull(aimSource, "aimSource");
        Objects.requireNonNull(triggerGroup, "triggerGroup");
        Objects.requireNonNull(activationMode, "activationMode");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(reason, "reason");
        targetNameKey = targetNameKey == null ? "" : targetNameKey;
        if (targetNameKey.length() > MAX_TARGET_NAME_KEY_LENGTH) {
            throw new IllegalArgumentException("targetNameKey must be at most " + MAX_TARGET_NAME_KEY_LENGTH
                    + " characters, got " + targetNameKey.length());
        }
        if (nameArgs.size() > MAX_NAME_ARGS) {
            throw new IllegalArgumentException("nameArgs must contain at most " + MAX_NAME_ARGS
                    + " entries, got " + nameArgs.size());
        }
        for (String arg : nameArgs) {
            Objects.requireNonNull(arg, "nameArgs entry");
            if (arg.length() > MAX_NAME_ARG_LENGTH) {
                throw new IllegalArgumentException("nameArgs entries must be at most " + MAX_NAME_ARG_LENGTH
                        + " characters, got " + arg.length());
            }
        }
        nameArgs = List.copyOf(nameArgs);
    }

    /** Compatibility constructor for readouts without a ballistic diagnostic. */
    public StationFireControlReadout(String stationKey, String nameKey, List<String> nameArgs,
                                     AimSource aimSource, TriggerGroup triggerGroup,
                                     ActivationMode activationMode, boolean admitted,
                                     ExecutionStatus status, ExecutionReason reason,
                                     @Nullable AssistTargetKind targetKind, String targetNameKey,
                                     @Nullable SharedTrackTable.State trackState) {
        this(stationKey, nameKey, nameArgs, aimSource, triggerGroup, activationMode, admitted,
                status, reason, targetKind, targetNameKey, trackState, null);
    }

    /** Whether a target track is currently assigned to the station. */
    public boolean hasTarget() {
        return targetKind != null && trackState != null;
    }
}
