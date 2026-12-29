package com.combatwalkers.missile;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import rbasamoyai.createbigcannons.munitions.big_cannon.he_shell.HEShellBlock;

public final class GuidanceFuzeCompatibility {
    private GuidanceFuzeCompatibility() {
    }

    public static boolean isHighExplosiveMunition(ItemStack stack) {
        return !stack.isEmpty() && Block.byItem(stack.getItem()) instanceof HEShellBlock;
    }
}
