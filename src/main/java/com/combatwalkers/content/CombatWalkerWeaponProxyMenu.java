package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.autonomy.ComputerPayload;
import com.combatwalkers.iff.IffService;
import com.combatwalkers.armament.station.ArmamentStations;
import com.combatwalkers.network.CannonProxyLayoutPayload;
import com.combatwalkers.network.MinerProxyLayoutPayload;
import com.combatwalkers.network.WeaponProxyLayoutPayload;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * Weapon proxy menu.
 *
 * Hand section: fixed mech-left and mech-right rows, each with exactly two
 * slots — a real weapon slot and a ghost ammo mark slot that can only be set
 * while a weapon is gripped. Mounted weapon section: one ghost ammo mark slot
 * per discovered torso/limb mounted weapon. Player inventory slots follow.
 *
 * <p>Unified page: the client shows hands, mounted weapons and cannon mounts
 * together in one scrollable list. Slots 0..{@link #CANNON_SLOT_START}-1 keep
 * their exact indices; appended after the player inventory are
 * {@link #MAX_CANNONS} ghost cannon projectile filter slots
 * ({@link #CANNON_SLOT_START}..{@link #CANNON_PROPELLANT_SLOT_START}-1) and
 * {@link #MAX_CANNONS} ghost big-cannon propellant filter slots
 * ({@link #CANNON_PROPELLANT_SLOT_START}..{@link #TOTAL_SLOTS}-1). Every slot
 * whose hand exists, whose weapon is gripped or whose cannon row exists (and
 * whose family supports that filter) is active at the same time, regardless
 * of where the client has scrolled its list. Binding
 * changes travel back through the vanilla menu-button packet
 * ({@link #clickMenuButton}).</p>
 */
public class CombatWalkerWeaponProxyMenu extends AbstractContainerMenu {
    public static final int MAX_HANDS = 2;
    public static final int SLOTS_PER_HAND = 2;
    public static final int MAX_MOUNTED_WEAPONS = 8;
    public static final int MOUNTED_SLOT_START = MAX_HANDS * SLOTS_PER_HAND;
    public static final int PLAYER_SLOT_START = MOUNTED_SLOT_START + MAX_MOUNTED_WEAPONS;
    /** Number of cannon rows / ghost filter slots appended after the player inventory. */
    public static final int MAX_CANNONS = 8;
    /**
     * First cannon filter slot. Equals the legacy total slot count
     * ({@code PLAYER_SLOT_START + 36} = 48), so every legacy slot keeps its
     * index: 0..3 hands, 4..11 mounted marks, 12..47 player inventory.
     */
    public static final int CANNON_SLOT_START = PLAYER_SLOT_START + 36;
    /** First big-cannon propellant filter slot, appended after the projectile filter slots. */
    public static final int CANNON_PROPELLANT_SLOT_START = CANNON_SLOT_START + MAX_CANNONS;
    /** Appended miner filter area, after every legacy and cannon ghost slot. */
    public static final int MINER_FILTER_SLOT_START = CANNON_PROPELLANT_SLOT_START + MAX_CANNONS;
    public static final int MINING_LASER_SLOT_START = MINER_FILTER_SLOT_START;
    public static final int MINER_FILTER_COUNT = WalkerEquipmentSlot.MINING_LASER.filterSlotCount()
            + WalkerEquipmentSlot.SURFACE_MINER.filterSlotCount();
    public static final int SURFACE_MINER_SLOT_START = MINING_LASER_SLOT_START
            + WalkerEquipmentSlot.MINING_LASER.filterSlotCount();
    /** Total number of menu slots: legacy + cannon ghosts + 3 laser + 9 surface-miner ghosts. */
    public static final int TOTAL_SLOTS = MINER_FILTER_SLOT_START + MINER_FILTER_COUNT;
    public static final int MAX_MINERS = WalkerMinerRuntime.MINER_SLOTS.size();
    public static final int MINER_FILTER_START_X = 20;
    public static final int MINER_ROW_START_Y = 120;
    public static final int MINER_ROW_HEIGHT = 42;
    public static final int MINER_SLOT_Y_OFFSET = 22;

    public static final int HAND_ROW_START_Y = 36;
    public static final int HAND_ROW_HEIGHT = 30;
    public static final int HAND_SLOT_Y_OFFSET = 10;
    public static final int WEAPON_SLOT_X = 16;
    public static final int HAND_AMMO_SLOT_X = 64;
    /** Nominal first-page row top; the screen repositions visible rows while paging. */
    public static final int MOUNTED_ROW_START_Y = 120;
    public static final int MOUNTED_ROW_HEIGHT = 20;
    public static final int MOUNTED_SLOT_Y_OFFSET = 1;
    public static final int MOUNTED_AMMO_SLOT_X = 168;
    public static final int PLAYER_SLOT_X = 284;
    public static final int PLAYER_MAIN_Y = 164;
    public static final int PLAYER_HOTBAR_Y = 222;
    public static final int CANNON_AMMO_SLOT_X = 244;
    /** Big-cannon propellant filter sits immediately left of the projectile filter. */
    public static final int CANNON_PROPELLANT_SLOT_X = CANNON_AMMO_SLOT_X - 22;
    /** Nominal first-page row top; the screen repositions visible rows while paging. */
    public static final int CANNON_ROW_START_Y = 120;
    public static final int CANNON_ROW_HEIGHT = 30;
    public static final int CANNON_SLOT_Y_OFFSET = 7;
    /** Client-side parking coordinate for lower-list slots not on the current page. */
    public static final int HIDDEN_SLOT_COORD = -1000;

    /** Buttons {@code 10..17}: cycle row 0..7 forward through legal bindings. */
    public static final int BUTTON_CYCLE_FORWARD_BASE = 10;
    /** Buttons {@code 20..27}: cycle row 0..7 backward through legal bindings. */
    public static final int BUTTON_CYCLE_BACKWARD_BASE = 20;
    /** Buttons {@code 30..37}: cycle row 0..7 forward through legal aim sources (§14.2). */
    public static final int BUTTON_AIM_FORWARD_BASE = 30;
    /** Buttons {@code 40..47}: cycle row 0..7 backward through legal aim sources. */
    public static final int BUTTON_AIM_BACKWARD_BASE = 40;
    public static final int PREVIOUS_BANK = 50, NEXT_BANK = 51;
    /** Menu data slot index synced server -&gt; client. */
    public static final int DATA_TOTAL_CANNONS = 0;
    public static final int DATA_SLOT_COUNT = 1;

    public enum HandField {
        WEAPON,
        AMMO_MARK
    }

    private final BlockPos proxyPos;
    @Nullable private ComputerPayload computer;
    private final boolean serverSide;
    @Nullable
    private BlockPos leftHand;
    @Nullable
    private BlockPos rightHand;
    private final List<BlockPos> mountedWeapons = new ArrayList<>();
    /** Cannon rows currently shown (at most {@link #MAX_CANNONS}), sorted by mount position. */
    private final List<CannonMountInfo> cannons = new ArrayList<>();
    /** Installed miner rows and their ghost filters, in laser/surface-miner order. */
    private final List<MinerProxyInfo> miners = new ArrayList<>();
    @Nullable
    private WalkerCoreBlockEntity serverCore;
    @Nullable
    private WalkerWeaponState serverState;
    /** Acting server player for refunds from virtual hand slots; null on the client. */
    @Nullable
    private final ServerPlayer serverPlayer;
    private long structureSignature = Long.MIN_VALUE;
    private int layoutScanTicker;
    /** Number of assembled mounts discovered by the server (may exceed {@link #MAX_CANNONS}). */
    private int totalCannons;
    /** Cannon config revision the current list was built from (server side). */
    private long serverConfigSeen = Long.MIN_VALUE;
    private int cannonScanTicker;
    private int minerScanTicker;

    /**
     * Client constructor invoked through the registered menu type.
     */
    public CombatWalkerWeaponProxyMenu(int id, Inventory inv, RegistryFriendlyByteBuf buf) {
        super(ModRegistry.COMBAT_WALKER_WEAPON_PROXY_MENU.get(), id);
        this.proxyPos = BlockPos.of(buf.readLong());
        this.serverSide = false;
        this.serverPlayer = null;
        this.leftHand = WeaponProxyLayoutPayload.readPos(buf);
        this.rightHand = WeaponProxyLayoutPayload.readPos(buf);
        int count = buf.readInt();
        for (int i = 0; i < count; i++) {
            mountedWeapons.add(BlockPos.of(buf.readLong()));
        }
        // Cannon directory appended after the legacy four fields (PLAN 5.4).
        this.cannons.addAll(CannonProxyLayoutPayload.readCannons(buf));
        this.totalCannons = this.cannons.size();
        // Miner directory is appended after the cannon block. Older open
        // buffers produced before miners existed end here and decode as empty.
        if (buf.readableBytes() > 0) {
            this.miners.addAll(MinerProxyLayoutPayload.readMiners(buf));
        }
        if (buf.readableBytes() > 0) {
            applyComputer(ComputerPayload.readSettings(buf, proxyPos, cannons));
        }
        addSlots(inv);
        syncClientMinerFilterStacks();
        registerDataSlots();
    }

    public CombatWalkerWeaponProxyMenu(int id, Inventory inv, BlockPos proxyPos,
                                       @Nullable BlockPos leftHand, @Nullable BlockPos rightHand,
                                       List<BlockPos> mountedWeapons,
                                       WalkerCoreBlockEntity core, WalkerWeaponState state) {
        this(id, inv, proxyPos, leftHand, rightHand, mountedWeapons,
                ArmamentStations.listCannonMounts(core != null && core.getLevel() instanceof ServerLevel level
                        ? level : null, core, state), core, state);
    }

    /**
     * Server-side constructor with an explicit cannon directory (the live
     * catalog result, or a test-supplied projection). Only the first
     * {@link #MAX_CANNONS} entries are displayed; the full size is kept for the
     * "more mounts not shown" hint.
     */
    public CombatWalkerWeaponProxyMenu(int id, Inventory inv, BlockPos proxyPos,
                                       @Nullable BlockPos leftHand, @Nullable BlockPos rightHand,
                                       List<BlockPos> mountedWeapons, List<CannonMountInfo> cannons,
                                       WalkerCoreBlockEntity core, WalkerWeaponState state) {
        this(id, inv, proxyPos, leftHand, rightHand, mountedWeapons, cannons, core, state, null);
    }

    private CombatWalkerWeaponProxyMenu(int id, Inventory inv, BlockPos proxyPos,
                                       @Nullable BlockPos leftHand, @Nullable BlockPos rightHand,
                                       List<BlockPos> mountedWeapons, List<CannonMountInfo> cannons,
                                       @Nullable WalkerCoreBlockEntity core, @Nullable WalkerWeaponState state,
                                       @Nullable ComputerPayload computer) {
        super(ModRegistry.COMBAT_WALKER_WEAPON_PROXY_MENU.get(), id);
        this.proxyPos = proxyPos.immutable();
        this.serverSide = !inv.player.level().isClientSide;
        this.leftHand = leftHand;
        this.rightHand = rightHand;
        this.mountedWeapons.addAll(mountedWeapons);
        Objects.requireNonNull(cannons, "cannons");
        this.totalCannons = cannons.size();
        this.cannons.addAll(limitCannons(cannons));
        this.serverCore = core;
        this.serverState = state;
        this.serverPlayer = inv.player instanceof ServerPlayer player ? player : null;
        if (computer != null) {
            applyComputer(computer);
        } else if (state != null) {
            state.setProxyPos(proxyPos);
        }
        this.structureSignature = core != null ? core.structureSignature : Long.MIN_VALUE;
        this.serverConfigSeen = state != null ? state.cannonConfigRevision() : 0L;
        refreshServerMiners();
        addSlots(inv);
        registerDataSlots();
    }

    private void registerDataSlots() {
        addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return totalCannons;
            }

            @Override
            public void set(int value) {
                totalCannons = Math.max(0, value);
            }
        });
    }

    private void addSlots(Inventory inv) {
        for (int handIndex = 0; handIndex < MAX_HANDS; handIndex++) {
            int rowY = HAND_ROW_START_Y + handIndex * HAND_ROW_HEIGHT + HAND_SLOT_Y_OFFSET;
            addSlot(createHandSlot(handIndex, HandField.WEAPON, WEAPON_SLOT_X, rowY));
            addSlot(createHandSlot(handIndex, HandField.AMMO_MARK, HAND_AMMO_SLOT_X, rowY));
        }
        for (int mountedIndex = 0; mountedIndex < MAX_MOUNTED_WEAPONS; mountedIndex++) {
            int rowY = MOUNTED_ROW_START_Y + mountedIndex * MOUNTED_ROW_HEIGHT + MOUNTED_SLOT_Y_OFFSET;
            addSlot(createMountedSlot(mountedIndex, MOUNTED_AMMO_SLOT_X, rowY));
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inv, 9 + row * 9 + col,
                        PLAYER_SLOT_X + col * 18, PLAYER_MAIN_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inv, col, PLAYER_SLOT_X + col * 18, PLAYER_HOTBAR_Y));
        }
        // Appended ghost cannon filter slots (indices CANNON_SLOT_START..TOTAL_SLOTS-1).
        for (int cannonIndex = 0; cannonIndex < MAX_CANNONS; cannonIndex++) {
            int rowY = CANNON_ROW_START_Y + cannonIndex * CANNON_ROW_HEIGHT + CANNON_SLOT_Y_OFFSET;
            addSlot(createCannonSlot(cannonIndex, CANNON_AMMO_SLOT_X, rowY));
        }
        // Appended ghost big-cannon propellant filter slots.
        for (int cannonIndex = 0; cannonIndex < MAX_CANNONS; cannonIndex++) {
            int rowY = CANNON_ROW_START_Y + cannonIndex * CANNON_ROW_HEIGHT + CANNON_SLOT_Y_OFFSET;
            addSlot(createCannonPropellantSlot(cannonIndex, CANNON_PROPELLANT_SLOT_X, rowY));
        }
        // Appended ghost miner filter slots: 3 for the laser, 9 for the surface miner.
        int minerRow = 0;
        for (WalkerEquipmentSlot slot : WalkerMinerRuntime.MINER_SLOTS) {
            for (int filterIndex = 0; filterIndex < slot.filterSlotCount(); filterIndex++) {
                int x = minerFilterX(slot, filterIndex);
                int y = MINER_ROW_START_Y + minerRow * MINER_ROW_HEIGHT + MINER_SLOT_Y_OFFSET;
                addSlot(createMinerSlot(slot, filterIndex, x, y));
            }
            minerRow++;
        }
    }

    private Slot createHandSlot(int handIndex, HandField field, int x, int y) {
        Container container = serverSide
                ? new HandStateSlotContainer(handIndex, field)
                : new SimpleContainer(1);
        return switch (field) {
            case WEAPON -> new HandWeaponSlot(container, handIndex, x, y);
            case AMMO_MARK -> new HandAmmoMarkSlot(container, handIndex, x, y);
        };
    }

    private Slot createMountedSlot(int mountedIndex, int x, int y) {
        Container container = serverSide
                ? new MountedStateSlotContainer(mountedIndex)
                : new SimpleContainer(1);
        return new MountedAmmoMarkSlot(container, mountedIndex, x, y);
    }

    private Slot createCannonSlot(int cannonIndex, int x, int y) {
        Container container = serverSide
                ? new CannonFilterSlotContainer(cannonIndex, false)
                : new SimpleContainer(1);
        return new CannonAmmoFilterSlot(container, cannonIndex, x, y);
    }

    private Slot createCannonPropellantSlot(int cannonIndex, int x, int y) {
        Container container = serverSide
                ? new CannonFilterSlotContainer(cannonIndex, true)
                : new SimpleContainer(1);
        return new CannonPropellantFilterSlot(container, cannonIndex, x, y);
    }

    private Slot createMinerSlot(WalkerEquipmentSlot slot, int filterIndex, int x, int y) {
        Container container = serverSide
                ? new MinerFilterSlotContainer(slot, filterIndex)
                : new SimpleContainer(1);
        return new MinerFilterSlot(container, slot, filterIndex, x, y);
    }

    public static int minerFilterSlotIndex(WalkerEquipmentSlot slot, int filterIndex) {
        if (slot == WalkerEquipmentSlot.MINING_LASER) {
            return MINING_LASER_SLOT_START + filterIndex;
        }
        if (slot == WalkerEquipmentSlot.SURFACE_MINER) {
            return SURFACE_MINER_SLOT_START + filterIndex;
        }
        throw new IllegalArgumentException("Not a miner slot: " + slot);
    }

    public static int minerFilterX(WalkerEquipmentSlot slot, int filterIndex) {
        return MINER_FILTER_START_X + filterIndex * 18;
    }

    public static void open(ServerLevel level, ServerPlayer player, BlockPos pos) {
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(level, pos);
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            player.displayClientMessage(
                    Component.translatable("message.letitwalk_combat_walkers.weapon_proxy_not_bound"), true);
            return;
        }
        CombatWalkerState combat = access.getCombatWalkerState();
        if (combat == null || combat.isDestroyed()) {
            player.displayClientMessage(
                    Component.translatable("message.letitwalk_combat_walkers.combat_walker_destroyed"), true);
            return;
        }
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (state == null) {
            player.displayClientMessage(
                    Component.translatable("message.letitwalk_combat_walkers.weapon_proxy_not_bound"), true);
            return;
        }
        if (player.isShiftKeyDown() && player.getMainHandItem().isEmpty()) {
            int recovered = WalkerWeaponRefund.recoverDetachedHands(player, level, core, state, pos);
            player.displayClientMessage(Component.translatable(
                    "message.letitwalk_combat_walkers.recovered_hands", recovered), true);
            return;
        }
        WalkerWeaponSystem.syncHands(level, core, state);
        state.setProxyPos(pos);
        List<CannonMountInfo> liveCannons = ArmamentStations.listCannonMounts(level, core, state);
        openDirectory(player, pos, core, state, liveCannons, null);
    }

    public static void openComputer(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        WalkerCoreBlockEntity core = IffService.isCombatWalker(level, pos)
                ? CombatWalkerControllerBlock.findWalkerCore(level, pos) : null;
        WalkerWeaponState state = null;
        if (core instanceof CombatWalkerAccess access && access.isCombatWalker()
                && access.getCombatWalkerState() != null && !access.getCombatWalkerState().isDestroyed()
                && IffService.members(level, pos).equals(IffService.members(level, core.getBlockPos()))) {
            state = access.getOrCreateWeaponState();
            if (state != null) WalkerWeaponSystem.syncHands(level, core, state);
        }
        ComputerPayload page = ComputerPayload.snapshot(level, pos, state != null, 0);
        openDirectory(player, pos, state == null ? null : core, state, page.cannons(), page);
    }

    private static void openDirectory(ServerPlayer player, BlockPos pos, @Nullable WalkerCoreBlockEntity core,
                                      @Nullable WalkerWeaponState state, List<CannonMountInfo> liveCannons,
                                      @Nullable ComputerPayload computer) {
        WalkerWeaponSystem.HandSlots hands = WalkerWeaponSystem.handSlots(core);
        List<BlockPos> mounted = WalkerWeaponSystem.mountedWeapons(core);
        List<CannonMountInfo> shownCannons = limitCannons(liveCannons);
        List<MinerProxyInfo> liveMiners = installedMiners(core, state);
        Component title = Component.translatable(computer == null ? "gui.letitwalk_combat_walkers.title.weapon_proxy"
                : "block.letitwalk_combat_walkers.autonomous_fire_control_computer");
        player.openMenu(new SimpleMenuProvider(
                (id, inv, p) -> new CombatWalkerWeaponProxyMenu(id, inv, pos,
                        hands.left(), hands.right(), mounted, liveCannons, core, state, computer), title),
                buf -> {
                    buf.writeLong(pos.asLong());
                    WeaponProxyLayoutPayload.writePos(buf, hands.left());
                    WeaponProxyLayoutPayload.writePos(buf, hands.right());
                    buf.writeInt(mounted.size());
                    for (BlockPos mountedPos : mounted) {
                        buf.writeLong(mountedPos.asLong());
                    }
                    CannonProxyLayoutPayload.writeCannons(buf, shownCannons);
                    MinerProxyLayoutPayload.writeMiners(buf, liveMiners);
                    if (computer != null) computer.writeSettings(buf);
                });
    }

    @Nullable public ComputerPayload computer() { return computer; }

    public void applyComputer(ComputerPayload next) {
        computer = next;
        applyServerCannonState(next.cannons(), next.total(), 0);
    }

    /** Installed miners and their current ghost filters for one walker. */
    public static List<MinerProxyInfo> installedMiners(@Nullable WalkerCoreBlockEntity core,
                                                       @Nullable WalkerWeaponState state) {
        if (core == null || state == null) {
            return List.of();
        }
        WalkerEquipmentRules.Snapshot snapshot = WalkerEquipmentRules.resolve(core);
        List<MinerProxyInfo> result = new ArrayList<>(MAX_MINERS);
        for (WalkerEquipmentSlot slot : WalkerMinerRuntime.MINER_SLOTS) {
            if (snapshot.has(slot) && result.size() < MAX_MINERS) {
                result.add(MinerProxyInfo.fromState(state, slot));
            }
        }
        return List.copyOf(result);
    }

    private List<MinerProxyInfo> buildServerMiners() {
        if (serverSide) {
            return installedMiners(serverCore, serverState);
        }
        return List.copyOf(miners);
    }

    /** Rebuilds the server menu's visible miner list; true when it changed. */
    private boolean refreshServerMiners() {
        if (!serverSide) {
            return false;
        }
        List<MinerProxyInfo> fresh = buildServerMiners();
        if (fresh.equals(miners)) {
            return false;
        }
        applyMinerLayout(fresh);
        return true;
    }

    /**
     * Refreshes open weapon proxy menus: keeps the walker binding alive,
     * resolves mech-left/right hands and mounted weapons, and pushes layout
     * changes to the client.
     */
    public static void tickOpenMenus(ServerTickEvent.Post event) {
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            if (!(player.containerMenu instanceof CombatWalkerWeaponProxyMenu menu)) {
                continue;
            }
            if (!menu.stillValid(player)) {
                player.closeContainer();
                continue;
            }
            ServerLevel level = player.serverLevel();
            if (menu.computer != null) {
                if (menu.cannonScanTicker++ % 20 == 0) {
                    menu.computer.refresh(player, menu, menu.computer.bank());
                }
                if (!menu.computer.walker()) continue;
            }
            WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(level, menu.proxyPos);
            if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
                player.closeContainer();
                continue;
            }
            CombatWalkerState combat = access.getCombatWalkerState();
            if (combat == null || combat.isDestroyed()) {
                player.closeContainer();
                continue;
            }
            // Do not redirect an open menu's cached slots to a replacement walker.
            WalkerWeaponState state = access.getWeaponState();
            if (core != menu.serverCore || state == null || state != menu.serverState) {
                player.closeContainer();
                continue;
            }
            WalkerWeaponSystem.HandSlots hands = WalkerWeaponSystem.handSlots(core);
            List<BlockPos> mounted = menu.mountedWeapons;
            if (core.structureSignature != menu.structureSignature || menu.layoutScanTicker++ % 20 == 0) {
                menu.structureSignature = core.structureSignature;
                mounted = WalkerWeaponSystem.mountedWeapons(core);
            }
            if (menu.updateLayout(hands.left(), hands.right(), mounted)) {
                WalkerWeaponSystem.syncHands(level, core, state);
                PacketDistributor.sendToPlayer(player, new WeaponProxyLayoutPayload(
                        menu.proxyPos, menu.leftHand, menu.rightHand, List.copyOf(menu.mountedWeapons)));
            }
            // Cannon directory / configuration: rebuild when the weapon state
            // revision moved or every 20 ticks, and push the fresh list to every
            // open menu of the same proxy when anything changed.
            long cannonRevision = state.cannonConfigRevision();
            if (menu.computer == null && (cannonRevision != menu.serverConfigSeen || menu.cannonScanTicker++ % 20 == 0)) {
                List<CannonMountInfo> fresh = ArmamentStations.listCannonMounts(level, core, state);
                List<CannonMountInfo> shown = limitCannons(fresh);
                if (!shown.equals(menu.cannons) || fresh.size() != menu.totalCannons) {
                    publishCannonLayout(level, state, menu.proxyPos, shown, fresh.size(), menu);
                } else {
                    menu.serverConfigSeen = cannonRevision;
                }
            }
            // Installed miners / ghost filters: rebuild when the set changes
            // (or on the periodic safety refresh) and push to every viewer.
            if (menu.minerScanTicker++ % 20 == 0) {
                List<MinerProxyInfo> freshMiners = installedMiners(core, state);
                if (!freshMiners.equals(menu.miners)) {
                    publishMinerLayout(level, state, menu.proxyPos, freshMiners, menu);
                }
            }
        }
    }

    /**
     * Sends the current miner rows/filters to every open menu bound to this
     * proxy and state. The origin menu is updated first so server-side slot
     * activity immediately reflects an installation, removal or filter edit.
     */
    public static void publishMinerLayout(ServerLevel level, WalkerWeaponState state, BlockPos proxyPos,
                                          List<MinerProxyInfo> rows,
                                          @Nullable CombatWalkerWeaponProxyMenu origin) {
        List<MinerProxyInfo> shown = rows.size() <= MAX_MINERS
                ? List.copyOf(rows) : List.copyOf(rows.subList(0, MAX_MINERS));
        if (origin != null) {
            origin.applyMinerLayout(shown);
        }
        MinerProxyLayoutPayload payload = null;
        for (ServerPlayer viewer : level.players()) {
            if (viewer != null && viewer.containerMenu instanceof CombatWalkerWeaponProxyMenu menu
                    && menu.proxyPos.equals(proxyPos) && menu.serverState == state
                    && menu.serverCore != null && menu.serverCore.getLevel() == viewer.level()) {
                menu.applyMinerLayout(shown);
                if (payload == null) {
                    payload = new MinerProxyLayoutPayload(proxyPos, shown);
                }
                PacketDistributor.sendToPlayer(viewer, payload);
            }
        }
    }

    /**
     * Client-side payload application by {@link MinerProxyLayoutPayload}.
     *
     * @return whether the payload belonged to the currently open proxy menu
     */
    public static boolean acceptMinerLayout(@Nullable Player viewer, BlockPos proxyPos,
                                            List<MinerProxyInfo> updated) {
        if (viewer != null && viewer.containerMenu instanceof CombatWalkerWeaponProxyMenu menu
                && menu.proxyPos.equals(proxyPos)) {
            menu.applyMinerLayout(updated);
            return true;
        }
        return false;
    }

    private void applyMinerLayout(List<MinerProxyInfo> updated) {
        Objects.requireNonNull(updated, "updated");
        miners.clear();
        for (MinerProxyInfo info : updated) {
            if (info != null && miners.size() < MAX_MINERS) {
                miners.add(info);
            }
        }
        if (!serverSide) {
            // Keep ghost slot containers in sync for secondary viewers, which
            // receive this payload instead of the origin's broadcastChanges().
            syncClientMinerFilterStacks();
        }
    }

    private void syncClientMinerFilterStacks() {
        if (serverSide) {
            return;
        }
        for (WalkerEquipmentSlot slot : WalkerMinerRuntime.MINER_SLOTS) {
            MinerProxyInfo info = minerFor(slot);
            for (int i = 0; i < slot.filterSlotCount(); i++) {
                int slotIndex = minerFilterSlotIndex(slot, i);
                if (slotIndex >= 0 && slotIndex < slots.size()
                        && slots.get(slotIndex).container instanceof SimpleContainer container) {
                    container.setItem(0, info == null ? ItemStack.EMPTY : info.filters().get(i));
                }
            }
        }
    }

    /**
     * Sends a layout update to every player currently viewing a proxy menu of
     * {@code proxyPos}. {@code rows} is the display list (at most
     * {@link #MAX_CANNONS}); {@code totalCannons} is the full number of
     * discovered mounts, including those not shown.
     */
    public static void publishCannonLayout(ServerLevel level, WalkerWeaponState state, BlockPos proxyPos,
                                           List<CannonMountInfo> rows, int totalCannons,
                                           @Nullable CombatWalkerWeaponProxyMenu origin) {
        broadcastCannonLayout(level.players(), state, proxyPos, rows, totalCannons,
                origin,
                (viewer, payload) -> PacketDistributor.sendToPlayer(viewer, payload));
    }

    /**
     * Fan-out core of {@link #publishCannonLayout}: every viewer whose open
     * menu is bound to this exact state, dimension and {@code proxyPos} gets
     * its cached cannon list replaced by the published one and receives the payload; viewers of another proxy (or
     * with another menu open) are untouched. The origin menu is always updated
     * so server-side button handling starts from the newest effective binding.
     * Generic over the viewer type so the fan-out can be exercised without a
     * network connection.
     */
    public static <P extends Player> void broadcastCannonLayout(Iterable<P> viewers, WalkerWeaponState state,
                                                                BlockPos proxyPos, List<CannonMountInfo> rows,
                                                                int totalCannons,
                                                                @Nullable CombatWalkerWeaponProxyMenu origin,
                                                                BiConsumer<P, CannonProxyLayoutPayload> delivery) {
        List<CannonMountInfo> shown = limitCannons(rows);
        int total = Math.max(totalCannons, shown.size());
        long revision = state.cannonConfigRevision();
        if (origin != null) {
            origin.applyServerCannonState(shown, total, revision);
        }
        CannonProxyLayoutPayload payload = null;
        for (P viewer : viewers) {
            if (viewer != null && viewer.containerMenu instanceof CombatWalkerWeaponProxyMenu menu
                    && menu.proxyPos().equals(proxyPos)
                    && menu.serverState == state
                    && menu.serverCore != null
                    && menu.serverCore.getLevel() == viewer.level()) {
                menu.applyServerCannonState(shown, total, revision);
                if (payload == null) {
                    payload = new CannonProxyLayoutPayload(proxyPos, shown);
                }
                delivery.accept(viewer, payload);
            }
        }
    }

    /**
     * Client-side payload application used by {@code CannonProxyLayoutPayload}:
     * only the menu currently open for the payload's proxy accepts the list.
     *
     * @return whether the list was applied
     */
    public static boolean acceptCannonLayout(@Nullable Player viewer, BlockPos layoutProxyPos,
                                             List<CannonMountInfo> updated) {
        if (viewer != null && viewer.containerMenu instanceof CombatWalkerWeaponProxyMenu menu
                && menu.proxyPos().equals(layoutProxyPos)) {
            menu.applyCannonLayout(updated);
            return true;
        }
        return false;
    }

    private static List<CannonMountInfo> limitCannons(List<CannonMountInfo> list) {
        int count = Math.min(list.size(), MAX_CANNONS);
        return List.copyOf(list.subList(0, count));
    }

    private void applyServerCannonState(List<CannonMountInfo> shown, int total, long revision) {
        cannons.clear();
        cannons.addAll(shown);
        totalCannons = Math.max(total, shown.size());
        serverConfigSeen = revision;
    }

    public BlockPos proxyPos() {
        return proxyPos;
    }

    public int handCount() {
        return MAX_HANDS;
    }

    @Nullable
    public BlockPos handAt(int index) {
        return index == WalkerWeaponSystem.HAND_LEFT ? leftHand
                : index == WalkerWeaponSystem.HAND_RIGHT ? rightHand : null;
    }

    public boolean isActiveHand(int index) {
        return handAt(index) != null;
    }

    public int mountedCount() {
        return Math.min(mountedWeapons.size(), MAX_MOUNTED_WEAPONS);
    }

    @Nullable
    public BlockPos mountedAt(int index) {
        return index >= 0 && index < mountedWeapons.size() ? mountedWeapons.get(index) : null;
    }

    public boolean updateLayout(@Nullable BlockPos left, @Nullable BlockPos right, List<BlockPos> mounted) {
        boolean leftSame = leftHand == null ? left == null : leftHand.equals(left);
        boolean rightSame = rightHand == null ? right == null : rightHand.equals(right);
        if (leftSame && rightSame && mountedWeapons.equals(mounted)) {
            return false;
        }
        leftHand = left;
        rightHand = right;
        mountedWeapons.clear();
        mountedWeapons.addAll(mounted);
        return true;
    }

    /**
     * Client-side layout update from {@link WeaponProxyLayoutPayload}.
     */
    public void applyLayout(@Nullable BlockPos left, @Nullable BlockPos right, List<BlockPos> mounted) {
        leftHand = left;
        rightHand = right;
        mountedWeapons.clear();
        mountedWeapons.addAll(mounted);
    }

    /**
     * Client-only viewport placement for the single scrollable list that holds
     * hands, mounted weapons and cannon mounts. Vanilla {@code Slot.x}/{@code
     * Slot.y} are final, so the client menu swaps slot objects for equivalents
     * carrying the new coordinates. Each replacement reuses the original
     * slot's container and absolute index, and a slot is only rebuilt when its
     * position actually changes. Server-side menus keep their construction
     * geometry and are untouched.
     *
     * <p>All visible ammo filter slots (hands, mounted weapons and cannons)
     * share one right-hand column; hand weapon slots stay in the left column.</p>
     *
     * @param handWeaponYs desired y for each hand weapon slot, or
     *                     {@link #HIDDEN_SLOT_COORD} when it is off-page
     * @param handFilterYs desired y for each hand ammo filter slot, or
     *                     {@link #HIDDEN_SLOT_COORD} when it is off-page
     * @param mountedSlotYs desired y for each mounted filter slot, or
     *                      {@link #HIDDEN_SLOT_COORD} when it is off-page
     * @param cannonSlotYs  desired y for each cannon projectile filter slot, or
     *                      {@link #HIDDEN_SLOT_COORD} when it is off-page
     * @param cannonPropellantSlotYs desired y for each big-cannon propellant
     *                               filter slot, or {@link #HIDDEN_SLOT_COORD}
     */
    public void layoutClientSlots(int[] handWeaponYs, int[] handFilterYs,
                                  int[] mountedSlotYs, int[] cannonSlotYs,
                                  int[] cannonPropellantSlotYs) {
        int[] hiddenMinerYs = new int[MINER_FILTER_COUNT];
        Arrays.fill(hiddenMinerYs, HIDDEN_SLOT_COORD);
        layoutClientSlots(handWeaponYs, handFilterYs, mountedSlotYs, cannonSlotYs,
                cannonPropellantSlotYs, hiddenMinerYs);
    }

    /**
     * Full layout entry including the appended miner filter ghosts. The
     * seven-parameter overload keeps older callers/tests source-compatible by
     * parking every miner slot at {@link #HIDDEN_SLOT_COORD}.
     *
     * @param minerFilterYs desired y for each miner filter slot in
     *                      {@link #MINER_FILTER_SLOT_START} order, or
     *                      {@link #HIDDEN_SLOT_COORD} when it is off-page
     */
    public void layoutClientSlots(int[] handWeaponYs, int[] handFilterYs,
                                  int[] mountedSlotYs, int[] cannonSlotYs,
                                  int[] cannonPropellantSlotYs, int[] minerFilterYs) {
        if (serverSide) {
            return;
        }
        Objects.requireNonNull(handWeaponYs, "handWeaponYs");
        Objects.requireNonNull(handFilterYs, "handFilterYs");
        Objects.requireNonNull(mountedSlotYs, "mountedSlotYs");
        Objects.requireNonNull(cannonSlotYs, "cannonSlotYs");
        Objects.requireNonNull(cannonPropellantSlotYs, "cannonPropellantSlotYs");
        Objects.requireNonNull(minerFilterYs, "minerFilterYs");
        if (handWeaponYs.length != MAX_HANDS || handFilterYs.length != MAX_HANDS
                || mountedSlotYs.length != MAX_MOUNTED_WEAPONS || cannonSlotYs.length != MAX_CANNONS
                || cannonPropellantSlotYs.length != MAX_CANNONS
                || minerFilterYs.length != MINER_FILTER_COUNT) {
            throw new IllegalArgumentException("unified-list layout length mismatch");
        }
        for (int i = 0; i < MAX_HANDS; i++) {
            int weaponIndex = i * SLOTS_PER_HAND;
            relocateHandSlot(weaponIndex, i, HandField.WEAPON, handWeaponYs[i]);
            relocateHandSlot(weaponIndex + 1, i, HandField.AMMO_MARK, handFilterYs[i]);
        }
        for (int i = 0; i < MAX_MOUNTED_WEAPONS; i++) {
            int slotIndex = MOUNTED_SLOT_START + i;
            int y = mountedSlotYs[i];
            int x = y < 0 ? HIDDEN_SLOT_COORD : CANNON_AMMO_SLOT_X;
            Slot current = this.slots.get(slotIndex);
            if (current.x == x && current.y == y) {
                continue;
            }
            MountedAmmoMarkSlot replacement = new MountedAmmoMarkSlot(current.container, i, x, y);
            replacement.index = current.index;
            this.slots.set(slotIndex, replacement);
        }
        for (int i = 0; i < MAX_CANNONS; i++) {
            int slotIndex = CANNON_SLOT_START + i;
            int y = cannonSlotYs[i];
            int x = y < 0 ? HIDDEN_SLOT_COORD : CANNON_AMMO_SLOT_X;
            Slot current = this.slots.get(slotIndex);
            if (current.x == x && current.y == y) {
                continue;
            }
            CannonAmmoFilterSlot replacement = new CannonAmmoFilterSlot(current.container, i, x, y);
            replacement.index = current.index;
            this.slots.set(slotIndex, replacement);
        }
        for (int i = 0; i < MAX_CANNONS; i++) {
            int slotIndex = CANNON_PROPELLANT_SLOT_START + i;
            int y = cannonPropellantSlotYs[i];
            int x = y < 0 ? HIDDEN_SLOT_COORD : CANNON_PROPELLANT_SLOT_X;
            Slot current = this.slots.get(slotIndex);
            if (current.x == x && current.y == y) {
                continue;
            }
            CannonPropellantFilterSlot replacement = new CannonPropellantFilterSlot(current.container, i, x, y);
            replacement.index = current.index;
            this.slots.set(slotIndex, replacement);
        }
        for (WalkerEquipmentSlot minerSlot : WalkerMinerRuntime.MINER_SLOTS) {
            for (int filterIndex = 0; filterIndex < minerSlot.filterSlotCount(); filterIndex++) {
                int global = minerFilterSlotIndex(minerSlot, filterIndex);
                int arrayIndex = global - MINER_FILTER_SLOT_START;
                int y = minerFilterYs[arrayIndex];
                int x = y < 0 ? HIDDEN_SLOT_COORD : minerFilterX(minerSlot, filterIndex);
                Slot current = this.slots.get(global);
                if (current.x == x && current.y == y) {
                    continue;
                }
                MinerFilterSlot replacement = new MinerFilterSlot(current.container, minerSlot,
                        filterIndex, x, y);
                replacement.index = current.index;
                this.slots.set(global, replacement);
            }
        }
    }

    private void relocateHandSlot(int slotIndex, int handIndex, HandField field, int y) {
        int x = y < 0 ? HIDDEN_SLOT_COORD
                : field == HandField.WEAPON ? WEAPON_SLOT_X : CANNON_AMMO_SLOT_X;
        Slot current = this.slots.get(slotIndex);
        if (current.x == x && current.y == y) {
            return;
        }
        Slot replacement = switch (field) {
            case WEAPON -> new HandWeaponSlot(current.container, handIndex, x, y);
            case AMMO_MARK -> new HandAmmoMarkSlot(current.container, handIndex, x, y);
        };
        replacement.index = current.index;
        this.slots.set(slotIndex, replacement);
    }

    /** Number of cannon rows currently displayed (at most {@link #MAX_CANNONS}). */
    public int cannonCount() {
        return cannons.size();
    }

    /** Number of assembled cannon mounts discovered by the server (may exceed {@link #MAX_CANNONS}). */
    public int totalCannonCount() {
        return Math.max(totalCannons, cannons.size());
    }

    /** Number of discovered mounts that did not fit into the eight displayed rows. */
    public int hiddenCannonCount() {
        return Math.max(0, totalCannonCount() - cannonCount());
    }

    /** Immutable snapshot of the displayed cannon rows. */
    public List<CannonMountInfo> cannons() {
        return List.copyOf(cannons);
    }

    @Nullable
    public CannonMountInfo cannonAt(int index) {
        return index >= 0 && index < cannons.size() ? cannons.get(index) : null;
    }

    public int minerCount() {
        return miners.size();
    }

    @Nullable
    public MinerProxyInfo minerAt(int index) {
        return index >= 0 && index < miners.size() ? miners.get(index) : null;
    }

    @Nullable
    public MinerProxyInfo minerFor(WalkerEquipmentSlot slot) {
        for (MinerProxyInfo info : miners) {
            if (info.slot() == slot) {
                return info;
            }
        }
        return null;
    }

    public boolean hasMiner(WalkerEquipmentSlot slot) {
        return minerFor(slot) != null;
    }

    /**
     * Client-side cannon list update from {@link CannonProxyLayoutPayload}.
     * Fewer than {@link #MAX_CANNONS} rows prove the total; an exactly full list
     * keeps the total synced through the menu data slot.
     */
    public void applyCannonLayout(List<CannonMountInfo> updated) {
        Objects.requireNonNull(updated, "updated");
        cannons.clear();
        cannons.addAll(limitCannons(updated));
        if (cannons.size() < MAX_CANNONS) {
            totalCannons = cannons.size();
        }
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        Slot slot = slotId >= 0 && slotId < this.slots.size() ? this.slots.get(slotId) : null;
        // Slots for missing hands/weapons or empty rows never accept clicks,
        // even if a client skips the screen and targets their index directly.
        if (slot != null && !slot.isActive()) {
            return;
        }
        if (slot instanceof MinerFilterSlot filterSlot) {
            if (clickType == ClickType.PICKUP && !player.level().isClientSide && serverState != null
                    && serverCore != null && player.level() instanceof ServerLevel level) {
                WalkerEquipmentSlot minerSlot = filterSlot.minerSlot;
                if (hasMiner(minerSlot)) {
                    ItemStack carried = getCarried();
                    ItemStack next = button == 1 || carried.isEmpty()
                            ? ItemStack.EMPTY : carried.copyWithCount(1);
                    if (serverState.setMinerFilter(minerSlot, filterSlot.filterIndex, next)) {
                        serverCore.setChanged();
                        broadcastChanges();
                        publishMinerLayout(level, serverState, proxyPos,
                                installedMiners(serverCore, serverState), this);
                    }
                }
            }
            return;
        }
        if (computer != null && (slot instanceof CannonPropellantFilterSlot || slot instanceof CannonAmmoFilterSlot)) {
            if (clickType == ClickType.PICKUP && player instanceof ServerPlayer server) {
                ItemStack item = button == 1 ? ItemStack.EMPTY : getCarried();
                if (slot instanceof CannonPropellantFilterSlot propellant) {
                    computer.edit(server, this, propellant.cannonIndex, ComputerPayload.Action.PROPELLANT, item);
                } else {
                    computer.edit(server, this, ((CannonAmmoFilterSlot) slot).cannonIndex, ComputerPayload.Action.AMMO, item);
                }
            }
            return;
        }
        if (slot instanceof CannonPropellantFilterSlot propellantSlot) {
            if (clickType == ClickType.PICKUP && !player.level().isClientSide && serverState != null
                    && player.level() instanceof ServerLevel level) {
                CannonMountInfo info = cannonAt(propellantSlot.cannonIndex);
                if (info != null && info.family() == CannonMountInfo.Family.BIG_CANNON) {
                    // Ghost propellant filter: the cursor is only read, never consumed.
                    ItemStack carried = getCarried();
                    ItemStack next = button == 1 || carried.isEmpty()
                            ? ItemStack.EMPTY : carried.copyWithCount(1);
                    if (next.isEmpty() || ArmamentStations.isValidCannonPropellant(info, next)) {
                        if (serverState.setCannonPropellantFilter(info.mountPos(), next)) {
                            if (serverCore != null) {
                                serverCore.setChanged();
                            }
                            broadcastChanges();
                            List<CannonMountInfo> updated = new ArrayList<>(cannons);
                            updated.set(propellantSlot.cannonIndex, info.withPropellantFilter(next));
                            publishCannonLayout(level, serverState, proxyPos, updated, totalCannonCount(), this);
                        }
                    }
                }
            }
            return;
        }
        if (slot instanceof CannonAmmoFilterSlot filterSlot) {
            if (clickType == ClickType.PICKUP && !player.level().isClientSide && serverState != null
                    && player.level() instanceof ServerLevel level) {
                CannonMountInfo info = cannonAt(filterSlot.cannonIndex);
                if (info != null) {
                    // Ghost filter: the carried stack is only read, never taken or consumed.
                    ItemStack carried = getCarried();
                    ItemStack next = button == 1 || carried.isEmpty()
                            ? ItemStack.EMPTY : carried.copyWithCount(1);
                    if (next.isEmpty() || ArmamentStations.isValidCannonAmmo(info, next)) {
                        if (serverState.setCannonAmmoFilter(info.mountPos(), next)) {
                            if (serverCore != null) {
                                serverCore.setChanged();
                            }
                            broadcastChanges();
                            List<CannonMountInfo> updated = new ArrayList<>(cannons);
                            updated.set(filterSlot.cannonIndex, info.withFilter(next));
                            publishCannonLayout(level, serverState, proxyPos, updated, totalCannonCount(), this);
                        }
                    }
                }
            }
            return;
        }
        if (slot instanceof HandAmmoMarkSlot handMark) {
            if (clickType == ClickType.PICKUP && !player.level().isClientSide && serverState != null) {
                BlockPos hand = handAt(handMark.handIndex);
                if (hand != null) {
                    ItemStack weapon = serverState.weapon(hand);
                    // An ammo mark can only be set while a hand weapon is gripped.
                    if (!weapon.isEmpty()) {
                        ItemStack carried = getCarried();
                        ItemStack next = button == 1 || carried.isEmpty()
                                ? ItemStack.EMPTY : carried.copyWithCount(1);
                        if (next.isEmpty() || WalkerWeaponRules.isCompatibleAmmo(weapon, next)) {
                            WalkerWeaponState.HandMutation change = serverState.replaceAmmoFilter(hand, next);
                            if (change.changed()) {
                                returnHandAmmo(change);
                                if (serverCore != null) {
                                    serverCore.setChanged();
                                }
                                broadcastChanges();
                            }
                        }
                    }
                }
            }
            return;
        }
        if (slot instanceof MountedAmmoMarkSlot mountedMark) {
            if (clickType == ClickType.PICKUP && !player.level().isClientSide && serverState != null) {
                BlockPos mountedPos = mountedAt(mountedMark.mountedIndex);
                if (mountedPos != null) {
                    ItemStack carried = getCarried();
                    ItemStack next = button == 1 || carried.isEmpty()
                            ? ItemStack.EMPTY : carried.copyWithCount(1);
                    if (serverState.setMountedAmmoFilter(mountedPos, next)) {
                        if (serverCore != null) {
                            serverCore.setChanged();
                        }
                        broadcastChanges();
                    }
                }
            }
            return;
        }
        super.clicked(slotId, button, clickType, player);
    }

    /**
     * Menu buttons (vanilla {@code ServerboundContainerButtonClickPacket}):
     * <ul>
     *     <li>{@code 10..17}: cycle cannon row {@code id - 10} forward through the
     *     family's legal {@link FireAssignment}s;</li>
     *     <li>{@code 20..27}: cycle cannon row {@code id - 20} backward;</li>
     *     <li>{@code 30..37}/{@code 40..47}: cycle cannon row {@code id - 30} /
     *     {@code id - 40} forward/backward through the family's legal
     *     {@link AimSource}s (aim-source axis).</li>
     * </ul>
     * Cycling starts from the row's effective legal binding, saves the next
     * binding on the walker, bumps the cannon config revision (so the armament
     * coordinator rebuilds mounted stations next tick) and broadcasts the new
     * layout to every open menu of the same proxy. Unknown ids, empty rows or a
     * client-side call return {@code false} without side effects.
     */
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (computer != null) {
            if (!(player instanceof ServerPlayer server) || !stillValid(player)
                    || (id != NEXT_BANK && id != PREVIOUS_BANK)) return false;
            computer.refresh(server, this, computer.bank() + (id == NEXT_BANK ? 1 : -1));
            return true;
        }
        boolean forward;
        int index;
        boolean aimSourceAxis = false;
        if (id >= BUTTON_CYCLE_FORWARD_BASE && id < BUTTON_CYCLE_FORWARD_BASE + MAX_CANNONS) {
            index = id - BUTTON_CYCLE_FORWARD_BASE;
            forward = true;
        } else if (id >= BUTTON_CYCLE_BACKWARD_BASE && id < BUTTON_CYCLE_BACKWARD_BASE + MAX_CANNONS) {
            index = id - BUTTON_CYCLE_BACKWARD_BASE;
            forward = false;
        } else if (id >= BUTTON_AIM_FORWARD_BASE && id < BUTTON_AIM_FORWARD_BASE + MAX_CANNONS) {
            index = id - BUTTON_AIM_FORWARD_BASE;
            forward = true;
            aimSourceAxis = true;
        } else if (id >= BUTTON_AIM_BACKWARD_BASE && id < BUTTON_AIM_BACKWARD_BASE + MAX_CANNONS) {
            index = id - BUTTON_AIM_BACKWARD_BASE;
            forward = false;
            aimSourceAxis = true;
        } else {
            return false;
        }
        if (serverState == null || serverCore == null || player.level().isClientSide
                || !(player.level() instanceof ServerLevel level)) {
            return false;
        }
        CannonMountInfo info = cannonAt(index);
        if (info == null) {
            return false;
        }
        if (aimSourceAxis) {
            if (info.fixedMount()) {
                return false;
            }
            AimSource next = ArmamentStations.cycleCannonAimSource(info, forward);
            if (next == info.aimSource()) {
                // Single-option family (big cannon): no-op, never writes the state.
                return true;
            }
            if (!serverState.setCannonAimSource(info.mountPos(), next)) {
                return true;
            }
            serverCore.setChanged();
            broadcastChanges();
            List<CannonMountInfo> updated = new ArrayList<>(cannons);
            updated.set(index, info.withAimSource(next));
            publishCannonLayout(level, serverState, proxyPos, updated, totalCannonCount(), this);
            return true;
        }
        FireAssignment next = ArmamentStations.cycleCannonAssignment(info, forward);
        if (!serverState.setCannonAssignment(info.mountPos(), next)) {
            return true;
        }
        serverCore.setChanged();
        broadcastChanges();
        List<CannonMountInfo> updated = new ArrayList<>(cannons);
        updated.set(index, info.withAssignment(next));
        publishCannonLayout(level, serverState, proxyPos, updated, totalCannonCount(), this);
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        // Cannon filter slots are ghosts appended after the player inventory;
        // they never participate in shift-click moves.
        if (index < 0 || index >= this.slots.size() || index >= CANNON_SLOT_START) {
            return ItemStack.EMPTY;
        }
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < PLAYER_SLOT_START) {
            if (!(slot instanceof HandWeaponSlot)) {
                return ItemStack.EMPTY;
            }
            if (!moveItemStackTo(stack, PLAYER_SLOT_START, PLAYER_SLOT_START + 36, true)) {
                return ItemStack.EMPTY;
            }
        } else {
            boolean moved = false;
            // The unified page always exposes the hand weapon slots.
            if (WalkerWeaponRules.isFirearm(stack)) {
                for (int i = 0; i < MAX_HANDS; i++) {
                    int weaponSlotIndex = i * SLOTS_PER_HAND;
                    Slot weaponSlot = this.slots.get(weaponSlotIndex);
                    if (isActiveHand(i) && !weaponSlot.hasItem() && weaponSlot.mayPlace(stack)) {
                        if (moveItemStackTo(stack, weaponSlotIndex, weaponSlotIndex + 1, false)) {
                            moved = true;
                            break;
                        }
                    }
                }
            }
            if (!moved) {
                if (index < PLAYER_SLOT_START + 27) {
                    if (!moveItemStackTo(stack, PLAYER_SLOT_START + 27, PLAYER_SLOT_START + 36, false)) {
                        return ItemStack.EMPTY;
                    }
                } else if (!moveItemStackTo(stack, PLAYER_SLOT_START, PLAYER_SLOT_START + 27, false)) {
                    return ItemStack.EMPTY;
                }
            }
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        if (stack.getCount() == copy.getCount()) {
            return ItemStack.EMPTY;
        }
        slot.onTake(player, stack);
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        if (computer != null) {
            if (!serverSide) return true;
            if (!(player instanceof ServerPlayer server) || !ComputerPayload.canEdit(server, proxyPos)) return false;
            if (!computer.walker()) return true;
            return serverCore != null && !serverCore.isRemoved() && serverCore.getLevel() == server.serverLevel()
                    && serverCore instanceof CombatWalkerAccess access && access.getWeaponState() == serverState
                    && IffService.isCombatWalker(server.serverLevel(), proxyPos)
                    && IffService.members(server.serverLevel(), proxyPos)
                    .equals(IffService.members(server.serverLevel(), serverCore.getBlockPos()));
        }
        if (serverSide && (serverCore == null || serverCore.isRemoved() || serverCore.getLevel() != player.level()
                || !(serverCore instanceof CombatWalkerAccess access) || access.getWeaponState() != serverState)) {
            return false;
        }
        return player.level().hasChunkAt(proxyPos)
                && player.level().getBlockEntity(proxyPos) instanceof CombatWalkerWeaponProxyBlockEntity
                && Sable.HELPER.distanceSquaredWithSubLevels(player.level(), player.position(),
                Vec3.atCenterOf(proxyPos)) <= 4096.0;
    }

    private boolean hasHandWeapon(int handIndex) {
        BlockPos hand = handAt(handIndex);
        if (hand == null) {
            return false;
        }
        if (serverState != null) {
            return !serverState.weapon(hand).isEmpty();
        }
        int weaponSlotIndex = handIndex * SLOTS_PER_HAND;
        if (weaponSlotIndex >= 0 && weaponSlotIndex < this.slots.size()) {
            return this.slots.get(weaponSlotIndex).hasItem();
        }
        return false;
    }

    private class HandWeaponSlot extends Slot {
        private final int handIndex;

        private HandWeaponSlot(Container container, int handIndex, int x, int y) {
            super(container, 0, x, y);
            this.handIndex = handIndex;
        }

        @Override
        public boolean isActive() {
            return isActiveHand(handIndex);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return isActiveHand(handIndex) && WalkerWeaponRules.isFirearm(stack);
        }

        @Override
        public boolean mayPickup(Player player) {
            return isActiveHand(handIndex);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    private class HandAmmoMarkSlot extends Slot {
        private final int handIndex;

        private HandAmmoMarkSlot(Container container, int handIndex, int x, int y) {
            super(container, 0, x, y);
            this.handIndex = handIndex;
        }

        @Override
        public boolean isActive() {
            return isActiveHand(handIndex) && hasHandWeapon(handIndex);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    private class MountedAmmoMarkSlot extends Slot {
        private final int mountedIndex;

        private MountedAmmoMarkSlot(Container container, int mountedIndex, int x, int y) {
            super(container, 0, x, y);
            this.mountedIndex = mountedIndex;
        }

        @Override
        public boolean isActive() {
            return mountedAt(mountedIndex) != null;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    /**
     * Ghost cannon ammo filter slot (appended, indices
     * {@link #CANNON_SLOT_START}..{@link #TOTAL_SLOTS}-1). Only active on the
     * corresponding row exists. It can never be placed into or picked from;
     * clicks are handled by the menu's {@code clicked} override which only
     * reads the carried cursor stack.
     */
    private class CannonAmmoFilterSlot extends Slot {
        private final int cannonIndex;

        private CannonAmmoFilterSlot(Container container, int cannonIndex, int x, int y) {
            super(container, 0, x, y);
            this.cannonIndex = cannonIndex;
        }

        @Override
        public boolean isActive() {
            return cannonAt(cannonIndex) != null;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    /**
     * Ghost big-cannon propellant filter slot (appended after all projectile
     * filter slots). Active only while its row exists and is a big cannon;
     * clicks only read the carried stack and are validated by the menu.
     */
    private class CannonPropellantFilterSlot extends Slot {
        private final int cannonIndex;

        private CannonPropellantFilterSlot(Container container, int cannonIndex, int x, int y) {
            super(container, 0, x, y);
            this.cannonIndex = cannonIndex;
        }

        @Override
        public boolean isActive() {
            CannonMountInfo info = cannonAt(cannonIndex);
            return info != null && info.family() == CannonMountInfo.Family.BIG_CANNON;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    /**
     * Ghost miner filter slot appended after all cannon ghosts. Active only
     * while its miner block is installed on the walker; clicks are handled by
     * the menu's {@code clicked} override which only reads the carried stack.
     */
    private class MinerFilterSlot extends Slot {
        private final WalkerEquipmentSlot minerSlot;
        private final int filterIndex;

        private MinerFilterSlot(Container container, WalkerEquipmentSlot minerSlot,
                                int filterIndex, int x, int y) {
            super(container, 0, x, y);
            this.minerSlot = minerSlot;
            this.filterIndex = filterIndex;
        }

        @Override
        public boolean isActive() {
            return hasMiner(minerSlot);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    /**
     * Server-side read-only view of one miner ghost filter. Mutations only go
     * through the validated {@code clicked} path.
     */
    private class MinerFilterSlotContainer implements Container {
        private final WalkerEquipmentSlot minerSlot;
        private final int filterIndex;

        private MinerFilterSlotContainer(WalkerEquipmentSlot minerSlot, int filterIndex) {
            this.minerSlot = minerSlot;
            this.filterIndex = filterIndex;
        }

        @Override
        public int getContainerSize() {
            return 1;
        }

        @Override
        public boolean isEmpty() {
            return getItem(0).isEmpty();
        }

        @Override
        public ItemStack getItem(int slot) {
            if (serverState == null || !hasMiner(minerSlot)) {
                return ItemStack.EMPTY;
            }
            return serverState.minerFilter(minerSlot, filterIndex);
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            // Filter changes only happen through the validated ghost-slot click path.
        }

        @Override
        public void setChanged() {
            if (serverCore != null) {
                serverCore.setChanged();
            }
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {
            // Ghost slot: never clears the saved filter through container mutation.
        }
    }

    /**
     * Server-side read-only view of one cannon's saved ammo filter. Removal,
     * insertion and clearing through the container are no-ops: only the menu's
     * {@code clicked} handler changes the filter, after validating the item.
     */
    private class CannonFilterSlotContainer implements Container {
        private final int cannonIndex;
        private final boolean propellant;

        private CannonFilterSlotContainer(int cannonIndex, boolean propellant) {
            this.cannonIndex = cannonIndex;
            this.propellant = propellant;
        }

        @Override
        public int getContainerSize() {
            return 1;
        }

        @Override
        public boolean isEmpty() {
            return getItem(0).isEmpty();
        }

        @Override
        public ItemStack getItem(int slot) {
            CannonMountInfo info = cannonAt(cannonIndex);
            if (computer != null && info != null) {
                return propellant ? info.propellantFilter() : info.ammoFilter();
            }
            if (info == null || serverState == null) {
                return ItemStack.EMPTY;
            }
            return propellant ? serverState.cannonPropellantFilter(info.mountPos())
                    : serverState.cannonAmmoFilter(info.mountPos());
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            // Filter changes only happen through the validated ghost-slot click path.
        }

        @Override
        public void setChanged() {
            if (serverCore != null) {
                serverCore.setChanged();
            }
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {
            // Ghost slot: never clears the saved filter through container mutation.
        }
    }

    private class HandStateSlotContainer implements Container {
        private final int handIndex;
        private final HandField field;

        private HandStateSlotContainer(int handIndex, HandField field) {
            this.handIndex = handIndex;
            this.field = field;
        }

        @Override
        public int getContainerSize() {
            return 1;
        }

        @Override
        public boolean isEmpty() {
            return getItem(0).isEmpty();
        }

        @Override
        public ItemStack getItem(int slot) {
            BlockPos hand = handAt(handIndex);
            if (hand == null || serverState == null) {
                return ItemStack.EMPTY;
            }
            return switch (field) {
                case WEAPON -> serverState.weapon(hand);
                case AMMO_MARK -> serverState.ammoFilter(hand);
            };
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            ItemStack current = getItem(0);
            if (current.isEmpty() || amount <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack taken = current.split(Math.min(amount, current.getCount()));
            setItem(0, current);
            return taken;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            ItemStack current = getItem(0);
            if (!current.isEmpty()) {
                setItem(0, ItemStack.EMPTY);
            }
            return current;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            BlockPos hand = handAt(handIndex);
            if (hand == null || serverState == null) {
                return;
            }
            WalkerWeaponState.HandMutation change = field == HandField.WEAPON
                    ? serverState.replaceWeapon(hand, stack)
                    : serverState.replaceAmmoFilter(hand, stack);
            if (change.changed()) {
                returnHandAmmo(change);
                if (field == HandField.WEAPON && serverCore != null && serverCore.getLevel() != null) {
                    WalkerWeaponSystem.onWeaponChanged(serverCore.getLevel(), serverCore, hand, stack);
                }
                setChanged();
            }
        }

        @Override
        public void setChanged() {
            if (serverCore != null) {
                serverCore.setChanged();
            }
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {
            for (int i = 0; i < getContainerSize(); i++) {
                setItem(i, ItemStack.EMPTY);
            }
        }
    }

    /**
     * Delivers live rounds removed by a hand-weapon or ammo-mark replacement.
     * The server-side menu belongs to exactly one player; its inventory is
     * preferred, followed by containers adjacent to the proxy and finally a
     * world drop for any remainder.
     */
    private void returnHandAmmo(WalkerWeaponState.HandMutation change) {
        if (!change.hasEjected() || serverPlayer == null
                || !(serverPlayer.level() instanceof ServerLevel level)) {
            return;
        }
        WalkerWeaponRefund.returnToPlayerOrWorld(serverPlayer, level, proxyPos, change.ejected());
    }

    private class MountedStateSlotContainer implements Container {
        private final int mountedIndex;

        private MountedStateSlotContainer(int mountedIndex) {
            this.mountedIndex = mountedIndex;
        }

        @Override
        public int getContainerSize() {
            return 1;
        }

        @Override
        public boolean isEmpty() {
            return getItem(0).isEmpty();
        }

        @Override
        public ItemStack getItem(int slot) {
            BlockPos mountedPos = mountedAt(mountedIndex);
            if (mountedPos == null || serverState == null) {
                return ItemStack.EMPTY;
            }
            return serverState.mountedAmmoFilter(mountedPos);
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            ItemStack current = getItem(0);
            if (current.isEmpty() || amount <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack taken = current.split(Math.min(amount, current.getCount()));
            setItem(0, current);
            return taken;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            ItemStack current = getItem(0);
            if (!current.isEmpty()) {
                setItem(0, ItemStack.EMPTY);
            }
            return current;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            BlockPos mountedPos = mountedAt(mountedIndex);
            if (mountedPos == null || serverState == null) {
                return;
            }
            if (serverState.setMountedAmmoFilter(mountedPos, stack)) {
                setChanged();
            }
        }

        @Override
        public void setChanged() {
            if (serverCore != null) {
                serverCore.setChanged();
            }
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {
            for (int i = 0; i < getContainerSize(); i++) {
                setItem(i, ItemStack.EMPTY);
            }
        }
    }
}
