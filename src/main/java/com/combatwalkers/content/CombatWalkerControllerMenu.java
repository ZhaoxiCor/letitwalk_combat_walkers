package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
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
import net.minecraft.world.inventory.Slot;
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
 *
 * <p>Slot 0 is the installed core, slots 1 and 2 are the radar controller and
 * auxiliary lock controller equipment slots, and slots 3..38 are the player's
 * main inventory and hotbar. Every installed item is persisted on the walker.</p>
 */
public class CombatWalkerControllerMenu extends AbstractContainerMenu {
    public static final int CORE_SLOT = 0;
    public static final int RADAR_SLOT = 1;
    public static final int AUXILIARY_LOCK_SLOT = 2;
    public static final int EQUIPMENT_SLOT_COUNT = 2;
    public static final int PLAYER_SLOT_START = 3;
    public static final int PLAYER_MAIN_COUNT = 27;
    public static final int PLAYER_HOTBAR_COUNT = 9;
    public static final int TOTAL_SLOTS = PLAYER_SLOT_START + PLAYER_MAIN_COUNT + PLAYER_HOTBAR_COUNT;

    // Logical GUI coordinates shared with CombatWalkerControllerScreen.
    public static final int CORE_SLOT_X = 48;
    public static final int CORE_SLOT_Y = 100;
    public static final int RADAR_SLOT_X = 38;
    public static final int RADAR_SLOT_Y = 76;
    public static final int AUXILIARY_LOCK_SLOT_X = 276;
    public static final int AUXILIARY_LOCK_SLOT_Y = 76;
    public static final int PLAYER_SLOT_X = 179;
    public static final int PLAYER_MAIN_Y = 140;
    public static final int PLAYER_HOTBAR_Y = 198;

    private final BlockPos pos;
    @Nullable
    private WalkerCoreBlockEntity cachedCore;
    private boolean constructionMode;
    private boolean gaitOptimization;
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
    private int maxSpeedGear;

    public CombatWalkerControllerMenu(int id, Inventory inv, RegistryFriendlyByteBuf buf) {
        this(id, inv, buf.readBlockPos(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readInt());
    }

    public CombatWalkerControllerMenu(int id, Inventory inv, BlockPos pos, CombatWalkerState state,
                                      boolean gaitOptimization) {
        this(id, inv, pos, state, gaitOptimization, null);
    }

    public CombatWalkerControllerMenu(int id, Inventory inv, BlockPos pos, CombatWalkerState state,
                                      boolean gaitOptimization, @Nullable WalkerCoreBlockEntity core) {
        this(id, inv, pos, state.isConstructionMode(), gaitOptimization, state.isDestroyed(),
                state.armor(), state.maxArmor(), state.shield(), state.maxShield(),
                state.capacitance(), state.maxCapacitance(), state.cpu(), state.maxCpu(),
                state.powerGrid(), state.maxPowerGrid(), state.heat(), state.maxHeat(),
                state.maxSpeedGear());
        this.cachedCore = core;
    }

    private CombatWalkerControllerMenu(int id, Inventory inv, BlockPos pos, boolean constructionMode,
                                       boolean gaitOptimization, boolean destroyed,
                                       double armor, double maxArmor, double shield, double maxShield,
                                       double capacitance, double maxCapacitance, double cpu, double maxCpu,
                                       double powerGrid, double maxPowerGrid, double heat, double maxHeat,
                                       int maxSpeedGear) {
        super(ModRegistry.COMBAT_WALKER_CONTROLLER_MENU.get(), id);
        this.pos = pos;
        this.constructionMode = constructionMode;
        this.gaitOptimization = gaitOptimization;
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
        this.maxSpeedGear = maxSpeedGear;
        addSlots(inv);
    }

    private void addSlots(Inventory inv) {
        boolean clientSide = inv.player.level().isClientSide;
        Container coreContainer = clientSide
                ? new SimpleContainer(1)
                : new InstalledCoreContainer();
        Container equipmentContainer = clientSide
                ? new SimpleContainer(EQUIPMENT_SLOT_COUNT)
                : new InstalledEquipmentContainer();
        addSlot(new CoreSlot(coreContainer, CORE_SLOT_X, CORE_SLOT_Y));
        addSlot(new EquipmentSlot(equipmentContainer, WalkerEquipmentSlot.RADAR_CONTROLLER,
                RADAR_SLOT_X, RADAR_SLOT_Y));
        addSlot(new EquipmentSlot(equipmentContainer, WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER,
                AUXILIARY_LOCK_SLOT_X, AUXILIARY_LOCK_SLOT_Y));
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inv, 9 + row * 9 + col,
                        PLAYER_SLOT_X + col * 18, PLAYER_MAIN_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inv, col, PLAYER_SLOT_X + col * 18, PLAYER_HOTBAR_Y));
        }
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
        boolean gaitOptimization = WalkerPoseAccess.gaitOptimization(core);
        Component title = Component.translatable("gui.letitwalk_combat_walkers.title.controller");
        player.openMenu(new SimpleMenuProvider(
                (id, inv, p) -> new CombatWalkerControllerMenu(id, inv, pos, state, gaitOptimization, core), title),
                buf -> {
                    buf.writeBlockPos(pos);
                    buf.writeBoolean(state.isConstructionMode());
                    buf.writeBoolean(gaitOptimization);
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
                    buf.writeInt(state.maxSpeedGear());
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
            boolean gaitOptimization = WalkerPoseAccess.gaitOptimization(core);
            if (menu.refreshFrom(state, gaitOptimization)) {
                PacketDistributor.sendToPlayer(player, menu.syncPayload());
            }
        }
    }

    private boolean refreshFrom(CombatWalkerState state, boolean gaitOptimization) {
        return applyState(state.isConstructionMode(), gaitOptimization, state.isDestroyed(),
                state.armor(), state.maxArmor(), state.shield(), state.maxShield(),
                state.capacitance(), state.maxCapacitance(), state.cpu(), state.maxCpu(),
                state.powerGrid(), state.maxPowerGrid(), state.heat(), state.maxHeat(),
                state.maxSpeedGear());
    }

    /**
     * Applies a server sync payload on the client menu.
     */
    public void applySyncedState(boolean constructionMode, boolean gaitOptimization,
                                 boolean destroyed,
                                 double armor, double maxArmor, double shield, double maxShield,
                                 double capacitance, double maxCapacitance, double cpu, double maxCpu,
                                 double powerGrid, double maxPowerGrid, double heat, double maxHeat,
                                 int maxSpeedGear) {
        applyState(constructionMode, gaitOptimization, destroyed,
                armor, maxArmor, shield, maxShield, capacitance, maxCapacitance,
                cpu, maxCpu, powerGrid, maxPowerGrid, heat, maxHeat, maxSpeedGear);
    }

    private boolean applyState(boolean constructionMode, boolean gaitOptimization,
                               boolean destroyed,
                               double armor, double maxArmor, double shield, double maxShield,
                               double capacitance, double maxCapacitance, double cpu, double maxCpu,
                               double powerGrid, double maxPowerGrid, double heat, double maxHeat,
                               int maxSpeedGear) {
        boolean changed = this.constructionMode != constructionMode
                || this.gaitOptimization != gaitOptimization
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
                || Double.compare(this.maxHeat, maxHeat) != 0
                || this.maxSpeedGear != maxSpeedGear;
        this.constructionMode = constructionMode;
        this.gaitOptimization = gaitOptimization;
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
        this.maxSpeedGear = maxSpeedGear;
        return changed;
    }

    public CombatWalkerControllerSyncPayload syncPayload() {
        return new CombatWalkerControllerSyncPayload(pos, constructionMode, gaitOptimization,
                destroyed,
                armor, maxArmor, shield, maxShield, capacitance, maxCapacitance,
                cpu, maxCpu, powerGrid, maxPowerGrid, heat, maxHeat, maxSpeedGear);
    }

    public BlockPos controllerPos() {
        return pos;
    }

    public boolean constructionMode() {
        return constructionMode;
    }

    public boolean gaitOptimization() {
        return gaitOptimization;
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

    /**
     * Highest displayed speed gear allowed by the installed core (or 1 without one).
     */
    public int maxSpeedGear() {
        return maxSpeedGear;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockState(pos).is(ModRegistry.COMBAT_WALKER_CONTROLLER.get())
                && Sable.HELPER.distanceSquaredWithSubLevels(player.level(), player.position(),
                Vec3.atCenterOf(pos)) <= 4096.0;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= this.slots.size()) {
            return ItemStack.EMPTY;
        }
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < PLAYER_SLOT_START) {
            if (!moveItemStackTo(stack, PLAYER_SLOT_START, TOTAL_SLOTS, true)) {
                return ItemStack.EMPTY;
            }
        } else {
            boolean movedToWalkerSlot = false;
            if (stack.getItem() instanceof CombatWalkerCoreItem && !this.slots.get(CORE_SLOT).hasItem()) {
                movedToWalkerSlot = moveItemStackTo(stack, CORE_SLOT, CORE_SLOT + 1, false);
            } else if (stack.getItem() instanceof WalkerEquipmentItem equipment) {
                int target = equipmentSlotIndex(equipment.slot());
                if (!this.slots.get(target).hasItem()) {
                    movedToWalkerSlot = moveItemStackTo(stack, target, target + 1, false);
                }
            }
            if (!movedToWalkerSlot) {
                int mainEnd = PLAYER_SLOT_START + PLAYER_MAIN_COUNT;
                if (index < mainEnd) {
                    if (!moveItemStackTo(stack, mainEnd, TOTAL_SLOTS, false)) {
                        return ItemStack.EMPTY;
                    }
                } else if (!moveItemStackTo(stack, PLAYER_SLOT_START, mainEnd, false)) {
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

    private static int equipmentSlotIndex(WalkerEquipmentSlot slot) {
        return switch (slot) {
            case RADAR_CONTROLLER -> RADAR_SLOT;
            case AUXILIARY_LOCK_CONTROLLER -> AUXILIARY_LOCK_SLOT;
        };
    }

    @Nullable
    private CombatWalkerAccess installedCoreAccess() {
        return cachedCore instanceof CombatWalkerAccess access && access.isCombatWalker() ? access : null;
    }

    /**
     * Server-side storage slot for the installed walker core. The item stack is
     * kept on the walker itself so it survives closing the GUI and world reloads.
     */
    private class CoreSlot extends Slot {
        private CoreSlot(Container container, int x, int y) {
            super(container, 0, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return stack.getItem() instanceof CombatWalkerCoreItem;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    /**
     * Dedicated equipment slot accepting only the controller item matching its
     * slot kind.
     */
    private class EquipmentSlot extends Slot {
        private final WalkerEquipmentSlot equipment;

        private EquipmentSlot(Container container, WalkerEquipmentSlot equipment, int x, int y) {
            super(container, equipment.containerIndex(), x, y);
            this.equipment = equipment;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return stack.getItem() instanceof WalkerEquipmentItem item && item.slot() == this.equipment;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    private class InstalledCoreContainer implements Container {
        @Override
        public int getContainerSize() {
            return 1;
        }

        @Override
        public boolean isEmpty() {
            CombatWalkerAccess access = installedCoreAccess();
            return access == null || access.getInstalledCore().isEmpty();
        }

        @Override
        public ItemStack getItem(int slot) {
            CombatWalkerAccess access = installedCoreAccess();
            return access == null ? ItemStack.EMPTY : access.getInstalledCore();
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            CombatWalkerAccess access = installedCoreAccess();
            if (access == null || amount <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack current = access.getInstalledCore();
            if (current.isEmpty()) {
                return ItemStack.EMPTY;
            }
            ItemStack taken = current.split(Math.min(amount, current.getCount()));
            access.setInstalledCore(current);
            return taken;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            CombatWalkerAccess access = installedCoreAccess();
            if (access == null) {
                return ItemStack.EMPTY;
            }
            ItemStack current = access.getInstalledCore();
            if (!current.isEmpty()) {
                access.setInstalledCore(ItemStack.EMPTY);
            }
            return current;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            CombatWalkerAccess access = installedCoreAccess();
            if (access == null) {
                return;
            }
            if (!stack.isEmpty() && !(stack.getItem() instanceof CombatWalkerCoreItem)) {
                return;
            }
            access.setInstalledCore(stack);
        }

        @Override
        public void setChanged() {
            if (cachedCore != null) {
                cachedCore.setChanged();
            }
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {
            CombatWalkerAccess access = installedCoreAccess();
            if (access != null && !access.getInstalledCore().isEmpty()) {
                access.setInstalledCore(ItemStack.EMPTY);
            }
        }
    }

    /**
     * Server-side two-slot equipment container backed by the walker core's
     * persistent {@link WalkerEquipmentState}.
     */
    private class InstalledEquipmentContainer implements Container {
        @Override
        public int getContainerSize() {
            return EQUIPMENT_SLOT_COUNT;
        }

        @Override
        public boolean isEmpty() {
            CombatWalkerAccess access = installedCoreAccess();
            WalkerEquipmentState equipment = access == null ? null : access.getEquipmentState();
            return equipment == null || equipment.isEmpty();
        }

        @Override
        public ItemStack getItem(int index) {
            WalkerEquipmentSlot slot = slotAt(index);
            CombatWalkerAccess access = installedCoreAccess();
            WalkerEquipmentState equipment = access == null ? null : access.getEquipmentState();
            return slot == null || equipment == null ? ItemStack.EMPTY : equipment.get(slot);
        }

        @Override
        public ItemStack removeItem(int index, int amount) {
            WalkerEquipmentSlot slot = slotAt(index);
            CombatWalkerAccess access = installedCoreAccess();
            WalkerEquipmentState equipment = access == null ? null : access.getEquipmentState();
            if (slot == null || equipment == null || amount <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack current = equipment.get(slot);
            if (current.isEmpty()) {
                return ItemStack.EMPTY;
            }
            ItemStack taken = current.split(Math.min(amount, current.getCount()));
            equipment.set(slot, current);
            return taken;
        }

        @Override
        public ItemStack removeItemNoUpdate(int index) {
            WalkerEquipmentSlot slot = slotAt(index);
            CombatWalkerAccess access = installedCoreAccess();
            WalkerEquipmentState equipment = access == null ? null : access.getEquipmentState();
            if (slot == null || equipment == null) {
                return ItemStack.EMPTY;
            }
            ItemStack current = equipment.get(slot);
            if (!current.isEmpty()) {
                equipment.set(slot, ItemStack.EMPTY);
            }
            return current;
        }

        @Override
        public void setItem(int index, ItemStack stack) {
            WalkerEquipmentSlot slot = slotAt(index);
            CombatWalkerAccess access = installedCoreAccess();
            if (slot == null || access == null) {
                return;
            }
            WalkerEquipmentState equipment = access.getOrCreateEquipmentState();
            if (equipment != null) {
                equipment.set(slot, stack);
            }
        }

        @Override
        public void setChanged() {
            if (cachedCore != null) {
                cachedCore.setChanged();
            }
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {
            CombatWalkerAccess access = installedCoreAccess();
            WalkerEquipmentState equipment = access == null ? null : access.getEquipmentState();
            if (equipment != null) {
                for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
                    equipment.set(slot, ItemStack.EMPTY);
                }
            }
        }

        @Nullable
        private WalkerEquipmentSlot slotAt(int index) {
            for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
                if (slot.containerIndex() == index) {
                    return slot;
                }
            }
            return null;
        }
    }
}
