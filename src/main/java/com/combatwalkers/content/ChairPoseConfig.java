package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Resolves the walker driven by a control chair and applies the chair's pose settings.
 * A chair links to its walker through the linkedWalker UUID (or, when unlinked, through
 * the Sable sub-level containing the chair), matching let_it_walk's pilot input routing.
 */
public final class ChairPoseConfig {
    private ChairPoseConfig() {
    }

    public static boolean isTorsoHeightStabilized(@Nullable WalkerCoreBlockEntity core) {
        return core == null || !(core instanceof WalkerPoseAccess access) || access.isTorsoHeightStabilized();
    }

    public static void applyTorsoHeightStabilization(@Nullable WalkerCoreBlockEntity core, boolean enabled) {
        if (core instanceof WalkerPoseAccess access && access.isTorsoHeightStabilized() != enabled) {
            access.setTorsoHeightStabilized(enabled);
            core.syncToClients();
        }
    }

    public static void applyToWalker(ServerLevel level, BlockPos chairPos, @Nullable UUID linkedWalker, boolean enabled) {
        WalkerCoreBlockEntity core = resolveLinkedWalker(level, chairPos, linkedWalker);
        if (core != null) {
            applyTorsoHeightStabilization(core, enabled);
        }
    }

    @Nullable
    public static WalkerCoreBlockEntity resolveLinkedWalker(ServerLevel level, BlockPos chairPos, @Nullable UUID linkedWalker) {
        if (linkedWalker != null) {
            WalkerCoreBlockEntity core = WalkerCoreBlockEntity.linked(level.getServer(), linkedWalker);
            if (core != null && core.isAssembled()) {
                return core;
            }
        }
        SubLevel sub = Sable.HELPER.getContaining(level, chairPos);
        BlockPos corePos = sub != null ? WalkerTracker.coreOf(sub) : null;
        WalkerCoreBlockEntity core = corePos != null ? WalkerCoreBlockEntity.at(level, corePos) : null;
        return core != null && core.isAssembled() ? core : null;
    }
}
