package com.combatwalkers.armament.contract;

import java.util.List;
import java.util.Objects;

/**
 * Immutable display snapshot of one active weapon station (PLAN 4.2).
 *
 * <p>The readout is presentation data only: it never drives a station, and it
 * carries translation keys plus arguments rather than pre-translated text so
 * the client can render it in the player's own language.</p>
 *
 * @param stationKey     stable key of the contributing station
 * @param nameKey        translation key of the station's display name
 * @param nameArgs       immutable translation arguments, at most {@value #MAX_NAME_ARGS}
 *                       entries of at most {@value #MAX_NAME_ARG_LENGTH} characters each
 * @param group          logical trigger group the station is bound to
 * @param mode           activation mode the station is currently driven with
 * @param followsTrigger whether the station follows the held left/right trigger and
 *                       should therefore be listed above the hand HUD panels
 */
public record StationReadout(String stationKey, String nameKey, List<String> nameArgs,
                             TriggerGroup group, ActivationMode mode, boolean followsTrigger) {
    /** Maximum number of translation arguments a readout may carry. */
    public static final int MAX_NAME_ARGS = 4;
    /** Maximum length, in {@code String.length()} units, of one translation argument. */
    public static final int MAX_NAME_ARG_LENGTH = 64;

    public StationReadout {
        Objects.requireNonNull(stationKey, "stationKey");
        Objects.requireNonNull(nameKey, "nameKey");
        Objects.requireNonNull(nameArgs, "nameArgs");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(mode, "mode");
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
}
