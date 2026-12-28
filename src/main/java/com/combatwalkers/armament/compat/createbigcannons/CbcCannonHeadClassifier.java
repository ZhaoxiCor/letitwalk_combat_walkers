package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.LoadRequirement;
import com.combatwalkers.content.CannonMountInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.cannon_types.CBCCannonContraptionTypes;
import rbasamoyai.createbigcannons.cannon_control.contraption.AbstractMountedCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedBigCannonContraption;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBarrelBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.IAutocannonBlockEntity;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AutocannonBreechBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.material.AutocannonMaterial;
import rbasamoyai.createbigcannons.cannons.autocannon.material.AutocannonMaterialProperties;
import rbasamoyai.createbigcannons.cannons.autocannon.recoil_spring.AutocannonRecoilSpringBlock;
import rbasamoyai.createbigcannons.cannons.big_cannons.BigCannonBlock;
import rbasamoyai.createbigcannons.cannons.big_cannons.breeches.quickfiring_breech.QuickfiringBreechBlock;
import rbasamoyai.createbigcannons.cannons.big_cannons.breeches.quickfiring_breech.QuickfiringBreechBlockEntity;
import rbasamoyai.createbigcannons.cannons.big_cannons.breeches.screw_breech.ScrewBreechBlock;
import rbasamoyai.createbigcannons.cannons.big_cannons.breeches.sliding_breech.SlidingBreechBlock;
import rbasamoyai.createbigcannons.cannons.big_cannons.cannon_end.BigCannonEndBlock;
import rbasamoyai.createbigcannons.cannons.big_cannons.material.BigCannonMaterial;

import java.util.Objects;

/**
 * Built-in CBC cannon heads accepted by the mounted-turret prototype.
 * Drop mortars, handheld autocannons and addon-specific contraptions are
 * deliberately excluded until each has its own behaviour profile.
 *
 * <p>All descriptive fields are derived from the assembled contraption's
 * {@code blocks} snapshot and, for the automatic-loading capability, from the
 * assembled breech block entity. Nothing is read from private contraption
 * fields and nothing is inferred from a block's display name alone.</p>
 */
public final class CbcCannonHeadClassifier {
    /** Namespace of the built-in CBC blocks and materials. */
    public static final String CBC_NAMESPACE = "createbigcannons";
    /** Fallback material id when no cannon block in the snapshot exposes a material. */
    public static final ResourceLocation UNKNOWN_MATERIAL =
            ResourceLocation.fromNamespaceAndPath(CBC_NAMESPACE, "unknown");
    /** Lower bound of a usable autocannon lead speed (PLAN 6.3). */
    public static final double MIN_AUTOCANNON_LEAD_SPEED = 0.1D;

    public enum Family {
        BIG_CANNON,
        AUTOCANNON
    }

    /**
     * Immutable classification of one assembled cannon.
     *
     * <p>The first five components are the legacy accessors kept unchanged for
     * compatibility: {@code mode} no longer drives stations (the station's
     * activation mode comes from its {@code FireAssignment}). {@code load}
     * keeps the original CPU/PG coefficients, charged per CBC
     * {@code barrelTravelled} section for autocannons (barrels and recoil
     * springs after the breech) and per functional barrel block for big
     * cannons.</p>
     *
     * @param family             cannon family
     * @param nativeType         CBC contraption type id
     * @param barrelLength       number of installed functional barrel blocks; this is the factual block
     *                           count and does not include recoil springs. It drives display names and
     *                           the big-cannon load length.
     * @param mode               legacy activation hint only; stations use the FireAssignment mode
     * @param load               CPU / power-grid reservation: autocannon sections counted like CBC
     *                           {@code barrelTravelled}; big cannons per functional barrel block
     * @param materialId         registry id of the cannon material, or {@link #UNKNOWN_MATERIAL}
     * @param chamberCount       installed chamber blocks (big cannons only; always 0 for autocannons)
     * @param muzzleCount        installed cannon-end blocks; 0 for autocannons
     * @param breechCount        installed breech blocks
     * @param recoilSpringCount  installed autocannon recoil springs; 0 for big cannons
     * @param breechKind         breech mechanism classification
     * @param autoLoadable       true only for a quick-firing breech currently on CBC's automatic loading path
     * @param autocannonLeadSpeed muzzle speed in blocks/tick used for lead; 0 when unavailable or for big cannons
     * @param autocannonBarrelTravelled number of consecutive autocannon sections after the breech that CBC's
     *                                  {@code fireShot} counts as {@code barrelTravelled} (barrels, recoil springs
     *                                  and any other {@code IAutocannonBlockEntity} with an empty item behaviour);
     *                                  0 for big cannons or when the assembled breech position is unavailable.
     *                                  This is the input of the CBC muzzle-speed formula and of the
     *                                  autocannon CPU/PG load ({@link #autocannonLoad(int)});
     *                                  {@link #barrelLength} remains the plain barrel-block count for naming.
     */
    public record Head(Family family, ResourceLocation nativeType, int barrelLength, ActivationMode mode,
                       LoadRequirement load, ResourceLocation materialId, int chamberCount, int muzzleCount,
                       int breechCount, int recoilSpringCount, CannonMountInfo.BreechKind breechKind,
                       boolean autoLoadable, double autocannonLeadSpeed, int autocannonBarrelTravelled) {

        public Head {
            Objects.requireNonNull(family, "family");
            Objects.requireNonNull(nativeType, "nativeType");
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(load, "load");
            Objects.requireNonNull(materialId, "materialId");
            Objects.requireNonNull(breechKind, "breechKind");
            if (barrelLength < 0 || chamberCount < 0 || muzzleCount < 0 || breechCount < 0
                    || recoilSpringCount < 0 || autocannonBarrelTravelled < 0) {
                throw new IllegalArgumentException("cannon part counts must not be negative");
            }
            if (!Double.isFinite(autocannonLeadSpeed) || autocannonLeadSpeed < 0.0D) {
                throw new IllegalArgumentException("autocannonLeadSpeed must be finite and non-negative: "
                        + autocannonLeadSpeed);
            }
        }

        /**
         * Legacy five-argument shape kept for source compatibility with older
         * tests and adapters. Descriptive fields are unavailable: the material
         * is {@link #UNKNOWN_MATERIAL}, extra part counts are zero, the breech
         * kind is derived from the family only and no lead speed is known.
         */
        public Head(Family family, ResourceLocation nativeType, int barrelLength, ActivationMode mode,
                    LoadRequirement load) {
            this(family, nativeType, barrelLength, mode, load, UNKNOWN_MATERIAL, 0, 0, 0, 0,
                    family == Family.AUTOCANNON ? CannonMountInfo.BreechKind.AUTOCANNON
                            : CannonMountInfo.BreechKind.UNKNOWN,
                    false, 0.0D, 0);
        }

        /** Alias of {@link #barrelLength()} using the neutral projection's vocabulary. */
        public int barrelCount() {
            return barrelLength;
        }

        /**
         * Segment count used in localized names. An autocannon name counts its
         * installed barrel blocks, its breech block and its recoil spring
         * blocks. A big cannon name counts all installed tail (cannon end),
         * breech, chamber and barrel blocks. Autocannon ballistics and CPU/PG
         * load use {@link #autocannonBarrelTravelled()} (CBC's barrel-section
         * walk) and big-cannon load uses {@link #barrelLength()}, so this
         * display-only count cannot change muzzle lead or load requirements.
         */
        public int displayLength() {
            return family == Family.AUTOCANNON
                    ? barrelLength + breechCount + recoilSpringCount
                    : barrelLength + chamberCount + muzzleCount + breechCount;
        }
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
        if (contraption instanceof MountedBigCannonContraption big) {
            if (big.isDropMortar() || big.getCannonType() != CBCCannonContraptionTypes.BIG_CANNON) {
                return null;
            }
            return classifyBigCannon(big);
        }
        if (contraption instanceof MountedAutocannonContraption auto) {
            if (auto.getCannonType() != CBCCannonContraptionTypes.AUTOCANNON) {
                return null;
            }
            return classifyAutocannon(auto);
        }
        return null;
    }

    private static Head classifyBigCannon(MountedBigCannonContraption big) {
        // Legacy barrel length formula is preserved bit-for-bit: every CBC
        // block whose registry path contains "cannon_barrel".
        int barrelLength = countEffectiveBarrelLength(big);
        int chamberCount = 0;
        int muzzleCount = 0;
        int breechCount = 0;
        BigCannonMaterial material = null;
        CannonMountInfo.BreechKind breechKind = CannonMountInfo.BreechKind.UNKNOWN;
        for (StructureTemplate.StructureBlockInfo info : big.getBlocks().values()) {
            Block block = info.state().getBlock();
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
            boolean cbc = CBC_NAMESPACE.equals(id.getNamespace());
            if (cbc && id.getPath().contains("cannon_chamber")) {
                chamberCount++;
            }
            if (block instanceof BigCannonEndBlock) {
                muzzleCount++;
            }
            if (block instanceof QuickfiringBreechBlock) {
                breechCount++;
                breechKind = CannonMountInfo.BreechKind.QUICKFIRING;
            } else if (block instanceof SlidingBreechBlock) {
                breechCount++;
                if (breechKind != CannonMountInfo.BreechKind.QUICKFIRING) {
                    breechKind = CannonMountInfo.BreechKind.SLIDING;
                }
            } else if (block instanceof ScrewBreechBlock) {
                breechCount++;
                if (breechKind == CannonMountInfo.BreechKind.UNKNOWN) {
                    breechKind = CannonMountInfo.BreechKind.SCREW;
                }
            }
            if (material == null && block instanceof BigCannonBlock cannonBlock) {
                material = cannonBlock.getCannonMaterial();
            }
        }
        ResourceLocation materialId = material == null || material.name() == null
                ? UNKNOWN_MATERIAL : material.name();
        boolean autoLoadable = breechKind == CannonMountInfo.BreechKind.QUICKFIRING
                && quickfiringBreechSupportsAutoLoad(big);
        return new Head(Family.BIG_CANNON, big.getCannonType().getId(), barrelLength, ActivationMode.PRESS,
                bigCannonLoad(barrelLength), materialId, chamberCount, muzzleCount, breechCount, 0,
                breechKind, autoLoadable, 0.0D, 0);
    }

    /**
     * Mirrors CBC's own {@code CannonMountPoint.bigCannonInsert} gate: the
     * breech block entity sits at {@code startPos.relative(initialOrientation.getOpposite())}
     * in {@code presentBlockEntities} and must currently report
     * {@link QuickfiringBreechBlockEntity#canBeAutomaticallyLoaded()}
     * (no loading cooldown, not swung open). Any other breech kind, or a
     * missing/unassembled block entity, is not on the automatic path.
     */
    private static boolean quickfiringBreechSupportsAutoLoad(MountedBigCannonContraption big) {
        BlockPos startPos = big.getStartPos();
        Direction orientation = big.initialOrientation();
        if (startPos == null || orientation == null) {
            return false;
        }
        BlockEntity breech = big.presentBlockEntities.get(startPos.relative(orientation.getOpposite()));
        return breech instanceof QuickfiringBreechBlockEntity quickfiring
                && quickfiring.canBeAutomaticallyLoaded();
    }

    private static Head classifyAutocannon(MountedAutocannonContraption auto) {
        // Display/load length counts installed AutocannonBarrelBlock instances.
        int barrelLength = countEffectiveBarrelLength(auto);
        // CBC fireShot walks every IAutocannonBlockEntity after the breech, so a
        // recoil spring placed next to the breech is one barrelTravelled section
        // for both the muzzle-speed bonus and the spread reduction. Mirror that
        // walk instead of using the plain barrel-block count for ballistics.
        int barrelTravelled = countAutocannonBarrelTravelled(auto);
        int breechCount = 0;
        int recoilSpringCount = 0;
        AutocannonBlock materialSource = null;
        for (StructureTemplate.StructureBlockInfo info : auto.getBlocks().values()) {
            Block block = info.state().getBlock();
            if (materialSource == null && block instanceof AutocannonBlock autocannonBlock) {
                materialSource = autocannonBlock;
            }
            if (block instanceof AutocannonRecoilSpringBlock) {
                recoilSpringCount++;
            } else if (block instanceof AutocannonBreechBlock) {
                breechCount++;
            }
        }
        AutocannonMaterial material = materialSource == null ? null : materialSource.getAutocannonMaterial();
        ResourceLocation materialId = material == null || material.name() == null
                ? UNKNOWN_MATERIAL : material.name();
        double leadSpeed = 0.0D;
        if (material != null) {
            AutocannonMaterialProperties properties = material.properties();
            if (properties != null) {
                leadSpeed = autocannonLeadSpeed(barrelTravelled, properties.baseSpeed(),
                        properties.speedIncreasePerBarrel(), properties.maxSpeedIncreases());
            }
        }
        return new Head(Family.AUTOCANNON, auto.getCannonType().getId(), barrelLength, ActivationMode.HOLD,
                autocannonLoad(barrelTravelled), materialId, 0, 0, breechCount, recoilSpringCount,
                CannonMountInfo.BreechKind.AUTOCANNON, false, leadSpeed, barrelTravelled);
    }

    /**
     * Muzzle speed formula shared with CBC's autocannon {@code fireShot}
     * (PLAN 6.3): {@code max(0.1, baseSpeed + min(barrelTravelled, maxSpeedIncreases) * speedIncreasePerBarrel)}.
     * {@code barrelTravelled} is CBC's section count after the breech: barrels,
     * recoil springs and any other autocannon block entity with an empty item
     * behaviour all count as one section each (see {@link #countAutocannonBarrelTravelled}).
     * Non-positive counts are treated as zero and non-finite inputs
     * yield {@code 0} so callers degrade to the locked target point.
     */
    public static double autocannonLeadSpeed(int barrelTravelled, float baseSpeed, float speedIncreasePerBarrel,
                                             int maxSpeedIncreases) {
        if (!Float.isFinite(baseSpeed) || !Float.isFinite(speedIncreasePerBarrel)) {
            return 0.0D;
        }
        int sections = Math.max(0, barrelTravelled);
        int bonusSections = Math.min(sections, Math.max(0, maxSpeedIncreases));
        double speed = baseSpeed + (double) bonusSections * speedIncreasePerBarrel;
        if (!Double.isFinite(speed) || speed <= 0.0D) {
            return 0.0D;
        }
        return Math.max(MIN_AUTOCANNON_LEAD_SPEED, speed);
    }

    /**
     * Counts installed functional barrel blocks in CBC's assembled snapshot,
     * not stress weight, total contraption size, chambers, breeches, recoil
     * springs or decorations. This factual count drives display names and the
     * big-cannon load length; for autocannons both the muzzle-speed input and
     * the CPU/PG load use
     * {@link #countAutocannonBarrelTravelled(MountedAutocannonContraption)}.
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
            if (CBC_NAMESPACE.equals(id.getNamespace()) && id.getPath().contains("cannon_barrel")) {
                count++;
            }
        }
        return count;
    }

    /**
     * Reproduces the section walk of CBC 5.11.7 {@code MountedAutocannonContraption#fireShot}:
     * start one block in front of the breech ({@code startPos.relative(initialOrientation)})
     * and advance while {@code presentBlockEntities} holds an
     * {@link IAutocannonBlockEntity} whose {@code ItemCannonBehavior} can still
     * take the round. Every traversed section - barrel, recoil spring, or any
     * other autocannon block entity after the breech - counts as one, exactly
     * like CBC's {@code barrelTravelled}. The breech itself is not counted and
     * the walk stops at the first missing, non-autocannon or occupied section.
     */
    public static int countAutocannonBarrelTravelled(MountedAutocannonContraption auto) {
        BlockPos startPos = auto.getStartPos();
        Direction orientation = auto.initialOrientation();
        if (startPos == null || orientation == null) {
            return 0;
        }
        int sections = 0;
        BlockPos cursor = startPos.relative(orientation);
        while (auto.presentBlockEntities.get(cursor) instanceof IAutocannonBlockEntity autocannon) {
            if (!autocannon.cannonBehavior().canLoadItem(ItemStack.EMPTY)) {
                break;
            }
            sections++;
            cursor = cursor.relative(orientation);
        }
        return sections;
    }

    public static LoadRequirement bigCannonLoad(int effectiveLength) {
        int length = Math.max(0, effectiveLength);
        return new LoadRequirement(BIG_BASE_CPU + BIG_CPU_PER_BARREL * length,
                BIG_BASE_PG + BIG_PG_PER_BARREL * length);
    }

    /**
     * CPU/PG load of an autocannon, charged per CBC {@code barrelTravelled}
     * section after the breech (barrel blocks, recoil springs and any other
     * traversable {@code IAutocannonBlockEntity}); the breech itself is not
     * charged, matching {@link #countAutocannonBarrelTravelled}.
     */
    public static LoadRequirement autocannonLoad(int effectiveLength) {
        int length = Math.max(0, effectiveLength);
        return new LoadRequirement(AUTO_BASE_CPU + AUTO_CPU_PER_BARREL * length,
                AUTO_BASE_PG + AUTO_PG_PER_BARREL * length);
    }
}
