package com.combatwalkers.mixin;

import dev.letitwalk.content.JetMountBlockEntity;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Lets JetMountBlockEntity participate in Sable's native plot actor registry
 * (the same registry let_it_walk's walker core uses), so onboard mount boards
 * can be listed without repeatedly scanning the sub-level bounding box.
 */
@Mixin(JetMountBlockEntity.class)
public abstract class JetMountBlockEntityMixin implements BlockEntitySubLevelActor {
}
