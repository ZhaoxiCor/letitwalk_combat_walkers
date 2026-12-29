package com.combatwalkers.mixin;

import com.combatwalkers.missile.GuidanceFuzeCompatibility;
import com.combatwalkers.missile.GuidanceFuzeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import rbasamoyai.createbigcannons.crafting.munition_assembly.MunitionFuzingRecipe;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonCartridgeItem;

@Mixin(MunitionFuzingRecipe.class)
public abstract class MunitionFuzingRecipeMixin {
    @Inject(method = "matches(Lnet/minecraft/world/item/crafting/CraftingInput;Lnet/minecraft/world/level/Level;)Z",
            at = @At("RETURN"), cancellable = true, remap = false)
    private void combatwalkers$restrictGuidanceFuzes(CraftingInput input, Level level,
                                                      CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue()) return;
        ItemStack munition = ItemStack.EMPTY;
        ItemStack fuze = ItemStack.EMPTY;
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.getItem() instanceof GuidanceFuzeItem) fuze = stack;
            else if (stack.getItem() instanceof AutocannonCartridgeItem) munition = stack;
            else if (!stack.isEmpty() && (stack.getItem() instanceof rbasamoyai.createbigcannons.munitions.FuzedItemMunition)) {
                munition = stack;
            }
        }
        if (!fuze.isEmpty() && !GuidanceFuzeCompatibility.isHighExplosiveMunition(munition)) {
            cir.setReturnValue(false);
        }
    }
}
