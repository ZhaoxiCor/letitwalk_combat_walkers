package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Conservation path for ammunition previously pulled into a walker hand.
 * Every ejected stack is first inserted into the acting player's inventory,
 * then offered to containers adjacent to the weapon proxy, and only the
 * remainder that neither accepts is dropped as a normal pickup entity at the
 * proxy's logical world position. The total count is preserved across all
 * three stages.
 */
public final class WalkerWeaponRefund {
    private WalkerWeaponRefund() {
    }

    static boolean returnHand(ServerPlayer player, ServerLevel level, WalkerCoreBlockEntity core,
                              WalkerWeaponState state, BlockPos hand, @Nullable BlockPos proxy) {
        List<ItemStack> contents = state.takeHandContents(hand);
        if (contents.isEmpty()) {
            return false;
        }
        core.setChanged();
        returnToPlayerOrWorld(player, level, proxy, contents);
        return true;
    }

    /** Explicit recovery for old saves and hands removed by non-player edits. */
    static int recoverDetachedHands(ServerPlayer player, ServerLevel level, WalkerCoreBlockEntity core,
                                    WalkerWeaponState state, BlockPos proxy) {
        List<BlockPos> active = WalkerWeaponSystem.liveHands(core);
        int recovered = 0;
        for (BlockPos pos : state.handPositions()) {
            if (active.contains(pos)) {
                continue;
            }
            // A hand may be present but not currently assigned a left/right slot.
            if (WalkerWeaponSystem.isOwnWalkerBlock(core, level, pos)
                    && (!level.isLoaded(pos) || level.getBlockState(pos).getBlock() instanceof WalkerHandBlock)) {
                continue;
            }
            if (returnHand(player, level, core, state, pos, proxy)) {
                recovered++;
            }
        }
        return recovered;
    }

    public static void returnToPlayerOrWorld(@Nullable ServerPlayer player, ServerLevel level,
                                             @Nullable BlockPos proxyPos, List<ItemStack> stacks) {
        if (level == null || stacks == null) {
            return;
        }
        for (ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            ItemStack remaining = stack.copy();
            if (player != null && player.level() == level) {
                remaining = insertIntoPlayer(player, remaining);
            }
            if (!remaining.isEmpty() && proxyPos != null) {
                remaining = insertAdjacent(level, proxyPos, remaining);
            }
            if (!remaining.isEmpty()) {
                drop(level, player, proxyPos, remaining);
            }
        }
    }

    private static ItemStack insertIntoPlayer(ServerPlayer player, ItemStack stack) {
        ItemStack remaining = stack.copy();
        try {
            player.getInventory().add(remaining);
        } catch (RuntimeException ex) {
            // Inventory.add mutates the passed stack as it fills slots. Keep
            // whatever it did not consume so the remainder can still go to a
            // container or the world.
        }
        return remaining.isEmpty() ? ItemStack.EMPTY : remaining.copy();
    }

    private static ItemStack insertAdjacent(ServerLevel level, BlockPos proxyPos, ItemStack stack) {
        ItemStack remaining = stack.copy();
        for (Direction direction : Direction.values()) {
            if (remaining.isEmpty()) {
                break;
            }
            BlockPos neighbor = proxyPos.relative(direction);
            IItemHandler handler;
            try {
                handler = WalkerWeaponSystem.itemHandler(level, neighbor, direction.getOpposite());
            } catch (RuntimeException ex) {
                handler = null;
            }
            if (handler == null) {
                continue;
            }
            int slots;
            try {
                slots = handler.getSlots();
            } catch (RuntimeException ex) {
                continue;
            }
            for (int slot = 0; slot < slots && !remaining.isEmpty(); slot++) {
                try {
                    ItemStack rejected = handler.insertItem(slot, remaining.copy(), false);
                    if (rejected == null || rejected.isEmpty()) {
                        remaining = ItemStack.EMPTY;
                    } else if (rejected.getCount() < remaining.getCount()) {
                        remaining = rejected.copy();
                    }
                } catch (RuntimeException ex) {
                    // A throwing capability must not lose the stack; try the
                    // next container/slot and ultimately the world drop.
                }
            }
        }
        return remaining;
    }

    private static void drop(ServerLevel level, @Nullable ServerPlayer player, @Nullable BlockPos proxyPos,
                             ItemStack stack) {
        Vec3 position = dropPosition(level, player, proxyPos);
        ItemEntity entity = new ItemEntity(level, position.x, position.y, position.z, stack.copy());
        entity.setDefaultPickUpDelay();
        if (!level.addFreshEntity(entity) && player != null) {
            // Extremely defensive fallback: a vanilla player toss uses the
            // normal pickup path and still never voids the remainder.
            player.drop(stack.copy(), false);
        }
    }

    private static Vec3 dropPosition(ServerLevel level, @Nullable ServerPlayer player, @Nullable BlockPos proxyPos) {
        if (proxyPos != null) {
            Vec3 local = Vec3.atCenterOf(proxyPos);
            try {
                SubLevel sub = Sable.HELPER.getContaining(level, proxyPos);
                if (sub != null && !sub.isRemoved()) {
                    return sub.logicalPose().transformPosition(local);
                }
            } catch (RuntimeException ex) {
                // Fall through to the plain level coordinates.
            }
            return local;
        }
        return player != null ? player.position().add(0.0D, 0.5D, 0.0D) : Vec3.ZERO;
    }
}
