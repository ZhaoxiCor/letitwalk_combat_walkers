package com.combatwalkers.client;

import com.combatwalkers.entity.ControlChairSeatEntity;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * Decides which physical keys are exclusively owned by the control chair while its
 * pilot controller is active.
 *
 * <p>A key assigned to a pilot function in the chair keymap must not also reach vanilla
 * or modded key mappings / keyboard shortcuts. Keys without a chair function are left
 * completely untouched so their normal in-game behaviour keeps working while seated.
 */
public final class ChairKeyCapture {
    private ChairKeyCapture() {
    }

    /**
     * True while the local player is actively piloting a control chair with no screen open.
     * Waiting riders and open GUIs (inventory, chat, the keymap editor, ...) are not captured.
     */
    public static boolean isCapturing() {
        Minecraft mc = Minecraft.getInstance();
        return ownsKeys(ChairPilotControl.isActive(), mc.screen == null,
                mc.player != null && mc.player.getVehicle() instanceof ControlChairSeatEntity);
    }

    /**
     * Pure policy check: input is exclusive only while the pilot controller runs, no GUI is
     * open and the local player is actually riding a control-chair seat.
     */
    static boolean ownsKeys(boolean piloting, boolean screenOpen, boolean seatedOnControlChair) {
        return piloting && !screenOpen && seatedOnControlChair;
    }

    /**
     * Pure policy check: a physical key can only be captured when the chair keymap assigns it
     * a pilot function. Unbound keys always stay available to vanilla and other mods.
     */
    static boolean ownsKey(PilotFunction chairFunction, boolean piloting, boolean screenOpen, boolean seatedOnControlChair) {
        return chairFunction != null && ownsKeys(piloting, screenOpen, seatedOnControlChair);
    }

    /**
     * @param glfwKey GLFW key code of a physical keyboard event
     * @return true when the key is bound to a pilot function and the chair currently owns it
     */
    public static boolean capturesGlfwKey(int glfwKey) {
        if (!ChairPilotControl.isActive()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        return ownsKey(ChairKeymap.getFunction(glfwKey), true, mc.screen != null,
                mc.player != null && mc.player.getVehicle() instanceof ControlChairSeatEntity);
    }

    /**
     * Key mappings can also be keyed by scan code or mouse button. Only keyboard keys can be
     * assigned in the chair keymap, so mouse buttons and unknown keys are never captured.
     */
    public static boolean capturesInputKey(InputConstants.Key key) {
        return key.getType() == InputConstants.Type.KEYSYM
                && key.getValue() != InputConstants.UNKNOWN.getValue()
                && capturesGlfwKey(key.getValue());
    }

    public static boolean capturesMapping(KeyMapping mapping) {
        return capturesInputKey(mapping.getKey());
    }
}
