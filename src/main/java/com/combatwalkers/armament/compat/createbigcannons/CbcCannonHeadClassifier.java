package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.LoadRequirement;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.cannon_types.CBCCannonContraptionTypes;
import rbasamoyai.createbigcannons.cannon_control.contraption.AbstractMountedCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedBigCannonContraption;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBarrelBlock;

/**
 * Built-in CBC cannon heads accepted by the first mounted-turret prototype.
 * Drop mortars, handheld autocannons and addon-specific contraptions are
 * deliberately excluded until each has its own behaviour profile.
 */
public final class CbcCannonHeadClassifier {
    public enum Family {
        BIG_CANNON,
        AUTOCANNON
    }

    public record Head(Family family, ResourceLocation nativeType, int barrelLength, ActivationMode mode,
                       LoadRequirement load) {
    }

    /*
     * Initial balance values for the controller's 10-point baseline. They are
     * deliberately modest constants; only the policy lives here, not vendor
     * state. Big guns pay per large-chamber barrel segment and single-shot,
     * autocannons pay less per small barrel and use native automatic cadence.
     */
    public static final double BIG_BASE_CPU = 2.0D;
    public static final double BIG_CPU_PER_BARREL = 0.25D;
    public static final double BIG_BASE_PG = 2.0D;
    public static final double BIG_PG_PER_BARREL = 0.50D;
    public static final double AUTO_BASE_CPU = 1.0D;
    public static final double AUTO_CPU_PER_BARREL = 0.10D;
    public static final double AUTO_BASE_PG = 1.0D;
    public static final double AUTO_PG_PER_BARREL = 0.20D;

    private CbcCannonHeadClassifier() {
    }

    @Nullable
    public static Head classify(AbstractMountedCannonContraption contraption) {
        if (!(contraption instanceof MountedBigCannonContraption)
                && !(contraption instanceof MountedAutocannonContraption)) {
            return null;
        }
        int length = countEffectiveBarrelLength(contraption);
        if (contraption instanceof MountedBigCannonContraption big) {
            if (big.isDropMortar() || big.getCannonType() != CBCCannonContraptionTypes.BIG_CANNON) {
                return null;
            }
            return new Head(Family.BIG_CANNON, big.getCannonType().getId(), length, ActivationMode.PRESS,
                    bigCannonLoad(length));
        }
        MountedAutocannonContraption auto = (MountedAutocannonContraption) contraption;
        if (auto.getCannonType() != CBCCannonContraptionTypes.AUTOCANNON) {
            return null;
        }
        return new Head(Family.AUTOCANNON, auto.getCannonType().getId(), length, ActivationMode.HOLD,
                autocannonLoad(length));
    }

    /**
     * Counts installed functional barrel blocks in CBC's assembled snapshot,
     * not stress weight, total contraption size, chambers, breeches, recoil
     * springs or decorations.
     */
    public static int countEffectiveBarrelLength(AbstractMountedCannonContraption contraption) {
        int count = 0;
        if (contraption instanceof MountedAutocannonContraption) {
            for (StructureTemplate.StructureBlockInfo info : contraption.getBlocks().values()) {
                if (info.state().getBlock() instanceof AutocannonBarrelBlock) {
                    count++;
                }
            }
            return count;
        }
        for (StructureTemplate.StructureBlockInfo info : contraption.getBlocks().values()) {
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(info.state().getBlock());
            if ("createbigcannons".equals(id.getNamespace()) && id.getPath().contains("cannon_barrel")) {
                count++;
            }
        }
        return count;
    }

    public static LoadRequirement bigCannonLoad(int effectiveLength) {
        int length = Math.max(0, effectiveLength);
        return new LoadRequirement(BIG_BASE_CPU + BIG_CPU_PER_BARREL * length,
                BIG_BASE_PG + BIG_PG_PER_BARREL * length);
    }

    public static LoadRequirement autocannonLoad(int effectiveLength) {
        int length = Math.max(0, effectiveLength);
        return new LoadRequirement(AUTO_BASE_CPU + AUTO_CPU_PER_BARREL * length,
                AUTO_BASE_PG + AUTO_PG_PER_BARREL * length);
    }
}
