package com.combatwalkers.client;

import com.combatwalkers.content.CoolingControlFlags;
import com.combatwalkers.content.FlightControlFlags;
import org.jetbrains.annotations.Nullable;

/**
 * All piloting functions that can be assigned to a key on the control chair keyboard GUI.
 * keyBit is the WalkerControlPayload bit for hold functions (0 for local/gesture functions).
 * REDSTONE_CHANNEL and FACE_ACTIVATION are independent assignable functions whose extra
 * configuration (frequency items / marked faces) is edited in the right-hand panel.
 */
public enum PilotFunction {
    FORWARD("forward", 1),
    BACK("back", 2),
    LEFT("left", 4),
    RIGHT("right", 8),
    SUSPENSION_UP("suspension_up", 16),
    SUSPENSION_DOWN("suspension_down", 32),
    JUMP("jump", 64),
    FLIGHT_DESCEND("flight_descend", FlightControlFlags.DESCEND),
    GALLOP("gallop", 128),
    FLIGHT("flight", 32768),
    DASH("dash", 65536),
    GRAB("grab", 131072),
    CRAB("crab", 262144),
    JET_ASSIST_BOOST("jet_assist_boost", 0),
    JET_ASSIST_STEER("jet_assist_steer", 0),
    ACTIVE_COOLING("active_cooling", CoolingControlFlags.ACTIVE_COOLING),
    FIRE_CONTROL_TOGGLE("fire_control_toggle", 0),
    AIM_ASSIST_TOGGLE("aim_assist_toggle", 0),
    RADAR_RANGE("radar_range", 0),
    SWITCH_MISSILE_TARGET("switch_missile_target", 0),
    LEAN("lean", 0),
    LEAN_MODE("lean_mode", 0),
    LIMB_1("limb_1", 0),
    LIMB_2("limb_2", 0),
    LIMB_3("limb_3", 0),
    LIMB_4("limb_4", 0),
    GEAR_UP("gear_up", 0),
    GEAR_DOWN("gear_down", 0),
    REDSTONE_CHANNEL("redstone_channel", 0),
    FACE_ACTIVATION("face_activation", 0),
    // Armament trigger groups (PLAN 7.1). keyBit stays 0: these bits travel in
    // the unified CombatWalkerTriggerPayload mask, not in WalkerControlPayload.
    // No default physical key is assigned to them.
    AUTO_FIRE_1("auto_fire_1", 0),
    AUTO_FIRE_2("auto_fire_2", 0),
    AUTO_FIRE_3("auto_fire_3", 0),
    AUTO_FIRE_4("auto_fire_4", 0),
    FIRE_GROUP_1("fire_group_1", 0),
    FIRE_GROUP_2("fire_group_2", 0),
    FIRE_GROUP_3("fire_group_3", 0),
    FIRE_GROUP_4("fire_group_4", 0);

    private final String id;
    private final int keyBit;

    PilotFunction(String id, int keyBit) {
        this.id = id;
        this.keyBit = keyBit;
    }

    public int keyBit() {
        return keyBit;
    }

    public String fullKey() {
        return "gui.letitwalk_combat_walkers.function." + id;
    }

    public String shortKey() {
        return "gui.letitwalk_combat_walkers.short." + id;
    }

    @Nullable
    public static PilotFunction byId(String id) {
        for (PilotFunction function : values()) {
            if (function.id.equals(id) || function.name().equals(id)) {
                return function;
            }
        }
        return null;
    }
}
