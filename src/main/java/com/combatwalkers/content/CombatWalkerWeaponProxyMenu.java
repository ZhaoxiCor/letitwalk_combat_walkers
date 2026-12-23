package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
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
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Weapon proxy menu.
 *
 * Hand section: fixed mech-left and mech-right rows, each with exactly two
 * slots — a real weapon slot and a ghost ammo mark slot that can only be set
 * while a weapon is gripped. Mounted weapon section: one ghost ammo mark slot
 * per discovered torso/limb mounted weapon. Player inventory slots follow.
 */
public class CombatWalkerWeaponProxyMenu extends AbstractContainerMenu {
    public static final int MAX_HANDS = 2;
    public static final int SLOTS_PER_HAND = 2;
    public static final int MAX_MOUNTED_WEAPONS = 8;
    public static final int MOUNTED_SLOT_START = MAX_HANDS * SLOTS_PER_HAND;
    public static final int PLAYER_SLOT_START = MOUNTED_SLOT_START + MAX_MOUNTED_WEAPONS;

    public static final int HAND_ROW_START_Y = 40;
    public static final int HAND_ROW_HEIGHT = 32;
    public static final int HAND_SLOT_Y_OFFSET = 11;
    public static final int WEAPON_SLOT_X = 16;
    public static final int HAND_AMMO_SLOT_X = 64;
    public static final int MOUNTED_ROW_START_Y = 122;
    public static final int MOUNTED_ROW_HEIGHT = 20;
    public static final int MOUNTED_SLOT_Y_OFFSET = 1;
    public static final int MOUNTED_AMMO_SLOT_X = 168;
    public static final int PLAYER_SLOT_X = 284;
    public static final int PLAYER_MAIN_Y = 254;
    public static final int PLAYER_HOTBAR_Y = 312;

    public enum HandField {
        WEAPON,
        AMMO_MARK
    }

    private final BlockPos proxyPos;
    private final boolean serverSide;
    @Nullable
    private BlockPos leftHand;
    @Nullable
    private BlockPos rightHand;
    private final List<BlockPos> mountedWeapons = new ArrayList<>();
    @Nullable
    private WalkerCoreBlockEntity serverCore;
    @Nullable
    private WalkerWeaponState serverState;
    private long structureSignature = Long.MIN_VALUE;
    private int layoutScanTicker;

    /**
     * Client constructor invoked through the registered menu type.
     */
    public CombatWalkerWeaponProxyMenu(int id, Inventory inv, RegistryFriendlyByteBuf buf) {
        super(ModRegistry.COMBAT_WALKER_WEAPON_PROXY_MENU.get(), id);
        this.proxyPos = BlockPos.of(buf.readLong());
        this.serverSide = false;
        this.leftHand = WeaponProxyLayoutPayload.readPos(buf);
        this.rightHand = WeaponProxyLayoutPayload.readPos(buf);
        int count = buf.readInt();
        for (int i = 0; i < count; i++) {
            mountedWeapons.add(BlockPos.of(buf.readLong()));
        }
        addSlots(inv);
    }

    public CombatWalkerWeaponProxyMenu(int id, Inventory inv, BlockPos proxyPos,
                                       @Nullable BlockPos leftHand, @Nullable BlockPos rightHand,
                                       List<BlockPos> mountedWeapons,
                                       WalkerCoreBlockEntity core, WalkerWeaponState state) {
        super(ModRegistry.COMBAT_WALKER_WEAPON_PROXY_MENU.get(), id);
        this.proxyPos = proxyPos.immutable();
        this.serverSide = !inv.player.level().isClientSide;
        this.leftHand = leftHand;
        this.rightHand = rightHand;
        this.mountedWeapons.addAll(mountedWeapons);
        this.serverCore = core;
        this.serverState = state;
        if (state != null) {
            state.setProxyPos(proxyPos);
        }
        this.structureSignature = core != null ? core.structureSignature : Long.MIN_VALUE;
        addSlots(inv);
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
        WalkerWeaponSystem.syncHands(level, core, state);
        state.setProxyPos(pos);
        WalkerWeaponSystem.HandSlots hands = WalkerWeaponSystem.handSlots(core);
        List<BlockPos> mounted = WalkerWeaponSystem.mountedWeapons(core);
        Component title = Component.translatable("gui.letitwalk_combat_walkers.title.weapon_proxy");
        player.openMenu(new SimpleMenuProvider(
                (id, inv, p) -> new CombatWalkerWeaponProxyMenu(id, inv, pos,
                        hands.left(), hands.right(), mounted, core, state), title),
                buf -> {
                    buf.writeLong(pos.asLong());
                    WeaponProxyLayoutPayload.writePos(buf, hands.left());
                    WeaponProxyLayoutPayload.writePos(buf, hands.right());
                    buf.writeInt(mounted.size());
                    for (BlockPos mountedPos : mounted) {
                        buf.writeLong(mountedPos.asLong());
                    }
                });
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
            WalkerWeaponState state = access.getOrCreateWeaponState();
            if (state == null) {
                player.closeContainer();
                continue;
            }
            menu.serverCore = core;
            menu.serverState = state;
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
        }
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

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        Slot slot = slotId >= 0 && slotId < this.slots.size() ? this.slots.get(slotId) : null;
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
                            if (serverState.setAmmoFilter(hand, next)) {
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

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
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
        return player.level().getBlockEntity(proxyPos) instanceof CombatWalkerWeaponProxyBlockEntity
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
            boolean changed = switch (field) {
                case WEAPON -> serverState.setWeapon(hand, stack);
                case AMMO_MARK -> serverState.setAmmoFilter(hand, stack);
            };
            if (changed) {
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
