package com.combatwalkers.client;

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
    FIRE_CONTROL_TOGGLE("fire_control_toggle", 0),
    AIM_ASSIST_TOGGLE("aim_assist_toggle", 0),
    LEAN("lean", 0),
    LEAN_MODE("lean_mode", 0),
    LIMB_1("limb_1", 0),
    LIMB_2("limb_2", 0),
    LIMB_3("limb_3", 0),
    LIMB_4("limb_4", 0),
    GEAR_UP("gear_up", 0),
    GEAR_DOWN("gear_down", 0),
    REDSTONE_CHANNEL("redstone_channel", 0),
    FACE_ACTIVATION("face_activation", 0);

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
