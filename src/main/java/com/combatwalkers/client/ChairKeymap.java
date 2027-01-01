package com.combatwalkers.client;

import com.combatwalkers.content.FaceRef;
import com.combatwalkers.content.RedstoneChannelPair;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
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
 * Client-side 104-key binding table. Each key has one assignable pilot function.
 * REDSTONE_CHANNEL keys additionally store a pair of frequency items (Create Redstone Link);
 * FACE_ACTIVATION keys additionally store one or more marked walker block faces.
 * Stored in config/letitwalk_combat_walkers_keymap.json.
 */
public final class ChairKeymap {
    public static final int MAX_FACES_PER_KEY = 64;
    public static final int MAX_REDSTONE_CHANNELS = 64;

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
        private ItemStack frequencyA = ItemStack.EMPTY;
        private ItemStack frequencyB = ItemStack.EMPTY;
        private final List<FaceRef> faces = new ArrayList<>();

        @Nullable
        public PilotFunction function() {
            return function;
        }

        public ItemStack frequency(int slot) {
            return slot == 0 ? frequencyA : slot == 1 ? frequencyB : ItemStack.EMPTY;
        }

        public RedstoneChannelPair channelPair() {
            return new RedstoneChannelPair(frequencyA, frequencyB);
        }

        public List<FaceRef> faces() {
            return Collections.unmodifiableList(faces);
        }

        public boolean isEmpty() {
            return function == null && frequencyA.isEmpty() && frequencyB.isEmpty() && faces.isEmpty();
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
        int fileVersion = 0;
        try {
            if (Files.exists(path)) {
                JsonElement root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8));
                if (root.isJsonObject()) {
                    readFile = true;
                    JsonObject object = root.getAsJsonObject();
                    if (object.has("version")) {
                        try {
                            fileVersion = object.get("version").getAsInt();
                        } catch (RuntimeException ignored) {
                            fileVersion = 0;
                        }
                    }
                    readMappings(object);
                }
            }
        } catch (Exception e) {
            LOGGER.warn("[letitwalk_combat_walkers] Failed to read keymap {}", path, e);
        }
        if (!readFile) {
            applyDefaults();
            save();
        } else {
            boolean migrated = false;
            if (!hasFunction(PilotFunction.JET_ASSIST_BOOST) && !BINDINGS.containsKey(GLFW.GLFW_KEY_H)) {
                KeyBinding boost = new KeyBinding();
                boost.function = PilotFunction.JET_ASSIST_BOOST;
                BINDINGS.put(GLFW.GLFW_KEY_H, boost);
                migrated = true;
            }
            if (!hasFunction(PilotFunction.JET_ASSIST_STEER) && !BINDINGS.containsKey(GLFW.GLFW_KEY_J)) {
                KeyBinding steer = new KeyBinding();
                steer.function = PilotFunction.JET_ASSIST_STEER;
                BINDINGS.put(GLFW.GLFW_KEY_J, steer);
                migrated = true;
            }
            if (!hasFunction(PilotFunction.FIRE_CONTROL_TOGGLE)
                    && !BINDINGS.containsKey(GLFW.GLFW_KEY_C)) {
                KeyBinding fire = new KeyBinding();
                fire.function = PilotFunction.FIRE_CONTROL_TOGGLE;
                BINDINGS.put(GLFW.GLFW_KEY_C, fire);
                migrated = true;
            }
            if (!hasFunction(PilotFunction.AIM_ASSIST_TOGGLE)
                    && !BINDINGS.containsKey(GLFW.GLFW_KEY_B)) {
                KeyBinding assist = new KeyBinding();
                assist.function = PilotFunction.AIM_ASSIST_TOGGLE;
                BINDINGS.put(GLFW.GLFW_KEY_B, assist);
                migrated = true;
            }
            if (!hasFunction(PilotFunction.RADAR_RANGE)
                    && !BINDINGS.containsKey(GLFW.GLFW_KEY_N)) {
                KeyBinding radar = new KeyBinding();
                radar.function = PilotFunction.RADAR_RANGE;
                BINDINGS.put(GLFW.GLFW_KEY_N, radar);
                migrated = true;
            }
            if (fileVersion < 4) {
                migrateFlightControls(fileVersion);
                migrated = true;
            }
            if (fileVersion < 5) {
                migrated = true;
            }
            if (fileVersion < 6) {
                migrated = true;
            }
            if (fileVersion < 7) {
                // Version 7 only records the armament trigger-group functions.
                // They have no default keys and migration never binds a
                // physical key that was not already assigned.
                migrated = true;
            }
            if (fileVersion < 8) {
                // Version 8 adds the radar scan-range cycle function. The N
                // default is only assigned above when that physical key is free.
                migrated = true;
            }
            if (fileVersion < 9) {
                // One-time default. Preserve custom Y bindings and subsequent explicit unbindings.
                if (!hasFunction(PilotFunction.SWITCH_MISSILE_TARGET) && !BINDINGS.containsKey(GLFW.GLFW_KEY_Y)) {
                    putFunction(GLFW.GLFW_KEY_Y, PilotFunction.SWITCH_MISSILE_TARGET);
                }
                migrated = true;
            }
            if (fileVersion < 10) {
                // Only offer the new default once, without replacing an existing U binding.
                if (!hasFunction(PilotFunction.ACTIVE_COOLING) && !BINDINGS.containsKey(GLFW.GLFW_KEY_U)) {
                    putFunction(GLFW.GLFW_KEY_U, PilotFunction.ACTIVE_COOLING);
                }
                migrated = true;
            }
            if (migrated) {
                save();
            }
        }
        rebuildIndex();
    }

    /**
     * Version 4 moves the default hold-to-lean key from Left Alt to Caps Lock and
     * assigns Left Alt to flight descent. Only performed once per saved config so
     * a later manual rebind back to Alt is preserved.
     */
    private static void migrateFlightControls(int fileVersion) {
        if (fileVersion >= 4) {
            return;
        }
        KeyBinding alt = BINDINGS.get(GLFW.GLFW_KEY_LEFT_ALT);
        if (alt != null && alt.function == PilotFunction.LEAN) {
            KeyBinding caps = BINDINGS.get(GLFW.GLFW_KEY_CAPS_LOCK);
            if (caps == null || caps.isEmpty()) {
                if (caps == null) {
                    caps = new KeyBinding();
                    BINDINGS.put(GLFW.GLFW_KEY_CAPS_LOCK, caps);
                }
                caps.function = PilotFunction.LEAN;
                alt.function = null;
                cleanup(GLFW.GLFW_KEY_LEFT_ALT);
            }
        }
        if (!hasFunction(PilotFunction.FLIGHT_DESCEND)) {
            KeyBinding descend = BINDINGS.get(GLFW.GLFW_KEY_LEFT_ALT);
            if (descend == null || descend.function == null) {
                if (descend == null) {
                    descend = new KeyBinding();
                    BINDINGS.put(GLFW.GLFW_KEY_LEFT_ALT, descend);
                }
                descend.function = PilotFunction.FLIGHT_DESCEND;
            }
        }
    }

    private static boolean hasFunction(PilotFunction function) {
        for (KeyBinding binding : BINDINGS.values()) {
            if (binding.function == function) {
                return true;
            }
        }
        return false;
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
                if (object.has("frequencyA")) {
                    binding.frequencyA = readStack(object.get("frequencyA"));
                }
                if (object.has("frequencyB")) {
                    binding.frequencyB = readStack(object.get("frequencyB"));
                }
                if (object.has("faces") && object.get("faces").isJsonArray()) {
                    for (JsonElement faceElement : object.getAsJsonArray("faces")) {
                        FaceRef face = readFace(faceElement);
                        if (face != null && !binding.faces.contains(face) && binding.faces.size() < MAX_FACES_PER_KEY) {
                            binding.faces.add(face);
                        }
                    }
                }
                // Migrate old v2 configs where faces were a property independent of function.
                if (binding.function == null && !binding.faces.isEmpty()) {
                    binding.function = PilotFunction.FACE_ACTIVATION;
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

    private static RegistryAccess registryAccess() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null ? mc.level.registryAccess() : RegistryAccess.EMPTY;
    }

    @Nullable
    private static JsonElement stackToJson(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        try {
            Tag tag = stack.saveOptional(registryAccess());
            return NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, tag);
        } catch (Exception e) {
            LOGGER.warn("[letitwalk_combat_walkers] Failed to encode frequency item {}", stack.getItem(), e);
            return null;
        }
    }

    private static ItemStack readStack(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return ItemStack.EMPTY;
        }
        try {
            Tag tag = JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE, element);
            if (tag instanceof CompoundTag compound) {
                return RedstoneChannelPair.normalize(ItemStack.parseOptional(registryAccess(), compound));
            }
        } catch (Exception e) {
            LOGGER.warn("[letitwalk_combat_walkers] Failed to decode frequency item", e);
        }
        return ItemStack.EMPTY;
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
        putFunction(GLFW.GLFW_KEY_LEFT_ALT, PilotFunction.FLIGHT_DESCEND);
        putFunction(GLFW.GLFW_KEY_LEFT_CONTROL, PilotFunction.GALLOP);
        putFunction(GLFW.GLFW_KEY_X, PilotFunction.SUSPENSION_UP);
        putFunction(GLFW.GLFW_KEY_Z, PilotFunction.SUSPENSION_DOWN);
        putFunction(GLFW.GLFW_KEY_G, PilotFunction.FLIGHT);
        putFunction(GLFW.GLFW_KEY_F, PilotFunction.DASH);
        putFunction(GLFW.GLFW_KEY_R, PilotFunction.GRAB);
        putFunction(GLFW.GLFW_KEY_V, PilotFunction.CRAB);
        putFunction(GLFW.GLFW_KEY_H, PilotFunction.JET_ASSIST_BOOST);
        putFunction(GLFW.GLFW_KEY_J, PilotFunction.JET_ASSIST_STEER);
        putFunction(GLFW.GLFW_KEY_C, PilotFunction.FIRE_CONTROL_TOGGLE);
        putFunction(GLFW.GLFW_KEY_B, PilotFunction.AIM_ASSIST_TOGGLE);
        putFunction(GLFW.GLFW_KEY_N, PilotFunction.RADAR_RANGE);
        putFunction(GLFW.GLFW_KEY_Y, PilotFunction.SWITCH_MISSILE_TARGET);
        putFunction(GLFW.GLFW_KEY_U, PilotFunction.ACTIVE_COOLING);
        putFunction(GLFW.GLFW_KEY_CAPS_LOCK, PilotFunction.LEAN);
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

    public static ItemStack getFrequency(int glfwKey, int slot) {
        ensureLoaded();
        KeyBinding binding = BINDINGS.get(glfwKey);
        return binding == null ? ItemStack.EMPTY : binding.frequency(slot);
    }

    public static void setFrequency(int glfwKey, int slot, ItemStack stack) {
        ensureLoaded();
        KeyBinding binding = bindingForWrite(glfwKey);
        ItemStack normalized = RedstoneChannelPair.normalize(stack);
        if (slot == 0) {
            binding.frequencyA = normalized;
        } else if (slot == 1) {
            binding.frequencyB = normalized;
        }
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

    /**
     * @return true when the face was present and removed.
     */
    public static boolean removeFace(int glfwKey, FaceRef face) {
        ensureLoaded();
        KeyBinding binding = BINDINGS.get(glfwKey);
        if (binding == null || !binding.faces.remove(face)) {
            return false;
        }
        cleanup(glfwKey);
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
            root.addProperty("version", 10);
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
                JsonElement frequencyA = stackToJson(binding.frequencyA);
                if (frequencyA != null) {
                    object.add("frequencyA", frequencyA);
                }
                JsonElement frequencyB = stackToJson(binding.frequencyB);
                if (frequencyB != null) {
                    object.add("frequencyB", frequencyB);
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
