package com.combatwalkers.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Client-side key -> pilot function mapping for the Combat Walker Control Chair.
 * Stored in config/letitwalk_combat_walkers_keymap.json. Every key can be assigned any PilotFunction
 * (or cleared). Mappings are deliberately player-wide, not per-block.
 */
public final class ChairKeymap {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<Integer, PilotFunction> BINDINGS = new TreeMap<>();
    private static final Map<PilotFunction, int[]> BY_FUNCTION = new EnumMap<>(PilotFunction.class);
    private static boolean loaded;
    private static int revision;

    private ChairKeymap() {
    }

    public static void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        BINDINGS.clear();
        Path path = configPath();
        boolean readFile = false;
        try {
            if (Files.exists(path)) {
                JsonElement root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8));
                if (root.isJsonObject()) {
                    readFile = true;
                    for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject().entrySet()) {
                        PilotFunction function = PilotFunction.byId(entry.getValue().getAsString());
                        if (function == null) {
                            continue;
                        }
                        try {
                            int glfwKey = Integer.parseInt(entry.getKey());
                            BINDINGS.put(glfwKey, function);
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("[letitwalk_combat_walkers] Failed to read keymap {}", path, e);
        }
        if (!readFile) {
            applyDefaults();
            save();
        }
        rebuildIndex();
    }

    private static Path configPath() {
        return FMLPaths.CONFIGDIR.get().resolve("letitwalk_combat_walkers_keymap.json");
    }

    private static void applyDefaults() {
        BINDINGS.clear();
        // Matches let_it_walk's default pilot controls.
        BINDINGS.put(GLFW.GLFW_KEY_W, PilotFunction.FORWARD);
        BINDINGS.put(GLFW.GLFW_KEY_S, PilotFunction.BACK);
        BINDINGS.put(GLFW.GLFW_KEY_A, PilotFunction.LEFT);
        BINDINGS.put(GLFW.GLFW_KEY_D, PilotFunction.RIGHT);
        BINDINGS.put(GLFW.GLFW_KEY_UP, PilotFunction.FORWARD);
        BINDINGS.put(GLFW.GLFW_KEY_DOWN, PilotFunction.BACK);
        BINDINGS.put(GLFW.GLFW_KEY_LEFT, PilotFunction.LEFT);
        BINDINGS.put(GLFW.GLFW_KEY_RIGHT, PilotFunction.RIGHT);
        BINDINGS.put(GLFW.GLFW_KEY_SPACE, PilotFunction.JUMP);
        BINDINGS.put(GLFW.GLFW_KEY_LEFT_CONTROL, PilotFunction.GALLOP);
        BINDINGS.put(GLFW.GLFW_KEY_X, PilotFunction.SUSPENSION_UP);
        BINDINGS.put(GLFW.GLFW_KEY_Z, PilotFunction.SUSPENSION_DOWN);
        BINDINGS.put(GLFW.GLFW_KEY_G, PilotFunction.FLIGHT);
        BINDINGS.put(GLFW.GLFW_KEY_F, PilotFunction.DASH);
        BINDINGS.put(GLFW.GLFW_KEY_R, PilotFunction.GRAB);
        BINDINGS.put(GLFW.GLFW_KEY_V, PilotFunction.CRAB);
        BINDINGS.put(GLFW.GLFW_KEY_LEFT_ALT, PilotFunction.LEAN);
        BINDINGS.put(GLFW.GLFW_KEY_TAB, PilotFunction.LEAN_MODE);
        BINDINGS.put(GLFW.GLFW_KEY_1, PilotFunction.LIMB_1);
        BINDINGS.put(GLFW.GLFW_KEY_2, PilotFunction.LIMB_2);
        BINDINGS.put(GLFW.GLFW_KEY_3, PilotFunction.LIMB_3);
        BINDINGS.put(GLFW.GLFW_KEY_4, PilotFunction.LIMB_4);
        BINDINGS.put(GLFW.GLFW_KEY_Q, PilotFunction.REDSTONE_3);
        BINDINGS.put(GLFW.GLFW_KEY_E, PilotFunction.REDSTONE_4);
    }

    private static void rebuildIndex() {
        BY_FUNCTION.clear();
        Map<PilotFunction, List<Integer>> temp = new EnumMap<>(PilotFunction.class);
        for (Map.Entry<Integer, PilotFunction> entry : BINDINGS.entrySet()) {
            temp.computeIfAbsent(entry.getValue(), ignored -> new ArrayList<>()).add(entry.getKey());
        }
        for (Map.Entry<PilotFunction, List<Integer>> entry : temp.entrySet()) {
            int[] keys = new int[entry.getValue().size()];
            for (int i = 0; i < keys.length; i++) {
                keys[i] = entry.getValue().get(i);
            }
            BY_FUNCTION.put(entry.getKey(), keys);
        }
        revision++;
    }

    @Nullable
    public static PilotFunction getFunction(int glfwKey) {
        ensureLoaded();
        return BINDINGS.get(glfwKey);
    }

    public static void setFunction(int glfwKey, @Nullable PilotFunction function) {
        ensureLoaded();
        if (function == null) {
            BINDINGS.remove(glfwKey);
        } else {
            BINDINGS.put(glfwKey, function);
        }
        rebuildIndex();
        save();
    }

    public static void resetDefaults() {
        ensureLoaded();
        applyDefaults();
        rebuildIndex();
        save();
    }

    public static int revision() {
        ensureLoaded();
        return revision;
    }

    public static List<Integer> keysFor(PilotFunction function) {
        ensureLoaded();
        int[] keys = BY_FUNCTION.get(function);
        if (keys == null) {
            return List.of();
        }
        List<Integer> list = new ArrayList<>(keys.length);
        for (int key : keys) {
            list.add(key);
        }
        return list;
    }

    public static boolean isDown(PilotFunction function, long window) {
        ensureLoaded();
        int[] keys = BY_FUNCTION.get(function);
        if (keys == null) {
            return false;
        }
        for (int key : keys) {
            if (InputConstants.isKeyDown(window, key)) {
                return true;
            }
        }
        return false;
    }

    private static void save() {
        try {
            Path path = configPath();
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            JsonObject object = new JsonObject();
            for (Map.Entry<Integer, PilotFunction> entry : BINDINGS.entrySet()) {
                object.addProperty(Integer.toString(entry.getKey()), entry.getValue().name());
            }
            Files.writeString(path, GSON.toJson(object), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("[letitwalk_combat_walkers] Failed to save keymap", e);
        }
    }
}
