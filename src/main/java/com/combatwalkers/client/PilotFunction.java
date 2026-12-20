package com.combatwalkers.client;

import org.jetbrains.annotations.Nullable;

/**
 * All piloting functions that can be assigned to a key on the control chair keyboard GUI.
 * keyBit is the WalkerControlPayload bit for hold functions (0 for local/gesture functions).
 */
public enum PilotFunction {
    FORWARD("forward", 1),
    BACK("back", 2),
    LEFT("left", 4),
    RIGHT("right", 8),
    SUSPENSION_UP("suspension_up", 16),
    SUSPENSION_DOWN("suspension_down", 32),
    JUMP("jump", 64),
    GALLOP("gallop", 128),
    FLIGHT("flight", 32768),
    DASH("dash", 65536),
    GRAB("grab", 131072),
    CRAB("crab", 262144),
    LEAN("lean", 0),
    LEAN_MODE("lean_mode", 0),
    LIMB_1("limb_1", 0),
    LIMB_2("limb_2", 0),
    LIMB_3("limb_3", 0),
    LIMB_4("limb_4", 0),
    REDSTONE_1("redstone_1", 2048),
    REDSTONE_2("redstone_2", 4096),
    REDSTONE_3("redstone_3", 8192),
    REDSTONE_4("redstone_4", 16384),
    GEAR_UP("gear_up", 0),
    GEAR_DOWN("gear_down", 0);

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
