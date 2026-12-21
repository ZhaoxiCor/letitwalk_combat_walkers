package com.combatwalkers.client;

/**
 * Walker front-facing yaw pushed from the server while the local player pilots
 * a Control Chair. Used by Xaero minimap/world map compat to orient the player
 * arrow with the walker's front instead of the seated player's freelook yaw.
 */
public final class WalkerPilotHeading {
    private static boolean active;
    private static float yaw;

    private WalkerPilotHeading() {
    }

    public static void apply(boolean active, float yaw) {
        WalkerPilotHeading.active = active;
        WalkerPilotHeading.yaw = yaw;
    }

    public static void clear() {
        active = false;
        yaw = 0.0F;
    }

    public static boolean isActive() {
        return active && ChairPilotControl.isActive();
    }

    public static float yaw() {
        return yaw;
    }
}
