package com.combatwalkers.client;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Standard ANSI 104-key keyboard layout, in key-unit coordinates (1 unit = 16 px).
 * Includes 61 main-block keys, 16 function-row keys, 6 navigation keys, 4 arrows and 17 numpad keys.
 */
public final class KeyboardLayout {
    public static final int KEY_COUNT = 104;
    public static final float UNIT = 16.0F;
    public static final float WIDTH_UNITS = 23.5F;
    public static final float HEIGHT_UNITS = 6.5F;

    public record KeyDef(int glfw, String cap, float x, float y, float w, float h) {
    }

    private static final List<KeyDef> KEYS = new ArrayList<>(KEY_COUNT);

    private static final float NAV_X = 15.75F;
    private static final float NUM_X = 19.5F;
    private static final float F_ROW = 0.0F;
    private static final float ROW_1 = 1.5F;
    private static final float ROW_2 = 2.5F;
    private static final float ROW_3 = 3.5F;
    private static final float ROW_4 = 4.5F;
    private static final float ROW_5 = 5.5F;

    static {
        // Function row: Esc, F1-F12, PrintScreen, ScrollLock, Pause
        add(GLFW.GLFW_KEY_ESCAPE, "Esc", 0, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_F1, "F1", 2, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_F2, "F2", 3, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_F3, "F3", 4, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_F4, "F4", 5, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_F5, "F5", 6.5F, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_F6, "F6", 7.5F, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_F7, "F7", 8.5F, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_F8, "F8", 9.5F, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_F9, "F9", 11, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_F10, "F10", 12, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_F11, "F11", 13, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_F12, "F12", 14, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_PRINT_SCREEN, "PrtSc", NAV_X, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_SCROLL_LOCK, "ScrLk", NAV_X + 1, F_ROW, 1, 1);
        add(GLFW.GLFW_KEY_PAUSE, "Pause", NAV_X + 2, F_ROW, 1, 1);

        // Number row
        add(GLFW.GLFW_KEY_GRAVE_ACCENT, "`", 0, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_1, "1", 1, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_2, "2", 2, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_3, "3", 3, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_4, "4", 4, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_5, "5", 5, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_6, "6", 6, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_7, "7", 7, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_8, "8", 8, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_9, "9", 9, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_0, "0", 10, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_MINUS, "-", 11, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_EQUAL, "=", 12, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_BACKSPACE, "Bksp", 13, ROW_1, 2, 1);
        // Nav row 1
        add(GLFW.GLFW_KEY_INSERT, "Ins", NAV_X, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_HOME, "Home", NAV_X + 1, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_PAGE_UP, "PgUp", NAV_X + 2, ROW_1, 1, 1);
        // Numpad row 1
        add(GLFW.GLFW_KEY_NUM_LOCK, "Num", NUM_X, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_KP_DIVIDE, "/", NUM_X + 1, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_KP_MULTIPLY, "*", NUM_X + 2, ROW_1, 1, 1);
        add(GLFW.GLFW_KEY_KP_SUBTRACT, "-", NUM_X + 3, ROW_1, 1, 1);

        // QWERTY row
        add(GLFW.GLFW_KEY_TAB, "Tab", 0, ROW_2, 1.5F, 1);
        add(GLFW.GLFW_KEY_Q, "Q", 1.5F, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_W, "W", 2.5F, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_E, "E", 3.5F, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_R, "R", 4.5F, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_T, "T", 5.5F, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_Y, "Y", 6.5F, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_U, "U", 7.5F, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_I, "I", 8.5F, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_O, "O", 9.5F, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_P, "P", 10.5F, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_LEFT_BRACKET, "[", 11.5F, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_RIGHT_BRACKET, "]", 12.5F, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_BACKSLASH, "\\", 13.5F, ROW_2, 1.5F, 1);
        // Nav row 2
        add(GLFW.GLFW_KEY_DELETE, "Del", NAV_X, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_END, "End", NAV_X + 1, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_PAGE_DOWN, "PgDn", NAV_X + 2, ROW_2, 1, 1);
        // Numpad row 2 (Add spans rows 2-3)
        add(GLFW.GLFW_KEY_KP_7, "7", NUM_X, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_KP_8, "8", NUM_X + 1, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_KP_9, "9", NUM_X + 2, ROW_2, 1, 1);
        add(GLFW.GLFW_KEY_KP_ADD, "+", NUM_X + 3, ROW_2, 1, 2);

        // Home row
        add(GLFW.GLFW_KEY_CAPS_LOCK, "Caps", 0, ROW_3, 1.75F, 1);
        add(GLFW.GLFW_KEY_A, "A", 1.75F, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_S, "S", 2.75F, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_D, "D", 3.75F, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_F, "F", 4.75F, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_G, "G", 5.75F, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_H, "H", 6.75F, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_J, "J", 7.75F, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_K, "K", 8.75F, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_L, "L", 9.75F, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_SEMICOLON, ";", 10.75F, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_APOSTROPHE, "'", 11.75F, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_ENTER, "Enter", 12.75F, ROW_3, 2.25F, 1);
        // Numpad row 3
        add(GLFW.GLFW_KEY_KP_4, "4", NUM_X, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_KP_5, "5", NUM_X + 1, ROW_3, 1, 1);
        add(GLFW.GLFW_KEY_KP_6, "6", NUM_X + 2, ROW_3, 1, 1);

        // Shift row
        add(GLFW.GLFW_KEY_LEFT_SHIFT, "LShift", 0, ROW_4, 2.25F, 1);
        add(GLFW.GLFW_KEY_Z, "Z", 2.25F, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_X, "X", 3.25F, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_C, "C", 4.25F, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_V, "V", 5.25F, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_B, "B", 6.25F, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_N, "N", 7.25F, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_M, "M", 8.25F, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_COMMA, ",", 9.25F, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_PERIOD, ".", 10.25F, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_SLASH, "/", 11.25F, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_RIGHT_SHIFT, "RShift", 12.25F, ROW_4, 2.75F, 1);
        // Arrow Up
        add(GLFW.GLFW_KEY_UP, "Up", NAV_X + 1, ROW_4, 1, 1);
        // Numpad row 4 (Enter spans rows 4-5)
        add(GLFW.GLFW_KEY_KP_1, "1", NUM_X, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_KP_2, "2", NUM_X + 1, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_KP_3, "3", NUM_X + 2, ROW_4, 1, 1);
        add(GLFW.GLFW_KEY_KP_ENTER, "Ent", NUM_X + 3, ROW_4, 1, 2);

        // Bottom row
        add(GLFW.GLFW_KEY_LEFT_CONTROL, "LCtrl", 0, ROW_5, 1.25F, 1);
        add(GLFW.GLFW_KEY_LEFT_SUPER, "LWin", 1.25F, ROW_5, 1.25F, 1);
        add(GLFW.GLFW_KEY_LEFT_ALT, "LAlt", 2.5F, ROW_5, 1.25F, 1);
        add(GLFW.GLFW_KEY_SPACE, "Space", 3.75F, ROW_5, 6.25F, 1);
        add(GLFW.GLFW_KEY_RIGHT_ALT, "RAlt", 10.0F, ROW_5, 1.25F, 1);
        add(GLFW.GLFW_KEY_RIGHT_SUPER, "RWin", 11.25F, ROW_5, 1.25F, 1);
        add(GLFW.GLFW_KEY_MENU, "Menu", 12.5F, ROW_5, 1.25F, 1);
        add(GLFW.GLFW_KEY_RIGHT_CONTROL, "RCtrl", 13.75F, ROW_5, 1.25F, 1);
        // Arrows Left/Down/Right
        add(GLFW.GLFW_KEY_LEFT, "Lt", NAV_X, ROW_5, 1, 1);
        add(GLFW.GLFW_KEY_DOWN, "Dn", NAV_X + 1, ROW_5, 1, 1);
        add(GLFW.GLFW_KEY_RIGHT, "Rt", NAV_X + 2, ROW_5, 1, 1);
        // Numpad row 5
        add(GLFW.GLFW_KEY_KP_0, "0", NUM_X, ROW_5, 2, 1);
        add(GLFW.GLFW_KEY_KP_DECIMAL, ".", NUM_X + 2, ROW_5, 1, 1);

        if (KEYS.size() != KEY_COUNT) {
            throw new IllegalStateException("Keyboard layout must contain exactly 104 keys, got " + KEYS.size());
        }
    }

    private KeyboardLayout() {
    }

    private static void add(int glfw, String cap, float x, float y, float w, float h) {
        KEYS.add(new KeyDef(glfw, cap, x, y, w, h));
    }

    public static List<KeyDef> keys() {
        return KEYS;
    }
}
