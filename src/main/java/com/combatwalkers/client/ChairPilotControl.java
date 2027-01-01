package com.combatwalkers.client;

import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.CoolingControlFlags;
import com.combatwalkers.content.FaceRef;
import com.combatwalkers.content.FlightControlFlags;
import com.combatwalkers.content.JetAssistFlags;
import com.combatwalkers.content.RedstoneChannelPair;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.content.WalkerPoseAccess;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.network.CombatWalkerAimPayload;
import com.combatwalkers.network.CombatWalkerTriggerPayload;
import com.combatwalkers.network.ControlChairConfigPayload;
import com.combatwalkers.network.ControlChairAimModePayload;
import com.combatwalkers.network.ControlChairRadarModePayload;
import com.combatwalkers.network.FaceActivationPayload;
import com.combatwalkers.network.PilotSessionPayload;
import com.combatwalkers.network.RedstoneChannelPayload;
import com.mojang.blaze3d.platform.InputConstants;
import dev.letitwalk.WalkersClientConfig;
import dev.letitwalk.content.PilotControlsBlockEntity;
import dev.letitwalk.network.PilotStatusPayload;
import dev.letitwalk.network.WalkerControlPayload;
import dev.letitwalk.walker.WalkerBrain;
import dev.ryanhcode.sable.Sable;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.Input;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Custom pilot input controller for the Control Chair. Mirrors let_it_walk's PilotInput,
 * but reads the chair's customizable 104-key keymap (see ChairKeymap) instead of fixed keys.
 * Sends the same WalkerControlPayload that let_it_walk's stock pilot controls use.
 */
public final class ChairPilotControl {
    private static final int HINT_TICKS = 100;
    private static final double LEAN_PER_PIXEL = 0.09;
    private static final double TURN_PER_PIXEL = 0.1;
    private static final PilotFunction[] FUNCTIONS = PilotFunction.values();
    private static final Map<PilotFunction, Integer> FUNCTION_ORDINALS = new EnumMap<>(PilotFunction.class);

    static {
        for (int i = 0; i < FUNCTIONS.length; i++) {
            FUNCTION_ORDINALS.put(FUNCTIONS[i], i);
        }
    }

    private static final PilotFunction[] HOLD_BIT_FUNCTIONS = {
            PilotFunction.FORWARD, PilotFunction.BACK, PilotFunction.LEFT, PilotFunction.RIGHT,
            PilotFunction.SUSPENSION_UP, PilotFunction.SUSPENSION_DOWN, PilotFunction.JUMP, PilotFunction.FLIGHT_DESCEND,
            PilotFunction.GALLOP, PilotFunction.FLIGHT, PilotFunction.DASH, PilotFunction.GRAB,
            PilotFunction.ACTIVE_COOLING
    };

    @Nullable
    private static BlockPos active;
    /** Client generation of the current explicit pilot/HUD session; zero when stopped. */
    private static int sessionGeneration;
    private static int nextSessionGeneration = 1;
    private static int lastSent = -1;
    private static int lastRoll;
    private static int lastPitch;
    private static int sinceSend;
    private static int messageTimer;
    private static int pilotTicks;
    private static int jumpTicks;
    private static int dashTicks;
    private static int gear = 1;
    private static int heldKeys;
    private static int limb;
    private static double limbUp;
    private static double limbFwd;
    private static int lastLimbSent;
    private static double leanRoll;
    private static double leanPitch;
    private static double lastMouseX = Double.NaN;
    private static double lastMouseY = Double.NaN;
    private static boolean turnMode;
    private static double turnPending;
    private static boolean crab;
    private static boolean jetAssistBoost;
    private static boolean jetAssistSteer;
    private static boolean firstTick;
    private static boolean[] prevDown = new boolean[0];
    private static boolean[] downNow = new boolean[0];
    private static final Set<FaceRef> activeFaces = new LinkedHashSet<>();
    private static final Set<FaceRef> lastSentFaces = new LinkedHashSet<>();
    private static int faceRefreshTicks;
    private static int suppressedOnPromotion;
    private static final Set<RedstoneChannelPair> activeRedstoneChannels = new LinkedHashSet<>();
    private static final Set<RedstoneChannelPair> lastSentRedstoneChannels = new LinkedHashSet<>();
    private static int redstoneRefreshTicks;
    // Unified 10-bit trigger mask (PLAN 5.2 / 7.1): mouse left/right plus the
    // eight armament group functions. Sent on change and refreshed every 5 ticks
    // even when all zero, so the server can tell a live idle pilot from a dead
    // input stream (which expires after 10 ticks).
    private static int lastTriggerMask = -1;
    private static int sinceTriggerSend;
    // Suppresses mouse buttons that were already held when boarding (e.g. the
    // right-click used to sit on the chair) until they are released once.
    private static boolean fireInit;
    private static boolean suppressLeftFire;
    private static boolean suppressRightFire;
    // Hold bits that expire in let_it_walk unless WalkerControlPayload is refreshed within 10 ticks.
    // Gear bits (keys >> 8) are not included: neutral gear-only payloads must not overwrite
    // another input source (e.g. a redstone proxy) while no pilot key is held.
    private static final int PILOT_HOLD_MASK = 1 | 2 | 4 | 8 | 16 | 32 | 64 | 128
            | 32768 | 65536 | 131072 | 262144 | JetAssistFlags.BOOST | JetAssistFlags.STEER
            | FlightControlFlags.DESCEND | CoolingControlFlags.ACTIVE_COOLING;

    private ChairPilotControl() {
    }

    public static void start(BlockPos chair) {
        start(chair, false);
    }

    static void start(BlockPos chair, boolean promoted) {
        ensureBuffers();
        active = chair.immutable();
        int generation = nextSessionGeneration++;
        if (generation == 0) {
            generation = nextSessionGeneration++;
        }
        sessionGeneration = generation;
        // Explicitly opens the server-side HUD/input session. The first tick
        // after acceptance sends a full snapshot even if every value is idle.
        PacketDistributor.sendToServer(new PilotSessionPayload(active, sessionGeneration, true));
        lastSent = -1;
        messageTimer = promoted ? 40 : 0;
        suppressedOnPromotion = promoted ? TriggerGroup.ALL_MASK : 0;
        pilotTicks = 0;
        jumpTicks = 0;
        dashTicks = 0;
        leanPitch = 0.0;
        leanRoll = 0.0;
        lastMouseY = Double.NaN;
        lastMouseX = Double.NaN;
        activeFaces.clear();
        lastSentFaces.clear();
        faceRefreshTicks = 0;
        activeRedstoneChannels.clear();
        lastSentRedstoneChannels.clear();
        redstoneRefreshTicks = 0;
        lastTriggerMask = -1;
        sinceTriggerSend = 0;
        fireInit = true;
        suppressLeftFire = false;
        suppressRightFire = false;
        limb = 0;
        limbUp = 0.0;
        limbFwd = 0.0;
        lastLimbSent = 0;
        turnPending = 0.0;
        firstTick = true;
        heldKeys = 0;
        sinceSend = 0;
        lastRoll = 0;
        lastPitch = 0;
        for (int i = 0; i < prevDown.length; i++) {
            prevDown[i] = false;
            downNow[i] = false;
        }
        ChairKeymap.ensureLoaded();
    }

    public static void stop() {
        stop(false);
    }

    static void stop(boolean leavingChair) {
        CombatWalkerPilotHud.clear();
        WalkerPilotHeading.clear();
        if (active != null) {
            int walk = heldKeys & 15;
            int keys = 0;
            if (walk != 0) {
                var core = WalkerBodyFilter.findPilotedWalker(Minecraft.getInstance().level, activeControlChair());
                boolean remember = core instanceof CombatWalkerAccess access && access.isCombatWalker()
                        ? leavingChair && WalkerPoseAccess.rememberWalkKeys(core)
                        : WalkersClientConfig.rememberWalkKeys();
                if (remember) {
                    keys = (heldKeys & 263951) | 524288;
                }
            }
            PacketDistributor.sendToServer(new WalkerControlPayload(active, keys, (byte) 0, (byte) 0, 0, (byte) 0,
                    WalkerControlPayload.BLOCK, ""));
            PacketDistributor.sendToServer(new CombatWalkerAimPayload(active, false, Vec3.ZERO));
            // Unified trigger release: zero mask + explicit releaseAll so the
            // server disarms and drops every held key / toggle latch at once.
            PacketDistributor.sendToServer(new CombatWalkerTriggerPayload(active, 0, true));
            if (!lastSentFaces.isEmpty()) {
                PacketDistributor.sendToServer(new FaceActivationPayload(active, List.of()));
            }
            if (!lastSentRedstoneChannels.isEmpty()) {
                PacketDistributor.sendToServer(new RedstoneChannelPayload(active, List.of()));
            }
            // Close the explicit session after releasing its inputs. The server
            // clears every HUD snapshot cache; a later start uses a new
            // generation and is therefore always answered by a full resync.
            PacketDistributor.sendToServer(new PilotSessionPayload(active, sessionGeneration, false));
        }
        active = null;
        sessionGeneration = 0;
        heldKeys = 0;
        firstTick = false;
        fireInit = false;
        suppressLeftFire = false;
        suppressRightFire = false;
        lastTriggerMask = -1;
        sinceTriggerSend = 0;
        for (int i = 0; i < prevDown.length; i++) {
            prevDown[i] = false;
            downNow[i] = false;
        }
        activeFaces.clear();
        lastSentFaces.clear();
        faceRefreshTicks = 0;
        activeRedstoneChannels.clear();
        lastSentRedstoneChannels.clear();
        redstoneRefreshTicks = 0;
    }

    public static boolean isActive() {
        return active != null;
    }

    public static boolean isJetAssistBoostEnabled() {
        return jetAssistBoost;
    }

    public static boolean isJetAssistSteerEnabled() {
        return jetAssistSteer;
    }

    static void disableJetAssists() {
        jetAssistBoost = false;
        jetAssistSteer = false;
    }

    /**
     * Shift leaves the seat when the pressed Shift key itself has no pilot function assigned.
     * If the player assigns a function to Shift in the keymap GUI, that Shift key pilots that
     * function instead (and vanilla's shift-dismount is suppressed in onMovementInput).
     */
    public static boolean isShiftExitDown(Minecraft mc) {
        ChairKeymap.ensureLoaded();
        long window = mc.getWindow().getWindow();
        boolean left = InputConstants.isKeyDown(window, GLFW.GLFW_KEY_LEFT_SHIFT);
        if (left && ChairKeymap.getFunction(GLFW.GLFW_KEY_LEFT_SHIFT) == null) {
            return true;
        }
        boolean right = InputConstants.isKeyDown(window, GLFW.GLFW_KEY_RIGHT_SHIFT);
        return right && ChairKeymap.getFunction(GLFW.GLFW_KEY_RIGHT_SHIFT) == null;
    }

    public static int sessionGeneration() {
        return sessionGeneration;
    }

    @Nullable
    public static BlockPos activeChair() {
        return active;
    }

    private static void ensureBuffers() {
        if (prevDown.length != FUNCTIONS.length) {
            prevDown = new boolean[FUNCTIONS.length];
            downNow = new boolean[FUNCTIONS.length];
        }
    }

    @Nullable
    private static PilotControlsBlockEntity activeChairEntity() {
        Minecraft mc = Minecraft.getInstance();
        return active != null && mc.level != null
                && mc.level.getBlockEntity(active) instanceof PilotControlsBlockEntity controls
                ? controls : null;
    }

    @Nullable
    private static ControlChairBlockEntity activeControlChair() {
        Minecraft mc = Minecraft.getInstance();
        return active != null && mc.level != null
                && mc.level.getBlockEntity(active) instanceof ControlChairBlockEntity chair
                ? chair : null;
    }

    private static PilotStatusPayload status() {
        PilotControlsBlockEntity chair = activeChairEntity();
        return chair != null
                ? new PilotStatusPayload(chair.walkerFound, chair.walkerPowered, chair.walkerRpm, chair.walkerJetJump)
                : PilotStatusPayload.NONE;
    }

    public static float jumpCharge(float partialTick) {
        if (active != null && jumpTicks != 0) {
            PilotStatusPayload status = status();
            return status.found() && status.powered()
                    ? Math.min(1.0F, ((float) (jumpTicks - 1) + partialTick) / 30.0F) : -1.0F;
        }
        return -1.0F;
    }

    public static boolean jetJump() {
        return active != null && status().jetJump();
    }

    public static float dashCharge(float partialTick) {
        return active != null && dashTicks != 0
                ? Math.min(1.0F, ((float) (dashTicks - 1) + partialTick) / 20.0F) : -1.0F;
    }

    public static int gear() {
        return gear;
    }

    public static int topGear() {
        PilotStatusPayload status = status();
        int top = active != null && status.found()
                ? WalkerBrain.maxGear((float) status.rpm()) : WalkerBrain.GEAR_SPEED.length - 1;
        if (CombatWalkerPilotHud.isActive()) {
            top = Math.min(top, Math.max(0, CombatWalkerPilotHud.maxSpeedGear() - 1));
        }
        return top;
    }

    private static void shiftGear(int delta) {
        Minecraft mc = Minecraft.getInstance();
        int wanted = Math.max(0, Math.min(WalkerBrain.GEAR_SPEED.length - 1, gear + delta));
        int coreCap = CombatWalkerPilotHud.isActive()
                ? Math.max(0, CombatWalkerPilotHud.maxSpeedGear() - 1)
                : WalkerBrain.GEAR_SPEED.length - 1;
        if (wanted > coreCap) {
            if (mc.player != null) {
                mc.player.displayClientMessage(
                        Component.translatable("message.letitwalk_combat_walkers.gear_limit", coreCap + 1), true);
                messageTimer = 60;
            }
            return;
        }
        int top = topGear();
        if (wanted > top) {
            if (mc.player != null) {
                mc.player.displayClientMessage(
                        Component.translatable("let_it_walk.gear.needs_rpm", wanted + 1, WalkerBrain.GEAR_RPM[wanted]), true);
                messageTimer = 60;
            }
        } else {
            gear = wanted;
        }
    }

    public static void onClientTickPre(ClientTickEvent.Pre event) {
        if (active == null) {
            return;
        }
        // Keyboard keys bound in the chair keymap are captured centrally (ChairKeyCapture +
        // KeyboardHandlerMixin/KeyMappingMixin), so Q, E, hotbar keys and modded binds only
        // lose their normal meaning when that physical key has a chair function. The left and
        // right mouse buttons are the chair's fixed fire triggers instead of keymap entries;
        // keep suppressing their vanilla attack/use mappings while piloting.
        Options o = Minecraft.getInstance().options;
        KeyMapping[] suppressed = {o.keyUse, o.keyAttack};
        for (KeyMapping key : suppressed) {
            if (key.getKey().getType() != InputConstants.Type.MOUSE) {
                continue;
            }
            while (key.consumeClick()) {
            }
            key.setDown(false);
        }
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        if (active == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            active = null;
            heldKeys = 0;
            return;
        }

        boolean gone = Sable.HELPER.distanceSquaredWithSubLevels(mc.level, mc.player.position(), Vec3.atCenterOf(active)) > 100.0;
        boolean leavingChair = mc.screen == null && isShiftExitDown(mc);
        if (mc.screen != null || leavingChair || gone) {
            stop(leavingChair);
            return;
        }

        ensureBuffers();
        long window = mc.getWindow().getWindow();
        updateFaceActivation(window);
        updateRedstoneChannels(window);
        for (int i = 0; i < FUNCTIONS.length; i++) {
            downNow[i] = ChairKeymap.isDown(FUNCTIONS[i], window);
        }

        boolean suppressEdges = firstTick;
        firstTick = false;
        if (!suppressEdges) {
            if (isEdge(PilotFunction.CRAB)) {
                crab = !crab;
                mc.player.displayClientMessage(
                        Component.translatable(crab ? "let_it_walk.controls.crab_on" : "let_it_walk.controls.crab_off"), true);
                messageTimer = 60;
            }
            if (isEdge(PilotFunction.JET_ASSIST_BOOST) && !CombatWalkerPilotHud.isOverheated()) {
                jetAssistBoost = !jetAssistBoost;
                mc.player.displayClientMessage(
                        Component.translatable(jetAssistBoost
                                ? "message.letitwalk_combat_walkers.jet_assist_boost.on"
                                : "message.letitwalk_combat_walkers.jet_assist_boost.off"), true);
                messageTimer = 60;
            }
            if (isEdge(PilotFunction.JET_ASSIST_STEER) && !CombatWalkerPilotHud.isOverheated()) {
                jetAssistSteer = !jetAssistSteer;
                mc.player.displayClientMessage(
                        Component.translatable(jetAssistSteer
                                ? "message.letitwalk_combat_walkers.jet_assist_steer.on"
                                : "message.letitwalk_combat_walkers.jet_assist_steer.off"), true);
                messageTimer = 60;
            }
            if (isEdge(PilotFunction.FIRE_CONTROL_TOGGLE)) {
                ControlChairBlockEntity chair = activeControlChair();
                if (chair != null) {
                    boolean unlocked = !chair.isFireControlUnlocked();
                    chair.setFireControlUnlocked(unlocked);
                    CombatWalkerPilotHud.applyFireControlUnlocked(unlocked);
                    PacketDistributor.sendToServer(new ControlChairConfigPayload(active, unlocked));
                    mc.player.displayClientMessage(Component.translatable(unlocked
                            ? "message.letitwalk_combat_walkers.fire_control.unlocked"
                            : "message.letitwalk_combat_walkers.fire_control.locked"), true);
                    messageTimer = 60;
                }
            }
            if (isEdge(PilotFunction.AIM_ASSIST_TOGGLE)) {
                ControlChairBlockEntity chair = activeControlChair();
                if (chair != null) {
                    boolean assist = !chair.isAimAssistEnabled();
                    PacketDistributor.sendToServer(new ControlChairAimModePayload(active, assist));
                    messageTimer = 60;
                }
            }
            if (isEdge(PilotFunction.RADAR_RANGE)) {
                ControlChairBlockEntity chair = activeControlChair();
                if (chair != null) {
                    PacketDistributor.sendToServer(new ControlChairRadarModePayload(active));
                    messageTimer = 60;
                }
            }
            if (isEdge(PilotFunction.LEAN_MODE)) {
                turnMode = !turnMode;
                turnPending = 0.0;
                mc.player.displayClientMessage(
                        Component.translatable(turnMode ? "let_it_walk.controls.mouse_turns" : "let_it_walk.controls.mouse_leans"), true);
                messageTimer = 60;
            }
            if (isEdge(PilotFunction.GEAR_UP)) {
                shiftGear(1);
            }
            if (isEdge(PilotFunction.GEAR_DOWN)) {
                shiftGear(-1);
            }
        }

        int keys = 0;
        for (PilotFunction function : HOLD_BIT_FUNCTIONS) {
            if (downNow[function.ordinal()]) {
                keys |= function.keyBit();
            }
        }

        jumpTicks = downNow[PilotFunction.JUMP.ordinal()] ? jumpTicks + 1 : 0;
        dashTicks = downNow[PilotFunction.DASH.ordinal()] ? dashTicks + 1 : 0;

        if (crab) {
            keys |= 262144;
        }
        if (jetAssistBoost) {
            keys |= JetAssistFlags.BOOST;
        }
        if (jetAssistSteer) {
            keys |= JetAssistFlags.STEER;
        }

        boolean leanDown = downNow[PilotFunction.LEAN.ordinal()];
        if (!leanDown || turnMode) {
            leanRoll *= 0.8;
            if (Math.abs(leanRoll) < 0.5) {
                leanRoll = 0.0;
            }
        }
        if (!leanDown) {
            leanPitch *= 0.8;
            if (Math.abs(leanPitch) < 0.5) {
                leanPitch = 0.0;
            }
        }

        int heldLimb = 0;
        for (int i = 0; i < 4; i++) {
            if (downNow[PilotFunction.LIMB_1.ordinal() + i]) {
                heldLimb = i + 1;
            }
        }
        if (heldLimb != limb) {
            limb = heldLimb;
            limbFwd = 0.0;
            limbUp = 0.0;
            if (heldLimb > 0) {
                mc.player.displayClientMessage(Component.translatable("let_it_walk.controls.limb", heldLimb), true);
                messageTimer = 60;
            }
        }

        gear = Math.min(gear, topGear());
        keys |= gear << 8;
        heldKeys = keys;

        int roll = (int) Math.round(leanRoll);
        int pitch = (int) Math.round(leanPitch);
        int limbState = WalkerControlPayload.limbs(limb, (int) Math.round(limbUp), (int) Math.round(limbFwd));
        int turn = (int) Math.max(-127.0, Math.min(127.0, turnPending * 10.0));
        sinceSend++;
        boolean changed = keys != lastSent || roll != lastRoll || pitch != lastPitch
                || limbState != lastLimbSent || turn != 0;
        boolean holding = (keys & PILOT_HOLD_MASK) != 0;
        if (changed || (holding && sinceSend >= 5)) {
            PacketDistributor.sendToServer(new WalkerControlPayload(active, keys, (byte) roll, (byte) pitch,
                    limbState, (byte) turn, WalkerControlPayload.BLOCK, ""));
            if (turn != 0) {
                turnPending = 0.0;
            }
            lastLimbSent = limbState;
            lastSent = keys;
            lastRoll = roll;
            lastPitch = pitch;
            sinceSend = 0;
        }

        Vec3 aimTarget = CrosshairTarget.pick(mc, active);
        if (aimTarget != null) {
            PacketDistributor.sendToServer(new CombatWalkerAimPayload(active, true, aimTarget));
        } else {
            PacketDistributor.sendToServer(new CombatWalkerAimPayload(active, false, Vec3.ZERO));
        }

        boolean fireLeft = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        boolean fireRight = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        if (fireInit) {
            fireInit = false;
            suppressLeftFire = fireLeft;
            suppressRightFire = fireRight;
        }
        if (suppressLeftFire) {
            if (!fireLeft) {
                suppressLeftFire = false;
            }
            fireLeft = false;
        }
        if (suppressRightFire) {
            if (!fireRight) {
                suppressRightFire = false;
            }
            fireRight = false;
        }
        int triggerMask = triggerMask(fireLeft, fireRight) & TriggerGroup.ALL_MASK;
        // A group key already down while waiting must not arm a toggle on promotion.
        suppressedOnPromotion &= triggerMask;
        triggerMask &= ~suppressedOnPromotion;
        sinceTriggerSend++;
        if (triggerMask != lastTriggerMask || sinceTriggerSend >= 5) {
            // Change, or the 5-tick heartbeat (sent even when all zero so the
            // server knows this pilot is still seated and its auto latches stay).
            PacketDistributor.sendToServer(new CombatWalkerTriggerPayload(active, triggerMask, false));
            lastTriggerMask = triggerMask;
            sinceTriggerSend = 0;
        }

        pilotTicks++;
        if (messageTimer-- <= 0) {
            PilotStatusPayload status = status();
            boolean noRotation = status.found() && !status.powered();
            if (noRotation) {
                mc.player.displayClientMessage(Component.translatable("let_it_walk.controls.no_rotation"), true);
            } else if (pilotTicks + 60 <= HINT_TICKS + 1) {
                mc.player.displayClientMessage(Component.translatable("let_it_walk.controls.active"), true);
            }
            messageTimer = 40;
        }

        System.arraycopy(downNow, 0, prevDown, 0, downNow.length);
    }

    private static boolean isEdge(PilotFunction function) {
        int index = function.ordinal();
        return downNow[index] && !prevDown[index];
    }

    /**
     * Unified 10-bit pilot trigger mask: bit 0/1 are mouse left/right
     * (PRIMARY/SECONDARY), bits 2..5 the four autonomous-group functions and
     * bits 6..9 the four fire-group functions.
     */
    private static int triggerMask(boolean leftMouse, boolean rightMouse) {
        int mask = 0;
        if (leftMouse) {
            mask |= TriggerGroup.PRIMARY.bit();
        }
        if (rightMouse) {
            mask |= TriggerGroup.SECONDARY.bit();
        }
        if (downNow[PilotFunction.AUTO_FIRE_1.ordinal()]) {
            mask |= TriggerGroup.AUTONOMOUS_1.bit();
        }
        if (downNow[PilotFunction.AUTO_FIRE_2.ordinal()]) {
            mask |= TriggerGroup.AUTONOMOUS_2.bit();
        }
        if (downNow[PilotFunction.AUTO_FIRE_3.ordinal()]) {
            mask |= TriggerGroup.AUTONOMOUS_3.bit();
        }
        if (downNow[PilotFunction.AUTO_FIRE_4.ordinal()]) {
            mask |= TriggerGroup.AUTONOMOUS_4.bit();
        }
        if (downNow[PilotFunction.FIRE_GROUP_1.ordinal()]) {
            mask |= TriggerGroup.FIRE_1.bit();
        }
        if (downNow[PilotFunction.FIRE_GROUP_2.ordinal()]) {
            mask |= TriggerGroup.FIRE_2.bit();
        }
        if (downNow[PilotFunction.FIRE_GROUP_3.ordinal()]) {
            mask |= TriggerGroup.FIRE_3.bit();
        }
        if (downNow[PilotFunction.FIRE_GROUP_4.ordinal()]) {
            mask |= TriggerGroup.FIRE_4.bit();
        }
        return mask;
    }

    /**
     * FACE_ACTIVATION keys: while held, activate all walker block faces marked on that key.
     */
    private static void updateFaceActivation(long window) {
        if (active == null) {
            return;
        }
        activeFaces.clear();
        for (Map.Entry<Integer, ChairKeymap.KeyBinding> entry : ChairKeymap.bindings().entrySet()) {
            ChairKeymap.KeyBinding binding = entry.getValue();
            if (binding.function() != PilotFunction.FACE_ACTIVATION
                    || binding.faces().isEmpty()
                    || !InputConstants.isKeyDown(window, entry.getKey())) {
                continue;
            }
            for (FaceRef face : binding.faces()) {
                if (activeFaces.size() >= FaceActivationPayload.MAX_FACES) {
                    break;
                }
                activeFaces.add(face);
            }
        }
        boolean changed = !activeFaces.equals(lastSentFaces);
        faceRefreshTicks++;
        if (changed || (!activeFaces.isEmpty() && faceRefreshTicks >= 5)) {
            lastSentFaces.clear();
            lastSentFaces.addAll(activeFaces);
            PacketDistributor.sendToServer(new FaceActivationPayload(active, new ArrayList<>(lastSentFaces)));
            faceRefreshTicks = 0;
        }
    }

    /**
     * REDSTONE_CHANNEL keys: while held, trigger the key's marked Create Redstone Link
     * frequency pair (wireless redstone). Mirroring Create's Linked Controller, the
     * payload is sent on change and refreshed every 5 ticks while held.
     */
    private static void updateRedstoneChannels(long window) {
        if (active == null) {
            return;
        }
        activeRedstoneChannels.clear();
        for (Map.Entry<Integer, ChairKeymap.KeyBinding> entry : ChairKeymap.bindings().entrySet()) {
            ChairKeymap.KeyBinding binding = entry.getValue();
            if (binding.function() != PilotFunction.REDSTONE_CHANNEL
                    || !InputConstants.isKeyDown(window, entry.getKey())) {
                continue;
            }
            RedstoneChannelPair pair = binding.channelPair();
            if (!pair.isEmpty() && activeRedstoneChannels.size() < RedstoneChannelPayload.MAX_CHANNELS) {
                activeRedstoneChannels.add(pair);
            }
        }
        boolean changed = !activeRedstoneChannels.equals(lastSentRedstoneChannels);
        redstoneRefreshTicks++;
        // Same as Create's Linked Controller: send immediately on change, then refresh
        // pressed channels every 5 ticks; the server entries expire after 30 ticks.
        if (changed || (!activeRedstoneChannels.isEmpty() && redstoneRefreshTicks >= 5)) {
            lastSentRedstoneChannels.clear();
            lastSentRedstoneChannels.addAll(activeRedstoneChannels);
            PacketDistributor.sendToServer(new RedstoneChannelPayload(active, new ArrayList<>(lastSentRedstoneChannels)));
            redstoneRefreshTicks = 0;
        }
    }

    public static void onPlayerTurn(CalculatePlayerTurnEvent event) {
        Minecraft mc = Minecraft.getInstance();
        double x = mc.mouseHandler.xpos();
        double y = mc.mouseHandler.ypos();
        double dx = Double.isNaN(lastMouseX) ? 0.0 : x - lastMouseX;
        double dy = Double.isNaN(lastMouseY) ? 0.0 : y - lastMouseY;
        lastMouseX = x;
        lastMouseY = y;
        if (active != null && mc.screen == null) {
            if (limb > 0) {
                double s = 0.6 * mc.options.sensitivity().get() + 0.2;
                double perPixel = 0.4 * s * s * s * 8.0;
                limbUp = (limbUp - dy * perPixel) % 16384.0;
                limbFwd = (limbFwd + dx * perPixel) % 16384.0;
                event.setMouseSensitivity(-0.3333333333333333);
                event.setCinematicCameraEnabled(false);
            } else if (ChairKeymap.isDown(PilotFunction.LEAN, mc.getWindow().getWindow())) {
                if (turnMode) {
                    double s = 0.6 * mc.options.sensitivity().get() + 0.2;
                    turnPending -= dx * TURN_PER_PIXEL * s * s * s * 8.0;
                    leanPitch = Math.max(-Math.toDegrees(WalkerBrain.MAX_LEAN),
                            Math.min(Math.toDegrees(WalkerBrain.MAX_LEAN), leanPitch - dy * LEAN_PER_PIXEL));
                    event.setMouseSensitivity(-0.3333333333333333);
                    event.setCinematicCameraEnabled(false);
                } else {
                    leanRoll += dx * LEAN_PER_PIXEL;
                    leanPitch -= dy * LEAN_PER_PIXEL;
                    double max = Math.toDegrees(WalkerBrain.MAX_LEAN);
                    double size = Math.hypot(leanRoll, leanPitch);
                    if (size > max) {
                        leanRoll *= max / size;
                        leanPitch *= max / size;
                    }
                    event.setMouseSensitivity(-0.3333333333333333);
                    event.setCinematicCameraEnabled(false);
                }
            }
        }
    }

    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        if (active != null && event.getScrollDeltaY() != 0.0) {
            event.setCanceled(true);
            shiftGear(event.getScrollDeltaY() > 0.0 ? 1 : -1);
        }
    }

    // Use the frame visible at key-down, even if the tap starts and ends between two game ticks.
    public static void onPilotKey(InputEvent.Key event) {
        if (active == null || event.getAction() != GLFW.GLFW_PRESS || Minecraft.getInstance().screen != null
                || ChairKeymap.getFunction(event.getKey()) != PilotFunction.SWITCH_MISSILE_TARGET) return;
        messageTimer = 60;
        MissileTargetHud.switchTarget(active);
    }

    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (active != null && event.getKeyMapping().getKey().getType() == InputConstants.Type.MOUSE) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (active != null || event.getEntity().getVehicle() instanceof ControlChairSeatEntity) {
            Input in = event.getInput();
            in.forwardImpulse = 0.0F;
            in.leftImpulse = 0.0F;
            in.up = in.down = in.left = in.right = false;
            in.jumping = false;
            // Do not force shiftKeyDown here. A Shift key bound to a chair function is
            // already hidden from its KeyMapping by the key capture, while an unbound
            // Shift key keeps its normal sneak / dismount behaviour. The two physical
            // Shift keys are handled independently.
        }
    }

    // ---------------------------------------------------------------------
    // HUD (replaces let_it_walk's GearHud while the chair controller is active)
    // ---------------------------------------------------------------------
    private static final ResourceLocation HUD_BASE =
            ResourceLocation.fromNamespaceAndPath("let_it_walk", "hud/updated_hud_base");
    private static final ResourceLocation HUD_EMPTY =
            ResourceLocation.fromNamespaceAndPath("let_it_walk", "hud/updated_hud_empty");
    private static final ResourceLocation HUD_LAVA =
            ResourceLocation.fromNamespaceAndPath("let_it_walk", "hud/updated_hud_lava");
    private static final ResourceLocation HUD_FULL =
            ResourceLocation.fromNamespaceAndPath("let_it_walk", "hud/updated_hud_full");
    private static final int CHARGE_TEXT = 12802340;
    private static final int GEAR_TEXT = 9409952;
    private static final int HUD_OUTLINE = 2172722;
    private static final int[] GEAR_END = {34, 69, 109, 144, 182};
    private static float hudShown = -1.0F;
    private static long hudLastNanos;

    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (!isActive()) {
            hudShown = -1.0F;
            return;
        }
        if (CombatWalkerPilotHud.isActive()) {
            if (event.getName().equals(VanillaGuiLayers.HOTBAR)
                    || event.getName().equals(VanillaGuiLayers.EXPERIENCE_LEVEL)
                    || event.getName().equals(VanillaGuiLayers.EXPERIENCE_BAR)) {
                event.setCanceled(true);
                if (event.getName().equals(VanillaGuiLayers.EXPERIENCE_BAR)) {
                    net.minecraft.client.gui.GuiGraphics graphics = event.getGuiGraphics();
                    float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
                    MissileTargetHud.render(graphics, partialTick);
                    CombatWalkerPilotHud.render(graphics, partialTick);
                    // Keep let_it_walk's gear / charge bar, placed above the vanilla
                    // armor row so health, hunger and armor stay legible.
                    // It stays in real GUI pixels on purpose: the vanilla health,
                    // hunger and armor rows do not follow the pilot HUD's responsive
                    // down-scale, so this bar keeps its fixed slot above them.
                    renderHud(graphics, partialTick, graphics.guiHeight() - 67);
                }
            }
            return;
        }
        if (event.getName().equals(VanillaGuiLayers.EXPERIENCE_LEVEL)) {
            event.setCanceled(true);
        } else if (event.getName().equals(VanillaGuiLayers.EXPERIENCE_BAR)) {
            event.setCanceled(true);
            net.minecraft.client.gui.GuiGraphics graphics = event.getGuiGraphics();
            renderHud(graphics,
                    event.getPartialTick().getGameTimeDeltaPartialTick(false),
                    graphics.guiHeight() - 38);
        }
    }

    private static void renderHud(net.minecraft.client.gui.GuiGraphics graphics, float partialTick, int y) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui) {
            return;
        }
        // While flying, Space is altitude-up rather than jump charge; keep the
        // normal gear indicator instead of switching to the jump charge bar.
        float charge = CombatWalkerPilotHud.isFlying() ? -1.0F : jumpCharge(partialTick);
        if (charge >= 0.0F) {
            boolean jets = jetJump();
            hudBar(graphics, 182, jets ? HUD_LAVA : HUD_FULL, Math.round(charge * 182.0F),
                    Math.round(charge * 100.0F) + "%", jets ? CHARGE_TEXT : GEAR_TEXT, y);
        } else {
            float dash = dashCharge(partialTick);
            if (dash >= 0.0F) {
                float strength = (float) (0.3 + 0.7 * dash);
                hudBar(graphics, 182, HUD_LAVA, Math.round(strength * 182.0F),
                        Math.round(strength * 100.0F) + "%", CHARGE_TEXT, y);
            } else {
                int currentGear = Math.max(0, Math.min(GEAR_END.length - 1, gear()));
                float target = GEAR_END[currentGear];
                long now = System.nanoTime();
                float dt = hudShown < 0.0F ? 1.0F
                        : Math.min(0.25F, (float) (now - hudLastNanos) / 1.0E9F);
                hudLastNanos = now;
                hudShown = hudShown < 0.0F ? target
                        : hudShown + (target - hudShown) * (1.0F - (float) Math.exp(-12.0F * dt));
                int top = Math.max(0, Math.min(GEAR_END.length - 1, topGear()));
                hudBar(graphics, GEAR_END[top], HUD_FULL, Math.round(hudShown),
                        String.valueOf(currentGear + 1), GEAR_TEXT, y);
            }
        }
    }

    private static void hudBar(net.minecraft.client.gui.GuiGraphics graphics, int open,
                               ResourceLocation fill, int filled, String label, int color, int y) {
        int x = graphics.guiWidth() / 2 - 91;
        graphics.blitSprite(HUD_BASE, x, y, 182, 16);
        int end = Math.max(0, Math.min(182, open));
        if (end > 0) {
            graphics.blitSprite(HUD_EMPTY, 182, 16, 0, 0, x, y, end, 16);
        }
        int width = Math.max(0, Math.min(182, filled));
        if (width > 0) {
            graphics.blitSprite(fill, 182, 16, 0, 0, x, y, width, 16);
        }
        var font = Minecraft.getInstance().font;
        int lx = (graphics.guiWidth() - font.width(label)) / 2;
        int ly = y - 9;
        graphics.drawString(font, label, lx + 1, ly, HUD_OUTLINE, false);
        graphics.drawString(font, label, lx - 1, ly, HUD_OUTLINE, false);
        graphics.drawString(font, label, lx, ly + 1, HUD_OUTLINE, false);
        graphics.drawString(font, label, lx, ly - 1, HUD_OUTLINE, false);
        graphics.drawString(font, label, lx, ly, color, false);
    }
}
