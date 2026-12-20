package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * A marked block face on a walker sub-level: the target block position and the
 * selected outward face. Positions are Sable sub-level local block positions.
 */
public record FaceRef(BlockPos pos, Direction face) {
    public FaceRef {
        pos = pos.immutable();
    }
}
