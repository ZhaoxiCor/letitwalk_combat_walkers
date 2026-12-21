package com.combatwalkers.mixin;

import com.combatwalkers.content.WalkerJetEnhancements;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.WalkerPhysics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(WalkerPhysics.class)
public abstract class WalkerPhysicsMixin {
    @Redirect(method = "substep", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;flying:Z",
            opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 0))
    private static boolean cbw$flying0(WalkerCoreBlockEntity be) {
        return WalkerJetEnhancements.isFlying(be);
    }

    @Redirect(method = "substep", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;flying:Z",
            opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 1))
    private static boolean cbw$flying1(WalkerCoreBlockEntity be) {
        return WalkerJetEnhancements.isFlying(be);
    }

    @Redirect(method = "substep", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;flying:Z",
            opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 2))
    private static boolean cbw$flying2(WalkerCoreBlockEntity be) {
        return WalkerJetEnhancements.isFlying(be);
    }

    @Redirect(method = "substep", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;flying:Z",
            opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 3))
    private static boolean cbw$flying3(WalkerCoreBlockEntity be) {
        return WalkerJetEnhancements.isFlying(be);
    }

    @Redirect(method = "substep", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;flying:Z",
            opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 4))
    private static boolean cbw$flying4(WalkerCoreBlockEntity be) {
        return WalkerJetEnhancements.isFlying(be);
    }

    @Redirect(method = "substep", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;flying:Z",
            opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 5))
    private static boolean cbw$flying5(WalkerCoreBlockEntity be) {
        return WalkerJetEnhancements.isFlying(be);
    }

    @Redirect(method = "substep", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;flying:Z",
            opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 6))
    private static boolean cbw$flying6(WalkerCoreBlockEntity be) {
        return WalkerJetEnhancements.isFlying(be);
    }
}
