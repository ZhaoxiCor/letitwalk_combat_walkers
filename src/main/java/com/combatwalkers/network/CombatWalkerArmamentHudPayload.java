package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.ArmamentReadout;
import com.combatwalkers.armament.contract.BallisticDiagnostic;
import com.combatwalkers.armament.contract.BallisticResolution;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionStatus;
import com.combatwalkers.armament.contract.StationFireControlReadout;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.client.CombatWalkerPilotHud;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.WalkerFirearm;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Server -&gt; client: the armament part of the pilot HUD (PLAN 5.3 / S4).
 * Carries the hand ammo kind of both hands plus the cannon stations that
 * follow the held left/right mouse trigger, so the HUD can render the ammo
 * kind next to the legacy ammo count and a follower list above each hand
 * panel.
 *
 * <p>The legacy {@link CombatWalkerPilotHudPayload} keeps its wire format and
 * stays the only source of ammo counts, reload ticks and base HUD state. This
 * payload is additive and is only sent while a player sits on a
 * {@link ControlChairSeatEntity}, and only when the snapshot changed.</p>
 *
 * <p>All snapshot builders ({@link #forChair}, {@link #forWalker},
 * {@link #snapshot}, {@link #handAmmo}) and the codec are pure server/common
 * code so GameTests can exercise them without a client.</p>
 */
public record CombatWalkerArmamentHudPayload(boolean active, BlockPos chairPos,
                                             HandAmmo left, HandAmmo right,
                                             List<StationReadout> followLeft,
                                             List<StationReadout> followRight,
                                             List<StationFireControlReadout> fireControl)
        implements CustomPacketPayload {
    /** Maximum followers published per HUD side (PLAN 5.3). */
    public static final int MAX_FOLLOWERS_PER_SIDE = 8;
    /** Maximum fire-control station snapshots carried by one HUD payload (§14.9). */
    public static final int MAX_FIRE_CONTROL_STATIONS = 16;
    /** Encoded byte limit of one ammo kind item id. */
    public static final int MAX_AMMO_KIND_ID_BYTES = 128;
    /** Encoded byte limit of one station key. */
    public static final int MAX_STATION_KEY_BYTES = 128;
    /** Encoded byte limit of one station name translation key. */
    public static final int MAX_NAME_KEY_BYTES = 128;
    /** Encoded byte limit of one station name argument (64 chars, at most 4 UTF-8 bytes each). */
    public static final int MAX_NAME_ARG_BYTES = StationReadout.MAX_NAME_ARG_LENGTH * 4;
    /** Encoded byte limit of the pending-round registry id carried by a ballistic diagnostic. */
    public static final int MAX_BALLISTIC_ROUND_ID_BYTES = 128;

    /** Prefix of the HUD translation keys shared with the CBC station readout. */
    public static final String HUD_PREFIX = "hud.letitwalk_combat_walkers.";
    private static final String AUTOCANNON_NAME_PREFIX = HUD_PREFIX + "cannon.autocannon.";
    private static final String BIG_CANNON_NAME_PREFIX = HUD_PREFIX + "cannon.cannon.";
    private static final String OTHER_MATERIAL_SUFFIX = "other";
    private static final String CBC_NAMESPACE = "createbigcannons";
    private static final String MATERIAL_PREFIX = "material.";
    /** Material paths with a bundled {@code material.<path>} translation in both languages. */
    private static final Set<String> BUNDLED_MATERIALS =
            Set.of("cast_iron", "bronze", "steel", "log", "wrought_iron", "nethersteel");

    public static final Type<CombatWalkerArmamentHudPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_armament_hud"));

    public static final CombatWalkerArmamentHudPayload INACTIVE =
            new CombatWalkerArmamentHudPayload(false, BlockPos.ZERO, HandAmmo.EMPTY_SLOT, HandAmmo.EMPTY_SLOT,
                    List.of(), List.of(), List.of());

    public static final StreamCodec<FriendlyByteBuf, CombatWalkerArmamentHudPayload> STREAM_CODEC =
            StreamCodec.of(CombatWalkerArmamentHudPayload::encode, CombatWalkerArmamentHudPayload::decode);

    private record Sent(long epoch, CombatWalkerArmamentHudPayload payload) {
    }

    /** Low-frequency presentation cadence; fire outcomes travel on their own channel. */
    static final int SNAPSHOT_INTERVAL_TICKS = 4;

    private static final Map<UUID, Sent> LAST_SENT = new HashMap<>();

    /**
     * Hand ammo kind state machine (PLAN 5.3). The wire ids are a network
     * contract: append only.
     */
    public enum HandAmmoState {
        /** No weapon in the hand slot. */
        EMPTY_SLOT(0),
        /** A weapon that is not a {@link WalkerFirearm} (melee, tool, ...). */
        NOT_REQUIRED(1),
        /** A {@link WalkerFirearm} with neither a buffered round nor an ammo mark. */
        NO_MARK(2),
        /** A {@link WalkerFirearm} with a known ammo kind id. */
        AMMO_ITEM(3);

        private final int wireId;

        HandAmmoState(int wireId) {
            this.wireId = wireId;
        }

        public int wireId() {
            return wireId;
        }

        @Nullable
        public static HandAmmoState byWireId(int wireId) {
            for (HandAmmoState state : values()) {
                if (state.wireId == wireId) {
                    return state;
                }
            }
            return null;
        }
    }

    /**
     * Ammo kind of one hand: a state plus, only for {@link HandAmmoState#AMMO_ITEM},
     * the registry id of the item that names the kind. All other states carry
     * an empty id.
     */
    public record HandAmmo(String ammoKindId, HandAmmoState ammoKindState) {
        public static final HandAmmo EMPTY_SLOT = new HandAmmo("", HandAmmoState.EMPTY_SLOT);
        public static final HandAmmo NOT_REQUIRED = new HandAmmo("", HandAmmoState.NOT_REQUIRED);
        public static final HandAmmo NO_MARK = new HandAmmo("", HandAmmoState.NO_MARK);

        public HandAmmo {
            ammoKindId = ammoKindId == null ? "" : ammoKindId;
            ammoKindState = ammoKindState == null ? HandAmmoState.EMPTY_SLOT : ammoKindState;
            ammoKindId = truncateUtf8(ammoKindId, MAX_AMMO_KIND_ID_BYTES);
            if (ammoKindState != HandAmmoState.AMMO_ITEM) {
                ammoKindId = "";
            } else if (ammoKindId.isEmpty()) {
                // An AMMO_ITEM without an item id cannot name its kind: degrade to "no mark".
                ammoKindState = HandAmmoState.NO_MARK;
            }
        }

        /** Builds an {@code AMMO_ITEM} entry naming the given item's registry id. */
        public static HandAmmo ofItem(Item item) {
            Objects.requireNonNull(item, "item");
            return new HandAmmo(BuiltInRegistries.ITEM.getKey(item).toString(), HandAmmoState.AMMO_ITEM);
        }

        /** Builds an {@code AMMO_ITEM} entry naming the given stack's item. */
        public static HandAmmo ofStack(@Nullable ItemStack stack) {
            return stack == null || stack.isEmpty() ? EMPTY_SLOT : ofItem(stack.getItem());
        }
    }

    public CombatWalkerArmamentHudPayload {
        chairPos = chairPos == null ? BlockPos.ZERO : chairPos.immutable();
        left = left == null ? HandAmmo.EMPTY_SLOT : left;
        right = right == null ? HandAmmo.EMPTY_SLOT : right;
        followLeft = normalizeFollowers(followLeft, TriggerGroup.PRIMARY);
        followRight = normalizeFollowers(followRight, TriggerGroup.SECONDARY);
        fireControl = normalizeFireControl(fireControl);
        if (!active) {
            // A non-active snapshot never carries payload data (PLAN 5.3 / 7.2).
            chairPos = BlockPos.ZERO;
            left = HandAmmo.EMPTY_SLOT;
            right = HandAmmo.EMPTY_SLOT;
            followLeft = List.of();
            followRight = List.of();
            fireControl = List.of();
        }
    }

    /** Compatibility constructor: a payload without fire-control station snapshots. */
    public CombatWalkerArmamentHudPayload(boolean active, BlockPos chairPos, HandAmmo left, HandAmmo right,
                                          List<StationReadout> followLeft, List<StationReadout> followRight) {
        this(active, chairPos, left, right, followLeft, followRight, List.of());
    }

    public String leftAmmoKindId() {
        return left.ammoKindId();
    }

    public HandAmmoState leftAmmoKindState() {
        return left.ammoKindState();
    }

    public String rightAmmoKindId() {
        return right.ammoKindId();
    }

    public HandAmmoState rightAmmoKindState() {
        return right.ammoKindState();
    }

    // ------------------------------------------------------------------
    // Hand ammo kind state machine
    // ------------------------------------------------------------------

    /**
     * Classifies one hand from the walker weapon state: empty slot,
     * non-firearm, firearm with a buffered round (buffer wins), firearm with
     * only an ammo mark, or firearm with neither.
     */
    public static HandAmmo handAmmo(@Nullable WalkerWeaponState weapons, @Nullable BlockPos handPos) {
        if (weapons == null || handPos == null) {
            return HandAmmo.EMPTY_SLOT;
        }
        ItemStack weapon = weapons.weapon(handPos);
        WalkerWeaponState.HandEntry entry = weapons.handEntry(handPos);
        ItemStack buffer = entry == null ? ItemStack.EMPTY : entry.ammoBuffer();
        ItemStack filter = entry == null ? ItemStack.EMPTY : entry.ammoFilter();
        return classifyHand(weapon, buffer, filter);
    }

    /**
     * Pure stack-level rule shared by {@link #handAmmo} and tests: empty
     * weapon slot, non-firearm, then buffer item before ammo mark.
     */
    public static HandAmmo classifyHand(@Nullable ItemStack weapon, @Nullable ItemStack ammoBuffer,
                                        @Nullable ItemStack ammoFilter) {
        if (weapon == null || weapon.isEmpty()) {
            return HandAmmo.EMPTY_SLOT;
        }
        if (!(weapon.getItem() instanceof WalkerFirearm)) {
            return HandAmmo.NOT_REQUIRED;
        }
        if (ammoBuffer != null && !ammoBuffer.isEmpty()) {
            return HandAmmo.ofItem(ammoBuffer.getItem());
        }
        if (ammoFilter != null && !ammoFilter.isEmpty()) {
            return HandAmmo.ofItem(ammoFilter.getItem());
        }
        return HandAmmo.NO_MARK;
    }

    // ------------------------------------------------------------------
    // Snapshot construction (server side; callable from GameTests)
    // ------------------------------------------------------------------

    /**
     * Pure snapshot builder. Hands are classified from {@code weapons} and the
     * two hand positions; followers come exclusively from the coordinator's
     * published {@link ArmamentReadout} (never from a live catalog scan).
     */
    public static CombatWalkerArmamentHudPayload snapshot(BlockPos chairPos,
                                                          @Nullable WalkerWeaponState weapons,
                                                          @Nullable BlockPos leftHand,
                                                          @Nullable BlockPos rightHand,
                                                          @Nullable ArmamentReadout readout) {
        if (chairPos == null) {
            return INACTIVE;
        }
        HandAmmo leftKind = handAmmo(weapons, leftHand);
        HandAmmo rightKind = handAmmo(weapons, rightHand);
        List<StationReadout> leftFollowers = readout == null ? List.of() : readout.followers(TriggerGroup.PRIMARY);
        List<StationReadout> rightFollowers = readout == null ? List.of() : readout.followers(TriggerGroup.SECONDARY);
        List<StationFireControlReadout> fireControl = readout == null
                ? List.of() : readout.fireControl();
        return new CombatWalkerArmamentHudPayload(true, chairPos, leftKind, rightKind,
                leftFollowers, rightFollowers, fireControl);
    }

    /**
     * Snapshot for a combat walker accessed directly (no chair lookup): the
     * active payload needs a non-destroyed combat walker state, otherwise
     * {@link #INACTIVE} is returned.
     */
    public static CombatWalkerArmamentHudPayload forWalker(BlockPos chairPos,
                                                           @Nullable WalkerCoreBlockEntity core,
                                                           @Nullable CombatWalkerAccess access) {
        if (chairPos == null || access == null || !access.isCombatWalker()) {
            return INACTIVE;
        }
        CombatWalkerState state = access.getCombatWalkerState();
        if (state == null || state.isDestroyed()) {
            return INACTIVE;
        }
        WalkerWeaponState weapons = access.getWeaponState();
        WalkerWeaponSystem.HandSlots hands = core == null
                ? new WalkerWeaponSystem.HandSlots(null, null) : WalkerWeaponSystem.handSlots(core);
        return snapshot(chairPos, weapons, hands.left(), hands.right(), access.getArmamentReadout());
    }

    /**
     * Server snapshot for the pilot of one control chair. Mirrors the legacy
     * HUD payload's chair/walker resolution; any missing, non-walker or
     * destroyed link yields {@link #INACTIVE}.
     */
    public static CombatWalkerArmamentHudPayload forChair(ServerLevel level, BlockPos chairPos) {
        if (level == null || chairPos == null) {
            return INACTIVE;
        }
        if (!(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity chair)) {
            return INACTIVE;
        }
        WalkerCoreBlockEntity core = CombatWalkerAimPayload.resolveChairWalker(level, chair);
        if (!(core instanceof CombatWalkerAccess access)) {
            return INACTIVE;
        }
        return forWalker(chairPos, core, access);
    }

    // ------------------------------------------------------------------
    // Network codec
    // ------------------------------------------------------------------

    private static void encode(FriendlyByteBuf buf, CombatWalkerArmamentHudPayload payload) {
        buf.writeBoolean(payload.active());
        BlockPos.STREAM_CODEC.encode(buf, payload.chairPos());
        writeHand(buf, payload.left());
        writeHand(buf, payload.right());
        writeFollowers(buf, payload.followLeft());
        writeFollowers(buf, payload.followRight());
        writeFireControl(buf, payload.fireControl());
    }

    private static CombatWalkerArmamentHudPayload decode(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        BlockPos chairPos = BlockPos.STREAM_CODEC.decode(buf);
        HandAmmo left = readHand(buf);
        HandAmmo right = readHand(buf);
        List<StationReadout> followLeft = readFollowers(buf);
        List<StationReadout> followRight = readFollowers(buf);
        List<StationFireControlReadout> fireControl = readFireControl(buf);
        return new CombatWalkerArmamentHudPayload(active, chairPos, left, right, followLeft, followRight,
                fireControl);
    }

    private static void writeHand(FriendlyByteBuf buf, HandAmmo hand) {
        writeString(buf, hand.ammoKindId(), MAX_AMMO_KIND_ID_BYTES);
        buf.writeByte(hand.ammoKindState().wireId());
    }

    private static HandAmmo readHand(FriendlyByteBuf buf) {
        String id = readString(buf, MAX_AMMO_KIND_ID_BYTES);
        int wireId = buf.readUnsignedByte();
        HandAmmoState state = HandAmmoState.byWireId(wireId);
        if (state == null) {
            throw new DecoderException("Unknown hand ammo kind state: " + wireId);
        }
        return new HandAmmo(id, state);
    }

    private static void writeFollowers(FriendlyByteBuf buf, List<StationReadout> followers) {
        int count = Math.min(followers.size(), MAX_FOLLOWERS_PER_SIDE);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            writeStation(buf, followers.get(i));
        }
    }

    private static List<StationReadout> readFollowers(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_FOLLOWERS_PER_SIDE) {
            throw new DecoderException("Too many HUD followers: " + count);
        }
        List<StationReadout> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            result.add(readStation(buf));
        }
        return result;
    }

    private static void writeStation(FriendlyByteBuf buf, StationReadout station) {
        writeString(buf, station.stationKey(), MAX_STATION_KEY_BYTES);
        writeString(buf, station.nameKey(), MAX_NAME_KEY_BYTES);
        List<String> args = station.nameArgs();
        buf.writeVarInt(args.size());
        for (String arg : args) {
            writeString(buf, arg, MAX_NAME_ARG_BYTES);
        }
        buf.writeVarInt(station.group().ordinal());
        buf.writeVarInt(station.mode().ordinal());
        buf.writeBoolean(station.followsTrigger());
    }

    private static StationReadout readStation(FriendlyByteBuf buf) {
        String stationKey = readString(buf, MAX_STATION_KEY_BYTES);
        String nameKey = readString(buf, MAX_NAME_KEY_BYTES);
        int argCount = buf.readVarInt();
        if (argCount < 0 || argCount > StationReadout.MAX_NAME_ARGS) {
            throw new DecoderException("Too many station name args: " + argCount);
        }
        List<String> args = new ArrayList<>(argCount);
        for (int i = 0; i < argCount; i++) {
            args.add(readString(buf, MAX_NAME_ARG_BYTES));
        }
        TriggerGroup[] groups = TriggerGroup.values();
        int groupOrdinal = buf.readVarInt();
        if (groupOrdinal < 0 || groupOrdinal >= groups.length) {
            throw new DecoderException("Unknown trigger group ordinal: " + groupOrdinal);
        }
        ActivationMode[] modes = ActivationMode.values();
        int modeOrdinal = buf.readVarInt();
        if (modeOrdinal < 0 || modeOrdinal >= modes.length) {
            throw new DecoderException("Unknown activation mode ordinal: " + modeOrdinal);
        }
        boolean followsTrigger = buf.readBoolean();
        try {
            return new StationReadout(stationKey, nameKey, args, groups[groupOrdinal], modes[modeOrdinal],
                    followsTrigger);
        } catch (RuntimeException ex) {
            throw new DecoderException("Invalid station readout: " + ex.getMessage(), ex);
        }
    }

    // ------------------------------------------------------------------
    // Fire-control station readout codec (§14.9)
    // ------------------------------------------------------------------

    private static void writeFireControl(FriendlyByteBuf buf, List<StationFireControlReadout> readouts) {
        int count = Math.min(readouts.size(), MAX_FIRE_CONTROL_STATIONS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            writeFireControlStation(buf, readouts.get(i));
        }
    }

    private static List<StationFireControlReadout> readFireControl(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_FIRE_CONTROL_STATIONS) {
            throw new DecoderException("Too many fire-control HUD stations: " + count);
        }
        List<StationFireControlReadout> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            result.add(readFireControlStation(buf));
        }
        return result;
    }

    private static void writeFireControlStation(FriendlyByteBuf buf, StationFireControlReadout readout) {
        writeString(buf, readout.stationKey(), MAX_STATION_KEY_BYTES);
        writeString(buf, readout.nameKey(), MAX_NAME_KEY_BYTES);
        List<String> args = readout.nameArgs();
        buf.writeVarInt(args.size());
        for (String arg : args) {
            writeString(buf, arg, MAX_NAME_ARG_BYTES);
        }
        buf.writeVarInt(readout.aimSource().wireId());
        buf.writeVarInt(readout.triggerGroup().ordinal());
        buf.writeVarInt(readout.activationMode().ordinal());
        buf.writeBoolean(readout.admitted());
        buf.writeVarInt(readout.status().ordinal());
        buf.writeVarInt(readout.reason().ordinal());
        AssistTargetKind kind = readout.targetKind();
        buf.writeBoolean(kind != null);
        if (kind != null) {
            buf.writeVarInt(kind.ordinal());
        }
        writeString(buf, readout.targetNameKey(), MAX_NAME_KEY_BYTES);
        SharedTrackTable.State state = readout.trackState();
        buf.writeBoolean(state != null);
        if (state != null) {
            buf.writeVarInt(state.ordinal());
        }
        BallisticDiagnostic ballistic = readout.ballisticDiagnostic();
        buf.writeBoolean(ballistic != null);
        if (ballistic != null) {
            buf.writeVarInt(ballistic.resolution().ordinal());
            writeString(buf, ballistic.roundId(), MAX_BALLISTIC_ROUND_ID_BYTES);
        }
    }

    private static StationFireControlReadout readFireControlStation(FriendlyByteBuf buf) {
        String stationKey = readString(buf, MAX_STATION_KEY_BYTES);
        String nameKey = readString(buf, MAX_NAME_KEY_BYTES);
        int argCount = buf.readVarInt();
        if (argCount < 0 || argCount > StationFireControlReadout.MAX_NAME_ARGS) {
            throw new DecoderException("Too many fire-control station name args: " + argCount);
        }
        List<String> args = new ArrayList<>(argCount);
        for (int i = 0; i < argCount; i++) {
            args.add(readString(buf, MAX_NAME_ARG_BYTES));
        }
        int aimWireId = buf.readVarInt();
        AimSource aimSource = AimSource.byWireId(aimWireId);
        if (aimSource == null) {
            throw new DecoderException("Unknown fire-control aim source wire id: " + aimWireId);
        }
        TriggerGroup[] groups = TriggerGroup.values();
        int groupOrdinal = buf.readVarInt();
        if (groupOrdinal < 0 || groupOrdinal >= groups.length) {
            throw new DecoderException("Unknown fire-control trigger group ordinal: " + groupOrdinal);
        }
        ActivationMode[] modes = ActivationMode.values();
        int modeOrdinal = buf.readVarInt();
        if (modeOrdinal < 0 || modeOrdinal >= modes.length) {
            throw new DecoderException("Unknown fire-control activation mode ordinal: " + modeOrdinal);
        }
        boolean admitted = buf.readBoolean();
        ExecutionStatus[] statuses = ExecutionStatus.values();
        int statusOrdinal = buf.readVarInt();
        if (statusOrdinal < 0 || statusOrdinal >= statuses.length) {
            throw new DecoderException("Unknown fire-control execution status ordinal: " + statusOrdinal);
        }
        ExecutionReason[] reasons = ExecutionReason.values();
        int reasonOrdinal = buf.readVarInt();
        if (reasonOrdinal < 0 || reasonOrdinal >= reasons.length) {
            throw new DecoderException("Unknown fire-control execution reason ordinal: " + reasonOrdinal);
        }
        AssistTargetKind targetKind = null;
        if (buf.readBoolean()) {
            AssistTargetKind[] kinds = AssistTargetKind.values();
            int kindOrdinal = buf.readVarInt();
            if (kindOrdinal < 0 || kindOrdinal >= kinds.length) {
                throw new DecoderException("Unknown fire-control target kind ordinal: " + kindOrdinal);
            }
            targetKind = kinds[kindOrdinal];
        }
        String targetNameKey = readString(buf, MAX_NAME_KEY_BYTES);
        SharedTrackTable.State trackState = null;
        if (buf.readBoolean()) {
            SharedTrackTable.State[] states = SharedTrackTable.State.values();
            int stateOrdinal = buf.readVarInt();
            if (stateOrdinal < 0 || stateOrdinal >= states.length) {
                throw new DecoderException("Unknown fire-control track state ordinal: " + stateOrdinal);
            }
            trackState = states[stateOrdinal];
        }
        BallisticDiagnostic ballistic = null;
        if (buf.readBoolean()) {
            BallisticResolution[] resolutions = BallisticResolution.values();
            int resolutionOrdinal = buf.readVarInt();
            if (resolutionOrdinal < 0 || resolutionOrdinal >= resolutions.length) {
                throw new DecoderException("Unknown ballistic resolution ordinal: " + resolutionOrdinal);
            }
            String roundId = readString(buf, MAX_BALLISTIC_ROUND_ID_BYTES);
            ballistic = new BallisticDiagnostic(resolutions[resolutionOrdinal], roundId);
        }
        try {
            return new StationFireControlReadout(stationKey, nameKey, args, aimSource, groups[groupOrdinal],
                    modes[modeOrdinal], admitted, statuses[statusOrdinal], reasons[reasonOrdinal],
                    targetKind, targetNameKey, trackState, ballistic);
        } catch (RuntimeException ex) {
            throw new DecoderException("Invalid fire-control station readout: " + ex.getMessage(), ex);
        }
    }

    private static void writeString(FriendlyByteBuf buf, String value, int maxBytes) {
        String bounded = truncateUtf8(value == null ? "" : value, maxBytes);
        byte[] bytes = bounded.getBytes(StandardCharsets.UTF_8);
        buf.writeVarInt(bytes.length);
        buf.writeBytes(bytes);
    }

    private static String readString(FriendlyByteBuf buf, int maxBytes) {
        int length = buf.readVarInt();
        if (length < 0 || length > maxBytes) {
            throw new DecoderException("HUD string too long: " + length + " bytes (max " + maxBytes + ")");
        }
        byte[] bytes = new byte[length];
        buf.readBytes(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------
    // Registration / client apply / per-tick cache
    // ------------------------------------------------------------------

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(TYPE, STREAM_CODEC, CombatWalkerArmamentHudPayload::handle);
    }

    public static void handle(CombatWalkerArmamentHudPayload payload, IPayloadContext context) {
        if (!FMLEnvironment.dist.isClient()) {
            return;
        }
        context.enqueueWork(() -> CombatWalkerPilotHud.applyArmament(payload));
    }

    /**
     * Sends the armament snapshot to every seated pilot when it changed.
     * Leaving the seat or losing the chair drops the cache entry; a vanished
     * chair sends one {@link #INACTIVE} to an active client. Logout and
     * server stop clear the cache via {@link #clearPlayer} / {@link #clearAll}.
     */
    public static void tick(ServerTickEvent.Post event) {
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            UUID playerId = player.getUUID();
            long epoch = PilotHudSession.activeEpoch(player);
            if (epoch == 0L) {
                LAST_SENT.remove(playerId);
                continue;
            }
            // A new session epoch always bypasses the cadence and gets a full
            // resend immediately. Within a live session the display payload is
            // rebuilt at 5 Hz instead of once per server tick.
            if (cachedEpoch(playerId) == epoch
                    && (event.getServer().getTickCount() & (SNAPSHOT_INTERVAL_TICKS - 1)) != 0) {
                continue;
            }
            Entity vehicle = player.getVehicle();
            if (!(vehicle instanceof ControlChairSeatEntity seat)) {
                LAST_SENT.remove(playerId);
                continue;
            }
            BlockPos chairPos = seat.chairPos();
            if (chairPos == null) {
                LAST_SENT.remove(playerId);
                continue;
            }
            ServerLevel level = player.serverLevel();
            if (!(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity)) {
                // Invalid or removed chair: clear the cache; an already active
                // client is told to drop its armament HUD data once.
                Sent previous = LAST_SENT.remove(playerId);
                if (previous != null && previous.epoch == epoch && previous.payload.active()) {
                    PacketDistributor.sendToPlayer(player, INACTIVE);
                }
                continue;
            }
            CombatWalkerArmamentHudPayload payload = forChair(level, chairPos);
            if (shouldSend(playerId, epoch, payload)) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    /** Package-private send gate; a new session epoch is always a full resend. */
    static boolean shouldSend(UUID playerId, long epoch, CombatWalkerArmamentHudPayload payload) {
        Sent previous = LAST_SENT.get(playerId);
        if (previous != null && previous.epoch == epoch && previous.payload.equals(payload)) {
            return false;
        }
        LAST_SENT.put(playerId, new Sent(epoch, payload));
        return true;
    }

    static long cachedEpoch(UUID playerId) {
        Sent sent = LAST_SENT.get(playerId);
        return sent == null ? 0L : sent.epoch;
    }

    public static void clearPlayer(UUID playerId) {
        LAST_SENT.remove(playerId);
    }

    public static void clearAll() {
        LAST_SENT.clear();
    }

    // ------------------------------------------------------------------
    // Client-side text helpers (pure: no GL / language manager access)
    // ------------------------------------------------------------------

    /**
     * Localises a {@link StationReadout} without pre-translated server text:
     * every name argument is wrapped as a literal component so it is never
     * interpreted as a format string, except the material argument of the
     * bundled {@code *.other} cannon keys, which maps to {@code material.<path>}
     * for bundled CBC materials and falls back to the raw material path/id.
     */
    public static Component readoutDisplayName(StationReadout readout) {
        Objects.requireNonNull(readout, "readout");
        return stationDisplayName(readout.nameKey(), readout.nameArgs());
    }

    /** Localises the station name carried by a fire-control readout. */
    public static Component fireControlDisplayName(StationFireControlReadout readout) {
        Objects.requireNonNull(readout, "readout");
        return stationDisplayName(readout.nameKey(), readout.nameArgs());
    }

    private static Component stationDisplayName(String nameKey, List<String> nameArgs) {
        Object[] args = new Object[nameArgs.size()];
        String key = nameKey;
        boolean otherMaterial = (key.startsWith(AUTOCANNON_NAME_PREFIX) || key.startsWith(BIG_CANNON_NAME_PREFIX))
                && key.endsWith("." + OTHER_MATERIAL_SUFFIX);
        for (int i = 0; i < args.length; i++) {
            String arg = nameArgs.get(i);
            if (otherMaterial && i == 1) {
                args[i] = materialDisplayName(arg);
            } else {
                args[i] = Component.literal(arg);
            }
        }
        return Component.translatable(key, args);
    }

    /**
     * Translation key of the current state or blocking reason. A station that
     * is not admitted always reports {@link ExecutionReason#ADMISSION_DENIED};
     * otherwise the station's own server reason wins over the broad status
     * when it has one, and a clean tick falls back to the status key. Only
     * server enums are mapped — no localized text is parsed.
     */
    public static String fireControlStatusKey(StationFireControlReadout readout) {
        Objects.requireNonNull(readout, "readout");
        if (!readout.admitted()) {
            return HUD_PREFIX + "fire_reason.admission_denied";
        }
        if (readout.reason() != ExecutionReason.NONE) {
            return reasonKey(readout.reason());
        }
        return HUD_PREFIX + "fire_status." + readout.status().name().toLowerCase(Locale.ROOT);
    }

    private static String reasonKey(ExecutionReason reason) {
        return HUD_PREFIX + "fire_reason." + reason.name().toLowerCase(Locale.ROOT);
    }

    /** Translation key of one structured ballistic resolution/server diagnostic code. */
    public static String fireControlBallisticLabelKey(BallisticResolution resolution) {
        Objects.requireNonNull(resolution, "resolution");
        return HUD_PREFIX + "ballistic." + resolution.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Localised ballistic explanation when the visible fire-control reason is
     * {@link ExecutionReason#BALLISTICS_UNRESOLVED} and the server supplied a
     * current diagnostic. Returns null otherwise, so an admission or safety
     * lock is never hidden by a stale sub-reason. The round id is appended
     * only when present; no raw exception or server-localized text is sent.
     */
    @Nullable
    public static Component fireControlBallisticDetail(StationFireControlReadout readout) {
        Objects.requireNonNull(readout, "readout");
        BallisticDiagnostic diagnostic = readout.ballisticDiagnostic();
        if (!readout.admitted() || readout.reason() != ExecutionReason.BALLISTICS_UNRESOLVED
                || diagnostic == null) {
            return null;
        }
        Component label = Component.translatable(fireControlBallisticLabelKey(diagnostic.resolution()));
        if (diagnostic.roundId().isEmpty()) {
            return label;
        }
        return Component.translatable(HUD_PREFIX + "ballistic.detail", label,
                Component.literal(diagnostic.roundId()));
    }

    public static String fireControlAimLabelKey(AimSource aimSource) {
        Objects.requireNonNull(aimSource, "aimSource");
        return HUD_PREFIX + "aim_source." + aimSource.serializedName();
    }

    /** Translation key of a trigger group using the shared cannon binding labels. */
    public static String fireControlTriggerLabelKey(TriggerGroup group) {
        Objects.requireNonNull(group, "group");
        return switch (group) {
            case PRIMARY -> "gui.letitwalk_combat_walkers.weapon_proxy.cannon_mode.follow_left";
            case SECONDARY -> "gui.letitwalk_combat_walkers.weapon_proxy.cannon_mode.follow_right";
            case AUTONOMOUS_1 -> "gui.letitwalk_combat_walkers.weapon_proxy.cannon_mode.autonomous_1";
            case AUTONOMOUS_2 -> "gui.letitwalk_combat_walkers.weapon_proxy.cannon_mode.autonomous_2";
            case AUTONOMOUS_3 -> "gui.letitwalk_combat_walkers.weapon_proxy.cannon_mode.autonomous_3";
            case AUTONOMOUS_4 -> "gui.letitwalk_combat_walkers.weapon_proxy.cannon_mode.autonomous_4";
            case FIRE_1 -> "gui.letitwalk_combat_walkers.weapon_proxy.cannon_mode.fire_group_1";
            case FIRE_2 -> "gui.letitwalk_combat_walkers.weapon_proxy.cannon_mode.fire_group_2";
            case FIRE_3 -> "gui.letitwalk_combat_walkers.weapon_proxy.cannon_mode.fire_group_3";
            case FIRE_4 -> "gui.letitwalk_combat_walkers.weapon_proxy.cannon_mode.fire_group_4";
        };
    }

    /** Translation key of the assigned shared-track state (or of "no track"). */
    public static String fireControlTrackLabelKey(@Nullable SharedTrackTable.State state) {
        if (state == null) {
            return HUD_PREFIX + "track.none";
        }
        return HUD_PREFIX + "track." + state.name().toLowerCase(Locale.ROOT);
    }

    /** Translation key of the target category (or of "no target"). */
    public static String fireControlTargetKindLabelKey(@Nullable AssistTargetKind kind) {
        if (kind == null) {
            return HUD_PREFIX + "target.none";
        }
        return HUD_PREFIX + "target_kind." + kind.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Localises the target name translation key carried by the readout. An
     * empty or absent name falls back to the category label; no server-side
     * localized text is involved.
     */
    public static Component fireControlTargetName(StationFireControlReadout readout) {
        Objects.requireNonNull(readout, "readout");
        if (readout.targetKind() == null) {
            return Component.translatable(HUD_PREFIX + "target.none");
        }
        if (readout.targetNameKey().isEmpty()) {
            return Component.translatable(fireControlTargetKindLabelKey(readout.targetKind()));
        }
        return Component.translatable(readout.targetNameKey());
    }

    /**
     * Display component of a material id argument carried by a readout:
     * bundled CBC materials use {@code material.<path>}, unknown CBC materials
     * fall back to the raw path and other namespaces to their full id.
     */
    public static Component materialDisplayName(@Nullable String rawMaterialId) {
        String value = rawMaterialId == null ? "" : rawMaterialId;
        if (value.isEmpty()) {
            // ResourceLocation.tryParse("") yields the synthetic id "minecraft:"; an absent material argument
            // must render as nothing rather than as a fabricated namespace.
            return Component.literal("");
        }
        ResourceLocation id = ResourceLocation.tryParse(value);
        if (id == null) {
            return Component.literal(value);
        }
        if (CBC_NAMESPACE.equals(id.getNamespace())) {
            return BUNDLED_MATERIALS.contains(id.getPath())
                    ? Component.translatable(MATERIAL_PREFIX + id.getPath())
                    : Component.literal(id.getPath());
        }
        return Component.literal(id.toString());
    }

    // ------------------------------------------------------------------
    // Normalisation helpers
    // ------------------------------------------------------------------

    private static List<StationReadout> normalizeFollowers(@Nullable List<StationReadout> source, TriggerGroup side) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        List<StationReadout> result = new ArrayList<>(Math.min(source.size(), MAX_FOLLOWERS_PER_SIDE));
        for (StationReadout readout : source) {
            if (result.size() >= MAX_FOLLOWERS_PER_SIDE) {
                break;
            }
            if (readout == null || !readout.followsTrigger() || readout.group() != side) {
                continue;
            }
            result.add(sanitize(readout));
        }
        return List.copyOf(result);
    }

    private static StationReadout sanitize(StationReadout readout) {
        String stationKey = truncateUtf8(readout.stationKey(), MAX_STATION_KEY_BYTES);
        String nameKey = truncateUtf8(readout.nameKey(), MAX_NAME_KEY_BYTES);
        List<String> args = readout.nameArgs();
        if (stationKey.equals(readout.stationKey()) && nameKey.equals(readout.nameKey())) {
            return readout;
        }
        return new StationReadout(stationKey, nameKey, args, readout.group(), readout.mode(),
                readout.followsTrigger());
    }

    private static List<StationFireControlReadout> normalizeFireControl(
            @Nullable List<StationFireControlReadout> source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        List<StationFireControlReadout> result = new ArrayList<>(Math.min(source.size(), MAX_FIRE_CONTROL_STATIONS));
        for (StationFireControlReadout readout : source) {
            if (result.size() >= MAX_FIRE_CONTROL_STATIONS) {
                break;
            }
            if (readout == null) {
                continue;
            }
            result.add(sanitize(readout));
        }
        return List.copyOf(result);
    }

    private static StationFireControlReadout sanitize(StationFireControlReadout readout) {
        String stationKey = truncateUtf8(readout.stationKey(), MAX_STATION_KEY_BYTES);
        String nameKey = truncateUtf8(readout.nameKey(), MAX_NAME_KEY_BYTES);
        List<String> args = readout.nameArgs();
        List<String> boundedArgs = new ArrayList<>(args.size());
        boolean argsChanged = false;
        for (String arg : args) {
            String bounded = truncateUtf8(arg, MAX_NAME_ARG_BYTES);
            if (!bounded.equals(arg)) {
                argsChanged = true;
            }
            boundedArgs.add(bounded);
        }
        String targetNameKey = truncateUtf8(readout.targetNameKey(), MAX_NAME_KEY_BYTES);
        BallisticDiagnostic ballistic = readout.ballisticDiagnostic();
        if (ballistic != null) {
            String boundedRoundId = truncateUtf8(ballistic.roundId(), MAX_BALLISTIC_ROUND_ID_BYTES);
            if (!boundedRoundId.equals(ballistic.roundId())) {
                ballistic = new BallisticDiagnostic(ballistic.resolution(), boundedRoundId);
            }
        }
        if (stationKey.equals(readout.stationKey()) && nameKey.equals(readout.nameKey()) && !argsChanged
                && targetNameKey.equals(readout.targetNameKey())
                && Objects.equals(ballistic, readout.ballisticDiagnostic())) {
            return readout;
        }
        return new StationFireControlReadout(stationKey, nameKey, argsChanged ? boundedArgs : args,
                readout.aimSource(), readout.triggerGroup(), readout.activationMode(), readout.admitted(),
                readout.status(), readout.reason(), readout.targetKind(), targetNameKey, readout.trackState(),
                ballistic);
    }

    /** Truncates to at most {@code maxBytes} UTF-8 bytes without splitting a code point. */
    static String truncateUtf8(@Nullable String value, int maxBytes) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (value.length() * 3 <= maxBytes) {
            // BMP-only fast path: at most 3 bytes per char, so it always fits.
            return value;
        }
        int used = 0;
        StringBuilder builder = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); ) {
            int codePoint = value.codePointAt(i);
            int bytes = utf8Length(codePoint);
            if (used + bytes > maxBytes) {
                break;
            }
            builder.appendCodePoint(codePoint);
            used += bytes;
            i += Character.charCount(codePoint);
        }
        return builder.toString();
    }

    private static int utf8Length(int codePoint) {
        if (codePoint < 0x80) {
            return 1;
        }
        if (codePoint < 0x800) {
            return 2;
        }
        if (codePoint < 0x10000) {
            return 3;
        }
        return 4;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
