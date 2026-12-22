package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import com.combatwalkers.network.CombatWalkerControllerSyncPayload;
import org.jetbrains.annotations.Nullable;

/**
 * Container menu for the Combat Walker Controller GUI. Carries the walker's
 * live combat stats plus construction-mode and pose-config flags. The server
 * refreshes these fields every tick and pushes changes to the client menu.
 */
public class CombatWalkerControllerMenu extends AbstractContainerMenu {
    private final BlockPos pos;
    @Nullable
    private WalkerCoreBlockEntity cachedCore;
    private boolean constructionMode;
    private boolean torsoHeightStabilization;
    private boolean destroyed;
    private double armor;
    private double maxArmor;
    private double shield;
    private double maxShield;
    private double capacitance;
    private double maxCapacitance;
    private double cpu;
    private double maxCpu;
    private double powerGrid;
    private double maxPowerGrid;
    private double heat;
    private double maxHeat;

    public CombatWalkerControllerMenu(int id, Inventory inv, RegistryFriendlyByteBuf buf) {
        this(id, inv, buf.readBlockPos(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble());
    }

    public CombatWalkerControllerMenu(int id, Inventory inv, BlockPos pos, CombatWalkerState state,
                                      boolean torsoHeightStabilization) {
        this(id, inv, pos, state, torsoHeightStabilization, null);
    }

    public CombatWalkerControllerMenu(int id, Inventory inv, BlockPos pos, CombatWalkerState state,
                                      boolean torsoHeightStabilization, @Nullable WalkerCoreBlockEntity core) {
        this(id, inv, pos, state.isConstructionMode(), torsoHeightStabilization, state.isDestroyed(),
                state.armor(), state.maxArmor(), state.shield(), state.maxShield(),
                state.capacitance(), state.maxCapacitance(), state.cpu(), state.maxCpu(),
                state.powerGrid(), state.maxPowerGrid(), state.heat(), state.maxHeat());
        this.cachedCore = core;
    }

    private CombatWalkerControllerMenu(int id, Inventory inv, BlockPos pos, boolean constructionMode,
                                       boolean torsoHeightStabilization, boolean destroyed,
                                       double armor, double maxArmor, double shield, double maxShield,
                                       double capacitance, double maxCapacitance, double cpu, double maxCpu,
                                       double powerGrid, double maxPowerGrid, double heat, double maxHeat) {
        super(ModRegistry.COMBAT_WALKER_CONTROLLER_MENU.get(), id);
        this.pos = pos;
        this.constructionMode = constructionMode;
        this.torsoHeightStabilization = torsoHeightStabilization;
        this.destroyed = destroyed;
        this.armor = armor;
        this.maxArmor = maxArmor;
        this.shield = shield;
        this.maxShield = maxShield;
        this.capacitance = capacitance;
        this.maxCapacitance = maxCapacitance;
        this.cpu = cpu;
        this.maxCpu = maxCpu;
        this.powerGrid = powerGrid;
        this.maxPowerGrid = maxPowerGrid;
        this.heat = heat;
        this.maxHeat = maxHeat;
    }

    public static void open(ServerLevel level, ServerPlayer player, BlockPos pos) {
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(level, pos);
        CombatWalkerState state = core instanceof CombatWalkerAccess access
                ? access.getCombatWalkerState() : null;
        if (state == null) {
            player.displayClientMessage(
                    Component.translatable("message.letitwalk_combat_walkers.controller_not_bound"), true);
            return;
        }
        boolean torso = WalkerPoseAccess.torsoHeightStabilized(core);
        Component title = Component.translatable("gui.letitwalk_combat_walkers.title.controller");
        player.openMenu(new SimpleMenuProvider(
                (id, inv, p) -> new CombatWalkerControllerMenu(id, inv, pos, state, torso, core), title),
                buf -> {
                    buf.writeBlockPos(pos);
                    buf.writeBoolean(state.isConstructionMode());
                    buf.writeBoolean(torso);
                    buf.writeBoolean(state.isDestroyed());
                    buf.writeDouble(state.armor());
                    buf.writeDouble(state.maxArmor());
                    buf.writeDouble(state.shield());
                    buf.writeDouble(state.maxShield());
                    buf.writeDouble(state.capacitance());
                    buf.writeDouble(state.maxCapacitance());
                    buf.writeDouble(state.cpu());
                    buf.writeDouble(state.maxCpu());
                    buf.writeDouble(state.powerGrid());
                    buf.writeDouble(state.maxPowerGrid());
                    buf.writeDouble(state.heat());
                    buf.writeDouble(state.maxHeat());
                });
    }

    /**
     * Refreshes every open controller menu from its walker and pushes a sync
     * payload only when a displayed value or flag actually changed.
     */
    public static void tickOpenMenus(ServerTickEvent.Post event) {
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            if (!(player.containerMenu instanceof CombatWalkerControllerMenu menu)) {
                continue;
            }
            if (!menu.stillValid(player)) {
                player.closeContainer();
                continue;
            }
            ServerLevel level = player.serverLevel();
            WalkerCoreBlockEntity core = menu.cachedCore;
            if (core == null || core.isRemoved() || core.getLevel() != level) {
                core = CombatWalkerControllerBlock.findWalkerCore(level, menu.pos);
                menu.cachedCore = core;
            }
            if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
                player.closeContainer();
                continue;
            }
            CombatWalkerState state = access.getCombatWalkerState();
            if (state == null) {
                player.closeContainer();
                continue;
            }
            boolean torso = WalkerPoseAccess.torsoHeightStabilized(core);
            if (menu.refreshFrom(state, torso)) {
                PacketDistributor.sendToPlayer(player, menu.syncPayload());
            }
        }
    }

    private boolean refreshFrom(CombatWalkerState state, boolean torso) {
        return applyState(state.isConstructionMode(), torso, state.isDestroyed(),
                state.armor(), state.maxArmor(), state.shield(), state.maxShield(),
                state.capacitance(), state.maxCapacitance(), state.cpu(), state.maxCpu(),
                state.powerGrid(), state.maxPowerGrid(), state.heat(), state.maxHeat());
    }

    /**
     * Applies a server sync payload on the client menu.
     */
    public void applySyncedState(boolean constructionMode, boolean torsoHeightStabilization,
                                 boolean destroyed,
                                 double armor, double maxArmor, double shield, double maxShield,
                                 double capacitance, double maxCapacitance, double cpu, double maxCpu,
                                 double powerGrid, double maxPowerGrid, double heat, double maxHeat) {
        applyState(constructionMode, torsoHeightStabilization, destroyed,
                armor, maxArmor, shield, maxShield, capacitance, maxCapacitance,
                cpu, maxCpu, powerGrid, maxPowerGrid, heat, maxHeat);
    }

    private boolean applyState(boolean constructionMode, boolean torsoHeightStabilization,
                               boolean destroyed,
                               double armor, double maxArmor, double shield, double maxShield,
                               double capacitance, double maxCapacitance, double cpu, double maxCpu,
                               double powerGrid, double maxPowerGrid, double heat, double maxHeat) {
        boolean changed = this.constructionMode != constructionMode
                || this.torsoHeightStabilization != torsoHeightStabilization
                || this.destroyed != destroyed
                || Double.compare(this.armor, armor) != 0
                || Double.compare(this.maxArmor, maxArmor) != 0
                || Double.compare(this.shield, shield) != 0
                || Double.compare(this.maxShield, maxShield) != 0
                || Double.compare(this.capacitance, capacitance) != 0
                || Double.compare(this.maxCapacitance, maxCapacitance) != 0
                || Double.compare(this.cpu, cpu) != 0
                || Double.compare(this.maxCpu, maxCpu) != 0
                || Double.compare(this.powerGrid, powerGrid) != 0
                || Double.compare(this.maxPowerGrid, maxPowerGrid) != 0
                || Double.compare(this.heat, heat) != 0
                || Double.compare(this.maxHeat, maxHeat) != 0;
        this.constructionMode = constructionMode;
        this.torsoHeightStabilization = torsoHeightStabilization;
        this.destroyed = destroyed;
        this.armor = armor;
        this.maxArmor = maxArmor;
        this.shield = shield;
        this.maxShield = maxShield;
        this.capacitance = capacitance;
        this.maxCapacitance = maxCapacitance;
        this.cpu = cpu;
        this.maxCpu = maxCpu;
        this.powerGrid = powerGrid;
        this.maxPowerGrid = maxPowerGrid;
        this.heat = heat;
        this.maxHeat = maxHeat;
        return changed;
    }

    public CombatWalkerControllerSyncPayload syncPayload() {
        return new CombatWalkerControllerSyncPayload(pos, constructionMode, torsoHeightStabilization,
                destroyed,
                armor, maxArmor, shield, maxShield, capacitance, maxCapacitance,
                cpu, maxCpu, powerGrid, maxPowerGrid, heat, maxHeat);
    }

    public BlockPos controllerPos() {
        return pos;
    }

    public boolean constructionMode() {
        return constructionMode;
    }

    public boolean torsoHeightStabilization() {
        return torsoHeightStabilization;
    }

    public boolean destroyed() {
        return destroyed;
    }

    public double armor() {
        return armor;
    }

    public double maxArmor() {
        return maxArmor;
    }

    public double shield() {
        return shield;
    }

    public double maxShield() {
        return maxShield;
    }

    public double capacitance() {
        return capacitance;
    }

    public double maxCapacitance() {
        return maxCapacitance;
    }

    public double cpu() {
        return cpu;
    }

    public double maxCpu() {
        return maxCpu;
    }

    public double powerGrid() {
        return powerGrid;
    }

    public double maxPowerGrid() {
        return maxPowerGrid;
    }

    public double heat() {
        return heat;
    }

    public double maxHeat() {
        return maxHeat;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockState(pos).is(ModRegistry.COMBAT_WALKER_CONTROLLER.get())
                && Sable.HELPER.distanceSquaredWithSubLevels(player.level(), player.position(),
                Vec3.atCenterOf(pos)) <= 4096.0;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
