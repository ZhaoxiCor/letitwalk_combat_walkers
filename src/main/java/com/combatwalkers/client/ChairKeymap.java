package com.combatwalkers.client;

import com.combatwalkers.content.FaceRef;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Client-side 104-key binding table: each key can hold one pilot function, a redstone
 * channel (0 = off, 1..MAX_CHANNEL) and a list of marked walker block faces.
 * Stored in config/letitwalk_combat_walkers_keymap.json.
 */
public final class ChairKeymap {
    public static final int MAX_CHANNEL = 16;
    public static final int MAX_FACES_PER_KEY = 64;

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<Integer, KeyBinding> BINDINGS = new TreeMap<>();
    private static final Map<PilotFunction, int[]> BY_FUNCTION = new EnumMap<>(PilotFunction.class);
    private static boolean loaded;
    private static int revision;

    private ChairKeymap() {
    }

    public static final class KeyBinding {
        @Nullable
        private PilotFunction function;
        private int channel;
        private final List<FaceRef> faces = new ArrayList<>();

        @Nullable
        public PilotFunction function() {
            return function;
        }

        public int channel() {
            return channel;
        }

        public List<FaceRef> faces() {
            return Collections.unmodifiableList(faces);
        }

        public boolean isEmpty() {
            return function == null && channel == 0 && faces.isEmpty();
        }

        private KeyBinding copy() {
            KeyBinding copy = new KeyBinding();
            copy.function = function;
            copy.channel = channel;
            copy.faces.addAll(faces);
            return copy;
        }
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
                    readMappings(root.getAsJsonObject());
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

    private static void readMappings(JsonObject root) {
        if (root.has("keys") && root.get("keys").isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("keys").entrySet()) {
                int glfwKey;
                try {
                    glfwKey = Integer.parseInt(entry.getKey());
                } catch (NumberFormatException ignored) {
                    continue;
                }
                if (!entry.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject object = entry.getValue().getAsJsonObject();
                KeyBinding binding = new KeyBinding();
                if (object.has("function")) {
                    binding.function = PilotFunction.byId(object.get("function").getAsString());
                }
                if (object.has("channel")) {
                    binding.channel = Math.max(0, Math.min(MAX_CHANNEL, object.get("channel").getAsInt()));
                }
                if (object.has("faces") && object.get("faces").isJsonArray()) {
                    for (JsonElement faceElement : object.getAsJsonArray("faces")) {
                        FaceRef face = readFace(faceElement);
                        if (face != null && !binding.faces.contains(face) && binding.faces.size() < MAX_FACES_PER_KEY) {
                            binding.faces.add(face);
                        }
                    }
                }
                if (!binding.isEmpty()) {
                    BINDINGS.put(glfwKey, binding);
                }
            }
            return;
        }
        // Legacy v1 format: flat { "87": "FORWARD", ... }
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            PilotFunction function = PilotFunction.byId(entry.getValue().getAsString());
            if (function == null) {
                continue;
            }
            try {
                KeyBinding binding = new KeyBinding();
                binding.function = function;
                BINDINGS.put(Integer.parseInt(entry.getKey()), binding);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    @Nullable
    private static FaceRef readFace(JsonElement element) {
        if (!element.isJsonObject()) {
            return null;
        }
        JsonObject object = element.getAsJsonObject();
        if (!object.has("face")) {
            return null;
        }
        Direction face = Direction.byName(object.get("face").getAsString());
        if (face == null) {
            return null;
        }
        int x;
        int y;
        int z;
        if (object.has("pos") && object.get("pos").isJsonArray() && object.getAsJsonArray("pos").size() == 3) {
            JsonArray pos = object.getAsJsonArray("pos");
            x = pos.get(0).getAsInt();
            y = pos.get(1).getAsInt();
            z = pos.get(2).getAsInt();
        } else if (object.has("x") && object.has("y") && object.has("z")) {
            x = object.get("x").getAsInt();
            y = object.get("y").getAsInt();
            z = object.get("z").getAsInt();
        } else {
            return null;
        }
        return new FaceRef(new BlockPos(x, y, z), face);
    }

    private static Path configPath() {
        return FMLPaths.CONFIGDIR.get().resolve("letitwalk_combat_walkers_keymap.json");
    }

    private static KeyBinding bindingForWrite(int glfwKey) {
        return BINDINGS.computeIfAbsent(glfwKey, ignored -> new KeyBinding());
    }

    private static void cleanup(int glfwKey) {
        KeyBinding binding = BINDINGS.get(glfwKey);
        if (binding != null && binding.isEmpty()) {
            BINDINGS.remove(glfwKey);
        }
    }

    private static void applyDefaults() {
        BINDINGS.clear();
        putFunction(GLFW.GLFW_KEY_W, PilotFunction.FORWARD);
        putFunction(GLFW.GLFW_KEY_S, PilotFunction.BACK);
        putFunction(GLFW.GLFW_KEY_A, PilotFunction.LEFT);
        putFunction(GLFW.GLFW_KEY_D, PilotFunction.RIGHT);
        putFunction(GLFW.GLFW_KEY_UP, PilotFunction.FORWARD);
        putFunction(GLFW.GLFW_KEY_DOWN, PilotFunction.BACK);
        putFunction(GLFW.GLFW_KEY_LEFT, PilotFunction.LEFT);
        putFunction(GLFW.GLFW_KEY_RIGHT, PilotFunction.RIGHT);
        putFunction(GLFW.GLFW_KEY_SPACE, PilotFunction.JUMP);
        putFunction(GLFW.GLFW_KEY_LEFT_CONTROL, PilotFunction.GALLOP);
        putFunction(GLFW.GLFW_KEY_X, PilotFunction.SUSPENSION_UP);
        putFunction(GLFW.GLFW_KEY_Z, PilotFunction.SUSPENSION_DOWN);
        putFunction(GLFW.GLFW_KEY_G, PilotFunction.FLIGHT);
        putFunction(GLFW.GLFW_KEY_F, PilotFunction.DASH);
        putFunction(GLFW.GLFW_KEY_R, PilotFunction.GRAB);
        putFunction(GLFW.GLFW_KEY_V, PilotFunction.CRAB);
        putFunction(GLFW.GLFW_KEY_LEFT_ALT, PilotFunction.LEAN);
        putFunction(GLFW.GLFW_KEY_TAB, PilotFunction.LEAN_MODE);
        putFunction(GLFW.GLFW_KEY_1, PilotFunction.LIMB_1);
        putFunction(GLFW.GLFW_KEY_2, PilotFunction.LIMB_2);
        putFunction(GLFW.GLFW_KEY_3, PilotFunction.LIMB_3);
        putFunction(GLFW.GLFW_KEY_4, PilotFunction.LIMB_4);
    }

    private static void putFunction(int glfwKey, PilotFunction function) {
        KeyBinding binding = bindingForWrite(glfwKey);
        binding.function = function;
    }

    private static void rebuildIndex() {
        BY_FUNCTION.clear();
        Map<PilotFunction, List<Integer>> temp = new EnumMap<>(PilotFunction.class);
        for (Map.Entry<Integer, KeyBinding> entry : BINDINGS.entrySet()) {
            PilotFunction function = entry.getValue().function;
            if (function != null) {
                temp.computeIfAbsent(function, ignored -> new ArrayList<>()).add(entry.getKey());
            }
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

    public static Map<Integer, KeyBinding> bindings() {
        ensureLoaded();
        return Collections.unmodifiableMap(BINDINGS);
    }

    @Nullable
    public static KeyBinding getBinding(int glfwKey) {
        ensureLoaded();
        return BINDINGS.get(glfwKey);
    }

    @Nullable
    public static PilotFunction getFunction(int glfwKey) {
        ensureLoaded();
        KeyBinding binding = BINDINGS.get(glfwKey);
        return binding == null ? null : binding.function;
    }

    public static void setFunction(int glfwKey, @Nullable PilotFunction function) {
        ensureLoaded();
        KeyBinding binding = bindingForWrite(glfwKey);
        binding.function = function;
        cleanup(glfwKey);
        rebuildIndex();
        save();
    }

    public static int getChannel(int glfwKey) {
        ensureLoaded();
        KeyBinding binding = BINDINGS.get(glfwKey);
        return binding == null ? 0 : binding.channel;
    }

    public static void setChannel(int glfwKey, int channel) {
        ensureLoaded();
        KeyBinding binding = bindingForWrite(glfwKey);
        binding.channel = Math.max(0, Math.min(MAX_CHANNEL, channel));
        cleanup(glfwKey);
        save();
    }

    public static List<FaceRef> getFaces(int glfwKey) {
        ensureLoaded();
        KeyBinding binding = BINDINGS.get(glfwKey);
        return binding == null ? List.of() : binding.faces();
    }

    /**
     * @return true when the face was added, false when duplicate or at the per-key limit.
     */
    public static boolean addFace(int glfwKey, FaceRef face) {
        ensureLoaded();
        KeyBinding binding = bindingForWrite(glfwKey);
        if (binding.faces.contains(face) || binding.faces.size() >= MAX_FACES_PER_KEY) {
            return false;
        }
        binding.faces.add(face);
        save();
        return true;
    }

    public static void clearFaces(int glfwKey) {
        ensureLoaded();
        KeyBinding binding = BINDINGS.get(glfwKey);
        if (binding == null || binding.faces.isEmpty()) {
            return;
        }
        binding.faces.clear();
        cleanup(glfwKey);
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
            JsonObject root = new JsonObject();
            root.addProperty("version", 2);
            JsonObject keys = new JsonObject();
            for (Map.Entry<Integer, KeyBinding> entry : BINDINGS.entrySet()) {
                KeyBinding binding = entry.getValue();
                if (binding.isEmpty()) {
                    continue;
                }
                JsonObject object = new JsonObject();
                if (binding.function != null) {
                    object.addProperty("function", binding.function.name());
                }
                if (binding.channel > 0) {
                    object.addProperty("channel", binding.channel);
                }
                if (!binding.faces.isEmpty()) {
                    JsonArray faces = new JsonArray();
                    for (FaceRef face : binding.faces) {
                        JsonObject faceObject = new JsonObject();
                        JsonArray pos = new JsonArray();
                        pos.add(face.pos().getX());
                        pos.add(face.pos().getY());
                        pos.add(face.pos().getZ());
                        faceObject.add("pos", pos);
                        faceObject.addProperty("face", face.face().getName());
                        faces.add(faceObject);
                    }
                    object.add("faces", faces);
                }
                keys.add(Integer.toString(entry.getKey()), object);
            }
            root.add("keys", keys);
            Files.writeString(path, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("[letitwalk_combat_walkers] Failed to save keymap", e);
        }
    }
}
