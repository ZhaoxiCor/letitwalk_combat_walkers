package com.combatwalkers.missile;

import net.minecraft.world.item.ItemStack;

/** Implemented by the CBC fuze mixin to expose its installed fuze stack. */
public interface GuidanceFuzeAccessor {
    ItemStack cbw$getFuze();
}
