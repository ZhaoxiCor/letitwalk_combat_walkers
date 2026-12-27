package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Server-side weapon proxy logic: resolves the walker's mech-left/right hands,
 * discovers torso/limb mounted weapons, applies gripped weapon state to hands,
 * and lazily pulls ammo from containers adjacent to a weapon proxy on reload.
 */
public final class WalkerWeaponSystem {
    public static final int HAND_LEFT = 0;
    public static final int HAND_RIGHT = 1;
    public static final int HAND_COUNT = 2;

    public record HandSlots(@Nullable BlockPos left, @Nullable BlockPos right) {
        @Nullable
        public BlockPos hand(int index) {
            return index == HAND_LEFT ? left : index == HAND_RIGHT ? right : null;
        }

        public List<BlockPos> present() {
            List<BlockPos> list = new ArrayList<>(2);
            if (left != null) {
                list.add(left);
            }
            if (right != null) {
                list.add(right);
            }
            return list;
        }
    }

    private WalkerWeaponSystem() {
    }

    /**
     * Returns the live walker hands mapped to mech-left and mech-right based
     * on the walker's facing direction.
     */
    public static HandSlots handSlots(@Nullable WalkerCoreBlockEntity core) {
        if (core == null || core.getLevel() == null) {
            return new HandSlots(null, null);
        }
        BlockPos[] slots = new BlockPos[HAND_COUNT];
        for (BlockPos hand : rawLiveHands(core)) {
            int index = handSlotIndex(core, hand);
            if (index < 0 || index >= HAND_COUNT) {
                continue;
            }
            if (slots[index] == null) {
                slots[index] = hand;
            } else if (slots[1 - index] == null) {
                slots[1 - index] = hand;
            }
        }
        return new HandSlots(slots[HAND_LEFT], slots[HAND_RIGHT]);
    }

    /**
     * Classifies a hand block as mech-left (0) or mech-right (1). Prefers the
     * hand block's OUTWARD side relative to the core facing, with a lateral
     * position fallback.
     */
    public static int handSlotIndex(@Nullable WalkerCoreBlockEntity core, BlockPos handPos) {
        if (core == null || handPos == null) {
            return HAND_LEFT;
        }
        Direction facing = core.facing();
        Direction right = facing != null && facing.getAxis().isHorizontal() ? facing.getClockWise() : null;
        if (right == null) {
            return HAND_LEFT;
        }
        Level level = core.getLevel();
        if (level != null) {
            BlockState state = level.getBlockState(handPos);
            if (state.getBlock() instanceof WalkerHandBlock) {
                Direction outward = state.getValue(WalkerHandBlock.OUTWARD);
                if (outward == right) {
                    return HAND_RIGHT;
                }
                if (outward == right.getOpposite()) {
                    return HAND_LEFT;
                }
            }
        }
        BlockPos corePos = core.getBlockPos();
        double lateral = (handPos.getX() - corePos.getX()) * (double) right.getStepX()
                + (handPos.getZ() - corePos.getZ()) * (double) right.getStepZ();
        return lateral >= 0.0D ? HAND_RIGHT : HAND_LEFT;
    }

    public static List<BlockPos> liveHands(@Nullable WalkerCoreBlockEntity core) {
        return handSlots(core).present();
    }

    private static List<BlockPos> rawLiveHands(@Nullable WalkerCoreBlockEntity core) {
        if (core == null || core.getLevel() == null) {
            return List.of();
        }
        List<BlockPos> result = new ArrayList<>();
        Set<BlockPos> seen = new LinkedHashSet<>();
        for (LegRuntime leg : core.legs) {
            if (leg == null || !leg.arm) {
                continue;
            }
            BlockPos hand = WalkerArmAim.handPlot(core, leg);
            if (hand != null && seen.add(hand)) {
                result.add(hand);
            }
        }
        return result;
    }

    /**
     * Discovers mounted weapons placed on the walker's torso (hull sub-level)
     * and limb segment sub-levels. A block/block entity opts in by implementing
     * {@link WalkerMountedWeapon} or by being in the mounted weapon block tag.
     */
    public static List<BlockPos> mountedWeapons(@Nullable WalkerCoreBlockEntity core) {
        if (core == null || core.getLevel() == null) {
            return List.of();
        }
        Level level = core.getLevel();
        Set<BlockPos> found = new LinkedHashSet<>();
        for (SubLevel sub : walkerSubLevels(core, level)) {
            BoundingBox3ic box = sub.getPlot().getBoundingBox();
            if (box == null) {
                continue;
            }
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int y = box.minY(); y <= box.maxY(); y++) {
                    for (int z = box.minZ(); z <= box.maxZ(); z++) {
                        BlockPos pos = new BlockPos(x, y, z);
                        BlockState state = level.getBlockState(pos);
                        if (state.isAir()) {
                            continue;
                        }
                        if (state.is(WalkerWeaponRules.MOUNTED_WEAPONS)
                                || state.getBlock() instanceof WalkerMountedWeapon) {
                            found.add(pos.immutable());
                            continue;
                        }
                        if (state.hasBlockEntity()
                                && level.getBlockEntity(pos) instanceof WalkerMountedWeapon) {
                            found.add(pos.immutable());
                        }
                    }
                }
            }
        }
        List<BlockPos> sorted = new ArrayList<>(found);
        sorted.sort((a, b) -> {
            int cmp = Integer.compare(a.getY(), b.getY());
            if (cmp != 0) {
                return cmp;
            }
            cmp = Integer.compare(a.getX(), b.getX());
            return cmp != 0 ? cmp : Integer.compare(a.getZ(), b.getZ());
        });
        return sorted;
    }

    /**
     * Finds the first weapon proxy block on the walker's torso/limb sub-levels.
     * Used only as a fallback when reloading without a recorded proxy position.
     */
    @Nullable
    public static BlockPos findProxyPos(@Nullable WalkerCoreBlockEntity core) {
        if (core == null || core.getLevel() == null) {
            return null;
        }
        Level level = core.getLevel();
        for (SubLevel sub : walkerSubLevels(core, level)) {
            BoundingBox3ic box = sub.getPlot().getBoundingBox();
            if (box == null) {
                continue;
            }
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int y = box.minY(); y <= box.maxY(); y++) {
                    for (int z = box.minZ(); z <= box.maxZ(); z++) {
                        BlockPos pos = new BlockPos(x, y, z);
                        if (level.getBlockState(pos).getBlock() instanceof CombatWalkerWeaponProxyBlock) {
                            return pos.immutable();
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * Resolves the single weapon proxy that currently supplies CBC ordnance
     * (PLAN 6.4). The recorded {@link WalkerWeaponState#proxyPos()} wins only
     * when it still names a live weapon proxy block entity on one of this
     * walker's own Sable sub-levels. Otherwise the deterministic first proxy
     * from {@link #findProxyPos(WalkerCoreBlockEntity)} is used and written
     * back into the state, or {@code null} when the walker has no proxy.
     *
     * <p>This is the pure resolution step. Callers on the per-tick firing path
     * use the cached {@code CbcOrdnanceSupply#supplyProxy} view so the plot is
     * not scanned again until the pointer changes or the resolved block entity
     * becomes invalid.</p>
     */
    @Nullable
    public static BlockPos resolveSupplyProxy(@Nullable ServerLevel level, @Nullable WalkerCoreBlockEntity core,
                                              @Nullable WalkerWeaponState state) {
        if (level == null || core == null || state == null) {
            return null;
        }
        BlockPos preferred = state.proxyPos();
        if (isLiveOwnedProxy(level, core, preferred)) {
            return preferred;
        }
        BlockPos fallback = findProxyPos(core);
        if (fallback != null && isLiveOwnedProxy(level, core, fallback)) {
            state.setProxyPos(fallback);
            return fallback;
        }
        return null;
    }

    /**
     * Whether {@code pos} holds a live weapon proxy block entity that belongs
     * to this walker's hull or limbs. A proxy anywhere else (other walkers,
     * the ground, a plain block or a removed block entity) is not a supply
     * endpoint for this walker.
     */
    private static boolean isLiveOwnedProxy(ServerLevel level, WalkerCoreBlockEntity core, @Nullable BlockPos pos) {
        if (pos == null || !level.isLoaded(pos)) {
            return false;
        }
        if (!(level.getBlockEntity(pos) instanceof CombatWalkerWeaponProxyBlockEntity proxy) || proxy.isRemoved()) {
            return false;
        }
        return isOwnWalkerBlock(core, level, pos);
    }

    /**
     * Hull and limb sub-levels belonging to this walker. Exposed so mounted
     * station adapters use exactly the same body ownership boundary as the
     * existing weapon discovery.
     */
    public static Set<SubLevel> walkerSubLevels(WalkerCoreBlockEntity core, Level level) {
        Set<SubLevel> subs = new LinkedHashSet<>();
        SubLevel hull = Sable.HELPER.getContaining(level, core.getBlockPos());
        if (hull != null && !hull.isRemoved()) {
            subs.add(hull);
        }
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return subs;
        }
        Set<UUID> ids = new LinkedHashSet<>();
        for (LegRuntime leg : core.legs) {
            if (leg != null && leg.built != null) {
                ids.addAll(leg.built.segments);
            }
        }
        for (UUID id : ids) {
            SubLevel sub = container.getSubLevel(id);
            if (sub != null && !sub.isRemoved()) {
                subs.add(sub);
            }
        }
        return subs;
    }

    /**
     * @return true when {@code pos} lies on a Sable sub-level that is part of
     *         this walker (hull or any limb segment), i.e. its own body
     */
    public static boolean isOwnWalkerBlock(WalkerCoreBlockEntity core, Level level, BlockPos pos) {
        if (core == null || level == null || pos == null) {
            return false;
        }
        SubLevel containing = Sable.HELPER.getContaining(level, pos);
        if (containing == null) {
            return false;
        }
        UUID id = containing.getUniqueId();
        for (SubLevel sub : walkerSubLevels(core, level)) {
            if (id.equals(sub.getUniqueId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Syncs gripped weapon and finger state from the walker core to every live hand.
     */
    public static void syncHands(Level level, WalkerCoreBlockEntity core, WalkerWeaponState state) {
        if (level == null || core == null || state == null) {
            return;
        }
        for (BlockPos hand : liveHands(core)) {
            applyHandState(level, hand, state.weapon(hand));
        }
    }

    public static void onWeaponChanged(Level level, WalkerCoreBlockEntity core, BlockPos handPos, ItemStack stack) {
        if (level == null || core == null || handPos == null) {
            return;
        }
        applyHandState(level, handPos, stack);
        core.setChanged();
    }

    private static void applyHandState(Level level, BlockPos handPos, ItemStack weapon) {
        BlockState state = level.getBlockState(handPos);
        if (!(state.getBlock() instanceof WalkerHandBlock)) {
            return;
        }
        boolean hasWeapon = weapon != null && !weapon.isEmpty();
        boolean open = state.getValue(WalkerHandBlock.OPEN);
        BlockEntity be = level.getBlockEntity(handPos);
        boolean wantOpen = open;
        if (be instanceof WalkerHandBlockEntity hand) {
            ItemStack old = hand.heldWeapon();
            boolean changed = !ItemStack.matches(old, hasWeapon ? weapon : ItemStack.EMPTY);
            hand.setHeldWeapon(hasWeapon ? weapon : ItemStack.EMPTY);
            if (hasWeapon) {
                // Closed fingers grip the weapon.
                wantOpen = false;
            } else if (!old.isEmpty()) {
                // Releasing a weapon opens the hand again.
                wantOpen = true;
            } else if (!changed) {
                wantOpen = open;
            }
        } else if (hasWeapon) {
            wantOpen = false;
        }
        if (open != wantOpen) {
            level.setBlock(handPos, state.setValue(WalkerHandBlock.OPEN, wantOpen), 3);
        }
    }

    /**
     * On-demand hand reload: ensures the hand's ammo buffer holds at least
     * {@code requested} rounds by pulling only the missing amount from
     * containers adjacent to {@code proxyPos}. If the buffer already has
     * enough matching ammo, no container capability is touched.
     *
     * @return the ammo buffer count after the request
     */
    public static int reloadFromAdjacent(ServerLevel level, BlockPos proxyPos, WalkerWeaponState state,
                                         BlockPos handPos, int requested) {
        if (state == null || handPos == null) {
            return 0;
        }
        ItemStack weapon = state.weapon(handPos);
        ItemStack ammoMark = state.ammoFilter(handPos);
        ItemStack buffer = state.ammoBuffer(handPos);
        if (!buffer.isEmpty() && !WalkerWeaponRules.acceptsAmmo(weapon, ammoMark, buffer)) {
            if (level == null) {
                return 0;
            }
            ItemStack ejected = buffer.copy();
            buffer = ItemStack.EMPTY;
            state.setAmmoBuffer(handPos, buffer);
            // An old save or an out-of-band state edit may leave rounds that
            // no longer match. Return them instead of voiding them.
            WalkerWeaponRefund.returnToPlayerOrWorld(null, level, proxyPos, List.of(ejected));
        }
        if (weapon.isEmpty() || ammoMark.isEmpty()
                || level == null || proxyPos == null || requested <= 0) {
            return buffer.getCount();
        }
        if (buffer.getCount() >= requested) {
            return buffer.getCount();
        }
        ItemStack before = buffer.copy();
        buffer = pullAmmo(level, proxyPos, buffer, requested,
                candidate -> WalkerWeaponRules.acceptsAmmo(weapon, ammoMark, candidate));
        if (!ItemStack.matches(before, buffer)) {
            state.setAmmoBuffer(handPos, buffer);
        }
        return state.ammoBuffer(handPos).getCount();
    }

    /**
     * On-demand mounted weapon reload using the mounted ammo mark.
     */
    public static int reloadMountedFromAdjacent(ServerLevel level, BlockPos proxyPos, WalkerWeaponState state,
                                                BlockPos mountedPos, int requested) {
        if (state == null || mountedPos == null) {
            return 0;
        }
        ItemStack ammoMark = state.mountedAmmoFilter(mountedPos);
        ItemStack buffer = state.mountedAmmoBuffer(mountedPos);
        if (!buffer.isEmpty() && !mountedAccepts(level, mountedPos, ammoMark, buffer)) {
            if (level == null) {
                return 0;
            }
            ItemStack ejected = buffer.copy();
            buffer = ItemStack.EMPTY;
            state.setMountedAmmoBuffer(mountedPos, buffer);
            WalkerWeaponRefund.returnToPlayerOrWorld(null, level, proxyPos, List.of(ejected));
        }
        if (ammoMark.isEmpty() || level == null || proxyPos == null || requested <= 0) {
            return buffer.getCount();
        }
        if (buffer.getCount() >= requested) {
            return buffer.getCount();
        }
        ItemStack before = buffer.copy();
        buffer = pullAmmo(level, proxyPos, buffer, requested,
                candidate -> mountedAccepts(level, mountedPos, ammoMark, candidate));
        if (!ItemStack.matches(before, buffer)) {
            state.setMountedAmmoBuffer(mountedPos, buffer);
        }
        return state.mountedAmmoBuffer(mountedPos).getCount();
    }

    private static boolean mountedAccepts(@Nullable Level level, BlockPos mountedPos,
                                          ItemStack ammoMark, ItemStack candidate) {
        if (!WalkerWeaponRules.acceptsMountedAmmo(ammoMark, candidate)) {
            return false;
        }
        if (level == null) {
            return true;
        }
        BlockState state = level.getBlockState(mountedPos);
        if (state.getBlock() instanceof WalkerMountedWeapon weapon) {
            Predicate<ItemStack> matcher = weapon.mountedAmmoMatcher();
            if (matcher != null) {
                return matcher.test(candidate);
            }
        }
        if (state.hasBlockEntity()
                && level.getBlockEntity(mountedPos) instanceof WalkerMountedWeapon weapon) {
            Predicate<ItemStack> matcher = weapon.mountedAmmoMatcher();
            if (matcher != null) {
                return matcher.test(candidate);
            }
        }
        return true;
    }

    private static ItemStack pullAmmo(ServerLevel level, BlockPos proxyPos, ItemStack buffer, int requested,
                                      Predicate<ItemStack> accepts) {
        int remaining = requested - buffer.getCount();
        if (remaining <= 0) {
            return buffer;
        }
        outer:
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = proxyPos.relative(direction);
            IItemHandler handler = itemHandler(level, neighbor, direction.getOpposite());
            if (handler == null) {
                continue;
            }
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                ItemStack candidate = handler.getStackInSlot(slot);
                if (!accepts.test(candidate)) {
                    continue;
                }
                if (!buffer.isEmpty() && !ItemStack.isSameItemSameComponents(buffer, candidate)) {
                    continue;
                }
                int capacity = buffer.isEmpty()
                        ? candidate.getMaxStackSize()
                        : buffer.getMaxStackSize();
                int space = capacity - buffer.getCount();
                if (space <= 0) {
                    break outer;
                }
                int amount = Math.min(remaining, Math.min(space, candidate.getCount()));
                if (amount <= 0) {
                    continue;
                }
                ItemStack extracted = handler.extractItem(slot, amount, false);
                if (extracted.isEmpty()) {
                    continue;
                }
                if (buffer.isEmpty()) {
                    buffer = extracted.copy();
                } else {
                    buffer.grow(extracted.getCount());
                }
                remaining -= extracted.getCount();
                if (remaining <= 0 || buffer.getCount() >= buffer.getMaxStackSize()) {
                    break outer;
                }
            }
        }
        return buffer;
    }

    /**
     * Convenience overload that updates the walker core's dirty flag.
     */
    public static int reloadFromAdjacent(ServerLevel level, BlockPos proxyPos, WalkerCoreBlockEntity core,
                                         BlockPos handPos, int requested) {
        if (!(core instanceof CombatWalkerAccess access)) {
            return 0;
        }
        WalkerWeaponState state = access.getWeaponState();
        if (state == null) {
            return 0;
        }
        ItemStack before = state.ammoBuffer(handPos);
        int after = reloadFromAdjacent(level, proxyPos, state, handPos, requested);
        if (after != before.getCount() || !ItemStack.matches(before, state.ammoBuffer(handPos))) {
            core.setChanged();
        }
        return after;
    }

    public static int reloadMountedFromAdjacent(ServerLevel level, BlockPos proxyPos, WalkerCoreBlockEntity core,
                                                BlockPos mountedPos, int requested) {
        if (!(core instanceof CombatWalkerAccess access)) {
            return 0;
        }
        WalkerWeaponState state = access.getWeaponState();
        if (state == null) {
            return 0;
        }
        ItemStack before = state.mountedAmmoBuffer(mountedPos);
        int after = reloadMountedFromAdjacent(level, proxyPos, state, mountedPos, requested);
        if (after != before.getCount() || !ItemStack.matches(before, state.mountedAmmoBuffer(mountedPos))) {
            core.setChanged();
        }
        return after;
    }

    /**
     * Removes up to {@code amount} rounds from the hand's ammo buffer.
     * Called by weapon reload/fire logic; does not touch adjacent containers.
     */
    public static ItemStack consumeAmmo(WalkerWeaponState state, BlockPos handPos, int amount) {
        if (state == null || handPos == null || amount <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack buffer = state.ammoBuffer(handPos);
        if (buffer.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack taken = buffer.split(Math.min(amount, buffer.getCount()));
        state.setAmmoBuffer(handPos, buffer);
        return taken;
    }

    public static ItemStack consumeAmmo(WalkerCoreBlockEntity core, BlockPos handPos, int amount) {
        if (!(core instanceof CombatWalkerAccess access)) {
            return ItemStack.EMPTY;
        }
        WalkerWeaponState state = access.getWeaponState();
        if (state == null) {
            return ItemStack.EMPTY;
        }
        ItemStack taken = consumeAmmo(state, handPos, amount);
        if (!taken.isEmpty()) {
            core.setChanged();
        }
        return taken;
    }

    public static ItemStack consumeMountedAmmo(WalkerWeaponState state, BlockPos mountedPos, int amount) {
        if (state == null || mountedPos == null || amount <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack buffer = state.mountedAmmoBuffer(mountedPos);
        if (buffer.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack taken = buffer.split(Math.min(amount, buffer.getCount()));
        state.setMountedAmmoBuffer(mountedPos, buffer);
        return taken;
    }

    public static ItemStack consumeMountedAmmo(WalkerCoreBlockEntity core, BlockPos mountedPos, int amount) {
        if (!(core instanceof CombatWalkerAccess access)) {
            return ItemStack.EMPTY;
        }
        WalkerWeaponState state = access.getWeaponState();
        if (state == null) {
            return ItemStack.EMPTY;
        }
        ItemStack taken = consumeMountedAmmo(state, mountedPos, amount);
        if (!taken.isEmpty()) {
            core.setChanged();
        }
        return taken;
    }

    @Nullable
    public static IItemHandler itemHandler(ServerLevel level, BlockPos pos, Direction side) {
        if (!level.isLoaded(pos)) {
            return null;
        }
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side);
        if (handler != null) {
            return handler;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof Container container) {
            return new InvWrapper(container);
        }
        return null;
    }
}
