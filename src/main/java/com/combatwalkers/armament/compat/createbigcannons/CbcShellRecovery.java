package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

/**
 * Spent-shell recovery for station-fired CBC autocannons (PLAN 6.4).
 *
 * <p>CBC's autocannon {@code fireShot} obtains the spent casing through
 * {@code AutocannonAmmoItem#getSpentItem}. Our contraption mixin redirects
 * that single call: while a sink is armed it first offers the spent stack to
 * the containers adjacent to the walker's current supply proxy and hands the
 * unstored remainder back to CBC, which then spawns its native {@code ItemEntity}
 * at the original eject position, velocity and pickup delay. Nothing is ever
 * extracted first, buffered or duplicated: every inserted item is deducted from
 * the returned remainder, and any failure returns the current remainder.</p>
 *
 * <p>Sinks are plain server-thread callbacks (no ThreadLocal): the station arms
 * one immediately before its synchronous {@code cbw$fireAuthorizedShot()} call
 * and clears it in {@code finally}. Player/native/redstone firing therefore
 * always sees a {@code null} sink and keeps CBC's unmodified drop behaviour.</p>
 */
public final class CbcShellRecovery {
    private CbcShellRecovery() {
    }

    /**
     * Synchronous server-thread callback that tries to store a freshly fired
     * shell. Implementations never mutate the supplied stack.
     */
    @FunctionalInterface
    public interface CbcShellSink {
        /**
         * Attempts to store as much of {@code spent} as possible in the
         * containers adjacent to the current supply proxy.
         *
         * @param spent the non-empty stack CBC obtained from {@code getSpentItem}
         * @return the part that could not be stored ({@link ItemStack#EMPTY} when
         *         everything was stored). Never {@code null}; already stored
         *         items are always deducted from the remainder.
         */
        ItemStack deposit(ItemStack spent);
    }

    /**
     * Creates the sink for one authorized autocannon shot, or returns
     * {@code null} when the walker currently has no valid supply proxy (in
     * which case CBC's native drop path runs untouched).
     */
    @Nullable
    public static CbcShellSink sink(@Nullable ServerLevel level, @Nullable WalkerCoreBlockEntity core,
                                    @Nullable WalkerWeaponState state) {
        if (level == null || core == null || state == null) {
            return null;
        }
        BlockPos proxyPos = CbcOrdnanceSupply.supplyProxy(level, core, state);
        if (proxyPos == null) {
            return null;
        }
        return spent -> deposit(level, core, state, spent);
    }

    /**
     * Offers {@code spent} to the containers adjacent to the walker's current
     * supply proxy. Returns {@code spent} unchanged (as a copy) when no proxy
     * resolves; otherwise the unstored remainder after all six directions and
     * all slots were tried.
     */
    public static ItemStack deposit(ServerLevel level, WalkerCoreBlockEntity core, WalkerWeaponState state,
                                    ItemStack spent) {
        if (spent == null || spent.isEmpty()) {
            return ItemStack.EMPTY;
        }
        BlockPos proxyPos = CbcOrdnanceSupply.supplyProxy(level, core, state);
        if (proxyPos == null) {
            return spent.copy();
        }
        return depositAt(level, proxyPos, spent);
    }

    /**
     * Stores as much of {@code spent} as possible in the six direct neighbours
     * of {@code proxyPos}, in {@link Direction#values()} order and slot order
     * within each container. Handlers are fetched fresh for every neighbour and
     * never cached across ticks. A failing handler stops the walk and returns
     * the remainder that had not been stored yet; items already accepted by
     * earlier slots stay stored and are not returned again.
     */
    public static ItemStack depositAt(@Nullable ServerLevel level, @Nullable BlockPos proxyPos, ItemStack spent) {
        if (spent == null || spent.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack remaining = spent.copy();
        if (level == null || proxyPos == null) {
            return remaining;
        }
        try {
            for (Direction direction : Direction.values()) {
                if (remaining.isEmpty()) {
                    return ItemStack.EMPTY;
                }
                IItemHandler handler = WalkerWeaponSystem.itemHandler(level, proxyPos.relative(direction),
                        direction.getOpposite());
                if (handler == null) {
                    continue;
                }
                int slots = Math.max(0, handler.getSlots());
                for (int slot = 0; slot < slots && !remaining.isEmpty(); slot++) {
                    remaining = insertIntoSlot(handler, slot, remaining);
                }
            }
        } catch (RuntimeException ex) {
            // A throwing container must never swallow shells: give the current
            // remainder back to CBC so it still spawns the native ItemEntity.
            return remaining;
        }
        return remaining;
    }

    private static ItemStack insertIntoSlot(IItemHandler handler, int slot, ItemStack remaining) {
        int before = remaining.getCount();
        if (before <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack simulated = handler.insertItem(slot, remaining.copy(), true);
        int simulatedRemainder = remainderCount(simulated, before);
        if (simulatedRemainder >= before || simulatedRemainder < 0) {
            return remaining; // this slot accepts nothing
        }
        ItemStack after = handler.insertItem(slot, remaining.copy(), false);
        int afterRemainder = remainderCount(after, before);
        if (afterRemainder >= before || afterRemainder < 0) {
            return remaining; // the actual insert accepted nothing
        }
        if (afterRemainder == 0) {
            return ItemStack.EMPTY;
        }
        ItemStack next = after.copy();
        next.setCount(afterRemainder);
        return next;
    }

    /**
     * Remainder count of an insert result. A {@code null} result is treated as
     * "nothing accepted" (the full {@code before} count) so a misbehaving
     * handler can never make shells disappear from the returned remainder.
     */
    private static int remainderCount(@Nullable ItemStack result, int before) {
        if (result == null) {
            return before;
        }
        return result.isEmpty() ? 0 : result.getCount();
    }
}
