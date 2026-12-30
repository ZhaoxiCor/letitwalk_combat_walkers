package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonHeadClassifier;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStation;
import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyBlockEntity;
import com.combatwalkers.armament.compat.createbigcannons.CbcOrdnanceSupply;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerWeaponProxyBlockEntity;
import com.combatwalkers.content.WalkerWeaponState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.demo.DemoWalkers;
import dev.letitwalk.walker.WalkerAssembler;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlock;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedBigCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;
import rbasamoyai.createbigcannons.cannons.big_cannons.BigCannonBehavior;
import rbasamoyai.createbigcannons.cannons.big_cannons.BigCannonBlock;
import rbasamoyai.createbigcannons.cannons.big_cannons.IBigCannonBlockEntity;
import rbasamoyai.createbigcannons.cannons.big_cannons.breeches.quickfiring_breech.CannonMountPoint;
import rbasamoyai.createbigcannons.cannons.big_cannons.breeches.quickfiring_breech.QuickfiringBreechBlockEntity;
import rbasamoyai.createbigcannons.cannons.big_cannons.breeches.screw_breech.ScrewBreechBlock;
import rbasamoyai.createbigcannons.munitions.big_cannon.AbstractBigCannonProjectile;
import rbasamoyai.createbigcannons.munitions.big_cannon.ProjectileBlock;
import rbasamoyai.createbigcannons.munitions.big_cannon.propellant.BigCartridgeBlock;
import rbasamoyai.createbigcannons.munitions.big_cannon.propellant.BigCartridgeBlockItem;
import rbasamoyai.createbigcannons.munitions.big_cannon.propellant.PowderChargeBlock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * S6 big-cannon auto-loading tests (PLAN 6.4 / S6).
 *
 * <p>The plain-world tests assemble a real CBC cannon mount with cast-iron
 * barrels, chamber and breech (quick-firing or sliding) and drive the
 * production {@link CbcOrdnanceSupply} transactions against a real chest
 * placed next to an explicit supply endpoint. They cover the projectile
 * filter (empty / exact components, count ignored), the explicit propellant
 * filter (empty disables propellant; exact charged big-cartridge power level
 * or powder charge; components and count rules), empty cartridges and
 * unmatched projectiles, CBC's loading cooldown, two-stage proxy loading for
 * sliding and screw breeches, the rollback/drop path through a controlled
 * source handler, CBC's native {@code bigCannonInsert} return semantics, and
 * real firing on both native and direct-loaded breeches: the engine extracts
 * CBC's spent zero-power cartridge immediately into the adjacent chest (or a
 * visible drop when no container accepts it) and loads/fires the next round.
 * The same test assembly covers powder propellant on a quick-firing breech.</p>
 *
 * <p>The last test uses the same real assembled Sable walker hull as
 * {@code CbcCannonOrdnanceGameTests}, a real weapon proxy with an adjacent
 * chest and drives the production {@code ArmamentCoordinator} plus the CBC
 * mount/contraption ticks: nothing is supplied while the trigger is released
 * or the fire control is locked, and holding the trigger auto-loads one
 * projectile, then the filtered positive cartridge, fires natively, recovers
 * each spent cartridge immediately, and auto-loads a second projectile and
 * cartridge that fire again. After release it must still finish chambering the
 * next complete round without firing or consuming further items.</p>
 *
 * <p>Note on CBC's cartridge block state: {@code BigCartridgeBlock#getHandloadingInfo}
 * (used by {@code bigCannonInsert}) creates the default state with only FACING
 * set, so a hand-loaded cartridge inside a chamber is
 * {@code big_cartridge[filled=false]} whose propellant lives in the
 * {@code Power} block-entity tag. {@code FILLED} is only set by ordinary block
 * placement. These tests therefore assert the native chamber state (block +
 * stored power) rather than a {@code filled=true} state CBC never produces on
 * this path.</p>
 *
 * <p>CBC 5.11.7's {@code bigCannonInsert} return value is a remainder only
 * when it is non-empty with the same item and components as the single input.
 * Over a fired chamber it returns the displaced old cartridge (also from
 * simulation), which is a successful load with a by-product, not a refusal.
 * {@link CbcOrdnanceSupply#bigCannonInsertAccepted} encodes that rule.</p>
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CbcCannonAutoLoadGameTests {
    private static final String CBC = "createbigcannons";

    private CbcCannonAutoLoadGameTests() {
    }

    /** Real assembled big cannon on a real cannon mount, plus its classification. */
    private record Rig(CannonMountBlockEntity mount, MountedBigCannonContraption big,
                       PitchOrientedContraptionEntity entity, @Nullable QuickfiringBreechBlockEntity breech,
                       CbcCannonHeadClassifier.Head head, BlockPos mountPos) {
    }

    // ------------------------------------------------------------------
    // Test 1: filtered projectile, loading cooldown, then positive cartridge
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_big_cannon_load")
    public static void realQuickfiringBigCannonLoadsFilteredProjectileThenPositiveCartridge(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Rig rig = assembleRig(h, "cast_iron", "cast_iron_quickfiring_breech");
        if (rig == null) {
            return;
        }
        if (rig.head().family() != CbcCannonHeadClassifier.Family.BIG_CANNON
                || rig.head().breechKind() != CannonMountInfo.BreechKind.QUICKFIRING
                || !rig.head().autoLoadable() || rig.head().barrelLength() != 2
                || rig.head().chamberCount() != 1 || rig.head().muzzleCount() != 0
                || rig.head().breechCount() != 1 || rig.breech() == null
                || !rig.breech().canBeAutomaticallyLoaded()) {
            h.fail("real quick-firing big cannon fixture is not classified/ready for auto-loading: " + rig.head());
            return;
        }
        Item apShot = cbcItem("ap_shot");
        Item solidShot = cbcItem("solid_shot");
        Item cartridge = cbcItem("big_cartridge");
        if (!(Block.byItem(solidShot) instanceof ProjectileBlock) || !(Block.byItem(apShot) instanceof ProjectileBlock)
                || !(Block.byItem(cartridge) instanceof BigCartridgeBlock)) {
            h.fail("CBC 5.11.7 item/block fixture mismatch for solid_shot/ap_shot/big_cartridge");
            return;
        }
        ItemStack plainSolid = new ItemStack(solidShot, 1);
        ItemStack emptyPower0 = BigCartridgeBlockItem.getWithPower(0);
        ItemStack positive = BigCartridgeBlockItem.getWithPower(2);
        ItemStack plainCartridge = new ItemStack(cartridge, 2);
        if (!CbcOrdnanceSupply.isPositiveBigCartridge(positive)
                || CbcOrdnanceSupply.isPositiveBigCartridge(emptyPower0)
                || CbcOrdnanceSupply.isPositiveBigCartridge(new ItemStack(cartridge))) {
            h.fail("cartridge rule must accept only positive-power big cartridges");
            return;
        }
        BlockPos proxyPos = rig.mountPos().offset(3, 0, 3);
        ChestBlockEntity chest = placeChest(level, proxyPos.east());
        if (chest == null) {
            h.fail("could not place the supply chest adjacent to the test proxy endpoint at " + proxyPos.east());
            return;
        }
        chest.setItem(0, new ItemStack(apShot, 5));          // legal projectile, wrong for the filter
        chest.setItem(1, emptyPower0.copyWithCount(2));      // spent cartridge with POWER=0
        chest.setItem(2, new ItemStack(solidShot, 3));       // filter target
        chest.setItem(3, positive.copyWithCount(4));         // positive cartridge
        chest.setItem(4, plainCartridge.copy());             // plain cartridge, no POWER component
        chest.setItem(5, new ItemStack(Items.STICK, 8));     // non-ammunition
        chest.setChanged();
        ItemStack filter = new ItemStack(solidShot, 1);
        ItemStack propellantFilter = positive.copyWithCount(1);

        // ---- Transaction 1: only the filtered projectile is deducted and loaded.
        int first = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(), filter,
                propellantFilter);
        boolean firstOk = first == 1
                && countItem(chest, apShot) == 5
                && countMatching(chest, plainSolid) == 2
                && countMatching(chest, emptyPower0) == 2
                && countMatching(chest, positive) == 4
                && countMatching(chest, plainCartridge) == 2
                && countItem(chest, Items.STICK) == 8
                && blockOf(chamberInfo(rig.big())) == Block.byItem(solidShot)
                && isAir(forwardInfo(rig.big()))
                && !rig.breech().canBeAutomaticallyLoaded();
        if (!firstOk) {
            h.fail("first big cannon transaction must load exactly one filtered projectile: result=" + first
                    + " chamber=" + blockName(chamberInfo(rig.big())) + " forward=" + blockName(forwardInfo(rig.big()))
                    + " ap=" + countItem(chest, apShot) + " solid=" + countMatching(chest, plainSolid)
                    + " empty=" + countMatching(chest, emptyPower0) + " positive=" + countMatching(chest, positive)
                    + " plain=" + countMatching(chest, plainCartridge) + " sticks=" + countItem(chest, Items.STICK)
                    + " ready=" + rig.breech().canBeAutomaticallyLoaded());
            return;
        }

        // ---- CBC's own loading cooldown: an immediate second call is refused without deducting anything.
        int cooling = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(), filter,
                propellantFilter);
        if (cooling != 0 || countMatching(chest, plainSolid) != 2 || countMatching(chest, positive) != 4
                || countMatching(chest, emptyPower0) != 2 || countMatching(chest, plainCartridge) != 2
                || countItem(chest, apShot) != 5 || countItem(chest, Items.STICK) != 8
                || blockOf(chamberInfo(rig.big())) != Block.byItem(solidShot) || !isAir(forwardInfo(rig.big()))) {
            h.fail("a cooling quick-firing breech must refuse the next transaction with zero deduction: result=" + cooling
                    + " solid=" + countMatching(chest, plainSolid) + " positive=" + countMatching(chest, positive));
            return;
        }

        // ---- Drain CBC's loading cooldown through its animation tick.
        if (!finishCbcLoadingCooldown(rig.breech())) {
            h.fail("quick-firing breech did not leave its loading cooldown");
            return;
        }

        // ---- Transaction 2: a positive cartridge is taken although the projectile filter names another item.
        int second = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(), filter,
                propellantFilter);
        StructureTemplate.StructureBlockInfo loadedCartridge = chamberInfo(rig.big());
        boolean secondOk = second == 1
                && countMatching(chest, plainSolid) == 2
                && countMatching(chest, emptyPower0) == 2
                && countMatching(chest, positive) == 3
                && countMatching(chest, plainCartridge) == 2
                && countItem(chest, apShot) == 5
                && countItem(chest, Items.STICK) == 8
                && loadedCartridge != null
                && loadedCartridge.state().getBlock() == Block.byItem(cartridge)
                && !loadedCartridge.state().getValue(BigCartridgeBlock.FILLED)
                && Math.abs(BigCartridgeBlock.getPowerFromData(loadedCartridge) - 2.0F) < 1.0E-4F
                && blockOf(forwardInfo(rig.big())) == Block.byItem(solidShot)
                && !rig.breech().canBeAutomaticallyLoaded();
        if (!secondOk) {
            h.fail("second big cannon transaction must load one positive cartridge ahead of CBC's cooldown,"
                    + " skipping empty/plain cartridges and ignoring the projectile filter: result=" + second
                    + " chamber=" + blockName(loadedCartridge) + " forward=" + blockName(forwardInfo(rig.big()))
                    + " solid=" + countMatching(chest, plainSolid) + " empty=" + countMatching(chest, emptyPower0)
                    + " positive=" + countMatching(chest, positive) + " plain=" + countMatching(chest, plainCartridge)
                    + " power=" + (loadedCartridge == null ? -1.0F : BigCartridgeBlock.getPowerFromData(loadedCartridge)));
            return;
        }

        // ---- A fully loaded chamber refuses a third load without deducting anything.
        if (!finishCbcLoadingCooldown(rig.breech())) {
            h.fail("quick-firing breech did not leave its second loading cooldown");
            return;
        }
        int full = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(), filter,
                propellantFilter);
        if (full != 0 || countMatching(chest, plainSolid) != 2 || countMatching(chest, positive) != 3
                || countMatching(chest, emptyPower0) != 2 || countMatching(chest, plainCartridge) != 2
                || countItem(chest, apShot) != 5 || countItem(chest, Items.STICK) != 8
                || blockOf(chamberInfo(rig.big())) != Block.byItem(cartridge)
                || blockOf(forwardInfo(rig.big())) != Block.byItem(solidShot)) {
            h.fail("a fully loaded big cannon must refuse further auto-loading without deduction: result=" + full
                    + " solid=" + countMatching(chest, plainSolid) + " positive=" + countMatching(chest, positive)
                    + " chamber=" + blockName(chamberInfo(rig.big())) + " forward=" + blockName(forwardInfo(rig.big())));
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Test 1b: explicit propellant filter, exact power level, powder charge
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_big_cannon_load")
    public static void bigCannonPropellantFilterIsExplicitExactAndSupportsPowderCharge(GameTestHelper h) {
        Rig rig = assembleRig(h, "cast_iron", "cast_iron_quickfiring_breech");
        if (rig == null) {
            return;
        }
        ServerLevel level = h.getLevel();
        MountedBigCannonContraption big = rig.big();
        PitchOrientedContraptionEntity entity = rig.entity();
        Item solidShot = cbcItem("solid_shot");
        Item cartridge = cbcItem("big_cartridge");
        Item powderCharge = cbcItem("powder_charge");
        ItemStack positiveTwo = BigCartridgeBlockItem.getWithPower(2);
        ItemStack positiveOne = BigCartridgeBlockItem.getWithPower(1);
        ItemStack powder = new ItemStack(powderCharge, 2);
        if (!(Block.byItem(powderCharge) instanceof PowderChargeBlock)) {
            h.fail("CBC powder_charge is not a PowderChargeBlock in the pinned fixture");
            return;
        }
        boolean rules = CbcOrdnanceSupply.isPositiveBigCannonPropellant(positiveTwo)
                && CbcOrdnanceSupply.isPositiveBigCannonPropellant(positiveOne)
                && CbcOrdnanceSupply.isPositiveBigCannonPropellant(powder)
                && !CbcOrdnanceSupply.isPositiveBigCannonPropellant(BigCartridgeBlockItem.getWithPower(0))
                && !CbcOrdnanceSupply.isPositiveBigCannonPropellant(new ItemStack(cartridge))
                && !CbcOrdnanceSupply.isPositiveBigCannonPropellant(new ItemStack(solidShot))
                && !CbcOrdnanceSupply.isPositiveBigCannonPropellant(new ItemStack(Items.STICK))
                && !CbcOrdnanceSupply.isPositiveBigCannonPropellant(ItemStack.EMPTY)
                && CbcOrdnanceSupply.matchesBigCannonPropellantFilter(positiveTwo.copyWithCount(7),
                positiveTwo.copyWithCount(1))
                && !CbcOrdnanceSupply.matchesBigCannonPropellantFilter(positiveOne.copyWithCount(2),
                positiveTwo.copyWithCount(1))
                && !CbcOrdnanceSupply.matchesBigCannonPropellantFilter(powder.copyWithCount(1),
                positiveTwo.copyWithCount(1))
                && CbcOrdnanceSupply.matchesBigCannonPropellantFilter(powder.copyWithCount(5), powder.copyWithCount(1))
                && !CbcOrdnanceSupply.matchesBigCannonPropellantFilter(positiveTwo, new ItemStack(cartridge))
                && !CbcOrdnanceSupply.matchesBigCannonPropellantFilter(positiveTwo, ItemStack.EMPTY)
                && !CbcOrdnanceSupply.matchesBigCannonPropellantFilter(new ItemStack(solidShot), ItemStack.EMPTY)
                && CbcOrdnanceSupply.isPositiveBigCartridge(positiveTwo);
        if (!rules) {
            h.fail("propellant candidate/filter rules must require an explicit exact positive propellant match");
            return;
        }
        BlockPos proxyPos = rig.mountPos().offset(3, 0, 7);
        ChestBlockEntity chest = placeChest(level, proxyPos.east());
        if (chest == null) {
            h.fail("could not place propellant-filter supply chest at " + proxyPos.east());
            return;
        }
        chest.setItem(0, new ItemStack(solidShot, 5));
        chest.setItem(1, positiveTwo.copyWithCount(3));
        chest.setItem(2, positiveOne.copyWithCount(3));
        chest.setItem(3, powder.copyWithCount(3));
        chest.setItem(4, BigCartridgeBlockItem.getWithPower(0).copyWithCount(2));
        chest.setChanged();
        ItemStack projectileFilter = new ItemStack(solidShot, 1);
        ItemStack filterTwo = positiveTwo.copyWithCount(1);
        ItemStack filterOne = positiveOne.copyWithCount(1);
        ItemStack filterPowder = powder.copyWithCount(1);

        // Empty propellant filter: projectile loads normally, but no propellant is selected.
        int onlyProjectile = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, big, entity, projectileFilter,
                ItemStack.EMPTY);
        if (onlyProjectile != 1 || blockOf(chamberInfo(big)) != Block.byItem(solidShot)
                || countMatching(chest, new ItemStack(solidShot, 1)) != 4
                || countMatching(chest, positiveTwo.copyWithCount(1)) != 3
                || countMatching(chest, positiveOne.copyWithCount(1)) != 3
                || countItem(chest, powderCharge) != 3 || countPowerZeroCartridges(chest) != 2) {
            h.fail("empty propellant filter must load only the projectile and leave every propellant untouched: result="
                    + onlyProjectile + " chamber=" + blockName(chamberInfo(big))
                    + " powder=" + countItem(chest, powderCharge));
            return;
        }
        if (!finishCbcLoadingCooldown(rig.breech())) {
            h.fail("quick-firing breech did not leave its projectile loading cooldown");
            return;
        }

        // Exact big-cartridge choice: power 1 matches only power 1; power 2 and powder stay in the chest.
        int loadedOne = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, big, entity, projectileFilter, filterOne);
        if (loadedOne != 1 || !isLoadedCartridge(big, cartridge, 1.0F)
                || countMatching(chest, positiveTwo.copyWithCount(1)) != 3
                || countMatching(chest, positiveOne.copyWithCount(1)) != 2
                || countItem(chest, powderCharge) != 3 || blockOf(forwardInfo(big)) != Block.byItem(solidShot)
                || !CbcOrdnanceSupply.bigCannonRoundLoaded(big)) {
            h.fail("explicit big-cartridge power filter must load only the exact matching power level: result="
                    + loadedOne + " chamber=" + blockName(chamberInfo(big))
                    + " power1=" + countMatching(chest, positiveOne.copyWithCount(1))
                    + " power2=" + countMatching(chest, positiveTwo.copyWithCount(1))
                    + " powder=" + countItem(chest, powderCharge));
            return;
        }

        // Fire: CBC leaves a zero-power big-cartridge casing seated. Recover it immediately.
        big.fireShot(level, entity);
        if (!isSpentCartridgeChamber(big, cartridge) || CbcOrdnanceSupply.bigCannonRoundLoaded(big)
                || !CbcOrdnanceSupply.recoverSpentBigCartridge(level, proxyPos, big, entity)) {
            h.fail("fired powder-1 big cartridge must leave and then release a recoverable spent casing: chamber="
                    + blockName(chamberInfo(big)) + " loaded=" + CbcOrdnanceSupply.bigCannonRoundLoaded(big));
            return;
        }
        if (!isAir(chamberInfo(big)) || countPowerZeroCartridges(chest) != 3 || countMatching(chest, filterOne) != 2) {
            h.fail("recovered big-cartridge casing must be deposited in the adjacent chest while the chamber clears: "
                    + "chamber=" + blockName(chamberInfo(big)) + " casings=" + countPowerZeroCartridges(chest));
            return;
        }

        // Powder-charge choice on the same quick-firing breech: projectile via native path, propellant via
        // CBC's public two-stage loadCartridge path because bigCannonInsert has no powder branch.
        if (!finishCbcLoadingCooldown(rig.breech())) {
            h.fail("quick-firing breech did not leave its post-shot cooldown");
            return;
        }
        int nextProjectile = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, big, entity, projectileFilter,
                filterPowder);
        if (nextProjectile != 1 || blockOf(chamberInfo(big)) != Block.byItem(solidShot)
                || countItem(chest, powderCharge) != 3 || !finishCbcLoadingCooldown(rig.breech())) {
            h.fail("quick-firing projectile stage before a powder charge failed: result=" + nextProjectile
                    + " chamber=" + blockName(chamberInfo(big)) + " powder=" + countItem(chest, powderCharge));
            return;
        }
        int loadedPowder = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, big, entity, projectileFilter,
                filterPowder);
        if (loadedPowder != 1 || blockOf(chamberInfo(big)) != Block.byItem(powderCharge)
                || blockOf(forwardInfo(big)) != Block.byItem(solidShot) || countItem(chest, powderCharge) != 2
                || countMatching(chest, positiveTwo.copyWithCount(1)) != 3
                || countMatching(chest, positiveOne.copyWithCount(1)) != 2
                || !CbcOrdnanceSupply.bigCannonRoundLoaded(big)) {
            h.fail("explicit powder-charge filter must load only powder behind the projectile: result=" + loadedPowder
                    + " chamber=" + blockName(chamberInfo(big)) + " forward=" + blockName(forwardInfo(big))
                    + " powder=" + countItem(chest, powderCharge) + " power2="
                    + countMatching(chest, positiveTwo.copyWithCount(1)));
            return;
        }
        int spawnedBeforePowderShot = level.getEntitiesOfClass(AbstractBigCannonProjectile.class,
                new AABB(rig.mountPos()).inflate(64.0D)).size();
        big.fireShot(level, entity);
        int spawnedAfterPowderShot = level.getEntitiesOfClass(AbstractBigCannonProjectile.class,
                new AABB(rig.mountPos()).inflate(64.0D)).size();
        if (spawnedAfterPowderShot <= spawnedBeforePowderShot || !isAir(chamberInfo(big))
                || CbcOrdnanceSupply.bigCannonRoundLoaded(big)
                || CbcOrdnanceSupply.recoverSpentBigCartridge(level, proxyPos, big, entity)
                || countPowerZeroCartridges(chest) != 3 || countItem(chest, powderCharge) != 2) {
            h.fail("powder-charge shot must fire, consume the powder and leave no big-cartridge casing: spawned="
                    + spawnedBeforePowderShot + "->" + spawnedAfterPowderShot + " chamber="
                    + blockName(chamberInfo(big)) + " casings=" + countPowerZeroCartridges(chest)
                    + " powder=" + countItem(chest, powderCharge));
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Test 2: filter rules (exact components, count ignored, empty = any projectile)
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_big_cannon_load")
    public static void bigCannonProjectileFilterIsExactByComponentsAndIgnoresCount(GameTestHelper h) {
        Rig rig = assembleRig(h, "cast_iron", "cast_iron_quickfiring_breech");
        if (rig == null) {
            return;
        }
        ServerLevel level = h.getLevel();
        Item solidShot = cbcItem("solid_shot");
        Item apShot = cbcItem("ap_shot");
        Item cartridge = cbcItem("big_cartridge");
        ItemStack positive = BigCartridgeBlockItem.getWithPower(2);
        ItemStack named = named(new ItemStack(solidShot, 2), "combatwalkers_filtered_shot");
        boolean rules = CbcOrdnanceSupply.matchesBigCannonProjectileFilter(new ItemStack(solidShot), ItemStack.EMPTY)
                && CbcOrdnanceSupply.matchesBigCannonProjectileFilter(new ItemStack(apShot), ItemStack.EMPTY)
                && !CbcOrdnanceSupply.matchesBigCannonProjectileFilter(new ItemStack(cartridge), ItemStack.EMPTY)
                && !CbcOrdnanceSupply.matchesBigCannonProjectileFilter(positive, ItemStack.EMPTY)
                && !CbcOrdnanceSupply.matchesBigCannonProjectileFilter(new ItemStack(Items.STICK), ItemStack.EMPTY)
                && !CbcOrdnanceSupply.matchesBigCannonProjectileFilter(new ItemStack(solidShot), named)
                && !CbcOrdnanceSupply.matchesBigCannonProjectileFilter(new ItemStack(apShot), named)
                && CbcOrdnanceSupply.matchesBigCannonProjectileFilter(named.copyWithCount(1), named.copyWithCount(7))
                && !CbcOrdnanceSupply.matchesBigCannonProjectileFilter(positive, named)
                && CbcOrdnanceSupply.isPositiveBigCartridge(positive)
                && !CbcOrdnanceSupply.isPositiveBigCartridge(BigCartridgeBlockItem.getWithPower(0))
                && !CbcOrdnanceSupply.isPositiveBigCartridge(new ItemStack(cartridge))
                && !CbcOrdnanceSupply.isPositiveBigCartridge(new ItemStack(Items.STICK));
        if (!rules) {
            h.fail("big cannon projectile filter / positive cartridge rules are wrong");
            return;
        }
        BlockPos proxyPos = rig.mountPos().offset(3, 0, 4);
        ChestBlockEntity chest = placeChest(level, proxyPos.east());
        if (chest == null) {
            h.fail("could not place the component-filter supply chest at " + proxyPos.east());
            return;
        }
        chest.setItem(0, new ItemStack(solidShot, 2));       // plain: different components from the named filter
        chest.setItem(1, named.copyWithCount(2));            // exact target, count must be ignored
        chest.setItem(2, new ItemStack(apShot, 2));          // other projectile type
        chest.setItem(3, positive.copyWithCount(1));         // cartridge: never a projectile candidate
        chest.setItem(4, new ItemStack(Items.STICK, 4));
        chest.setChanged();
        ItemStack plainSolid = new ItemStack(solidShot, 1);
        // The incoming filter carries count 7; only item + components may decide the match.
        int loaded = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(),
                named.copyWithCount(7), positive.copyWithCount(1));
        if (loaded != 1 || countMatching(chest, named.copyWithCount(1)) != 1 || countMatching(chest, plainSolid) != 2
                || countItem(chest, apShot) != 2 || countMatching(chest, positive) != 1 || countItem(chest, Items.STICK) != 4
                || blockOf(chamberInfo(rig.big())) != Block.byItem(solidShot) || !isAir(forwardInfo(rig.big()))) {
            h.fail("exact-component projectile filter must consume one matching named projectile only: result=" + loaded
                    + " named=" + countMatching(chest, named.copyWithCount(1)) + " plain=" + countMatching(chest, plainSolid)
                    + " ap=" + countItem(chest, apShot) + " positive=" + countMatching(chest, positive)
                    + " sticks=" + countItem(chest, Items.STICK) + " chamber=" + blockName(chamberInfo(rig.big())));
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Test 3: refusals never deduct (wrong filter, empty cartridge, cartridge without projectile)
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_big_cannon_load")
    public static void bigCannonAutoLoadNeverDeductsOnFilterMissEmptyCartridgeOrMissingProjectile(GameTestHelper h) {
        Rig rig = assembleRig(h, "cast_iron", "cast_iron_quickfiring_breech");
        if (rig == null) {
            return;
        }
        ServerLevel level = h.getLevel();
        BlockPos proxyPos = rig.mountPos().offset(3, 0, 5);
        ChestBlockEntity chest = placeChest(level, proxyPos.east());
        if (chest == null) {
            h.fail("could not place the refusal supply chest at " + proxyPos.east());
            return;
        }
        Item apShot = cbcItem("ap_shot");
        Item solidShot = cbcItem("solid_shot");
        Item cartridgeItem = cbcItem("big_cartridge");
        ItemStack plainSolid = new ItemStack(solidShot, 1);
        ItemStack emptyPower0 = BigCartridgeBlockItem.getWithPower(0);
        ItemStack positive = BigCartridgeBlockItem.getWithPower(2);
        ItemStack plain = new ItemStack(cartridgeItem, 2);
        chest.setItem(0, new ItemStack(apShot, 4));
        chest.setItem(1, emptyPower0.copyWithCount(3));
        chest.setItem(2, plain.copy());
        chest.setItem(3, new ItemStack(Items.STICK, 5));
        chest.setChanged();
        ItemStack matchFilter = new ItemStack(solidShot, 1);
        ItemStack propellantFilter = positive.copyWithCount(1);

        // Phase 1: a valid projectile refused by the filter; empty/plain cartridges are not propellant.
        int p1 = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(), matchFilter,
                propellantFilter);
        if (p1 != 0 || countItem(chest, apShot) != 4 || countMatching(chest, emptyPower0) != 3
                || countMatching(chest, plain) != 2 || countItem(chest, Items.STICK) != 5
                || !isAir(chamberInfo(rig.big())) || !rig.breech().canBeAutomaticallyLoaded()) {
            h.fail("wrong-filter projectile and empty/plain cartridges must be refused with zero deduction: result=" + p1
                    + " ap=" + countItem(chest, apShot) + " empty=" + countMatching(chest, emptyPower0)
                    + " plain=" + countMatching(chest, plain) + " sticks=" + countItem(chest, Items.STICK)
                    + " chamber=" + blockName(chamberInfo(rig.big())) + " ready=" + rig.breech().canBeAutomaticallyLoaded());
            return;
        }

        // Phase 2: positive cartridges alone (no projectile in the chamber and none matching the filter).
        chest.setItem(4, positive.copyWithCount(2));
        chest.setChanged();
        int p2 = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(), matchFilter,
                propellantFilter);
        if (p2 != 0 || countMatching(chest, positive) != 2 || countItem(chest, apShot) != 4
                || countMatching(chest, emptyPower0) != 3 || countMatching(chest, plain) != 2
                || countItem(chest, Items.STICK) != 5 || !isAir(chamberInfo(rig.big()))
                || !rig.breech().canBeAutomaticallyLoaded()) {
            h.fail("a positive cartridge without a loaded projectile must be refused by CBC with zero deduction: result="
                    + p2 + " positive=" + countMatching(chest, positive) + " ap=" + countItem(chest, apShot)
                    + " empty=" + countMatching(chest, emptyPower0) + " plain=" + countMatching(chest, plain)
                    + " chamber=" + blockName(chamberInfo(rig.big())));
            return;
        }

        // Phase 3: empty filter accepts only projectiles; cartridges alone yield nothing.
        chest.setItem(0, ItemStack.EMPTY);
        chest.setChanged();
        int p3 = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(), ItemStack.EMPTY,
                propellantFilter);
        if (p3 != 0 || countMatching(chest, positive) != 2 || countMatching(chest, emptyPower0) != 3
                || countMatching(chest, plain) != 2 || countItem(chest, Items.STICK) != 5
                || !isAir(chamberInfo(rig.big())) || !rig.breech().canBeAutomaticallyLoaded()) {
            h.fail("with only cartridges present an empty projectile filter must load nothing: result=" + p3
                    + " positive=" + countMatching(chest, positive) + " empty=" + countMatching(chest, emptyPower0)
                    + " plain=" + countMatching(chest, plain) + " chamber=" + blockName(chamberInfo(rig.big())));
            return;
        }

        // Phase 4: empty filter takes the first legal projectile; cartridges stay untouched in this transaction.
        chest.setItem(5, new ItemStack(solidShot, 2));
        chest.setChanged();
        int p4 = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(), ItemStack.EMPTY,
                propellantFilter);
        if (p4 != 1 || countMatching(chest, plainSolid) != 1 || countMatching(chest, positive) != 2
                || countMatching(chest, emptyPower0) != 3 || countMatching(chest, plain) != 2
                || countItem(chest, Items.STICK) != 5 || blockOf(chamberInfo(rig.big())) != Block.byItem(solidShot)
                || !isAir(forwardInfo(rig.big()))) {
            h.fail("empty projectile filter must load one legal projectile only: result=" + p4
                    + " solid=" + countMatching(chest, plainSolid) + " positive=" + countMatching(chest, positive)
                    + " chamber=" + blockName(chamberInfo(rig.big())));
            return;
        }

        // Phase 5: after CBC's cooldown a cartridge is taken even though the filter names a non-projectile item.
        if (!finishCbcLoadingCooldown(rig.breech())) {
            h.fail("quick-firing breech did not leave its loading cooldown in the refusal scenario");
            return;
        }
        int p5 = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(),
                new ItemStack(Items.STICK, 1), propellantFilter);
        StructureTemplate.StructureBlockInfo cartridgeInfo = chamberInfo(rig.big());
        if (p5 != 1 || countMatching(chest, positive) != 1 || countMatching(chest, plainSolid) != 1
                || countMatching(chest, emptyPower0) != 3 || countMatching(chest, plain) != 2
                || countItem(chest, Items.STICK) != 5 || cartridgeInfo == null
                || cartridgeInfo.state().getBlock() != Block.byItem(cartridgeItem)
                || cartridgeInfo.state().getValue(BigCartridgeBlock.FILLED)
                || Math.abs(BigCartridgeBlock.getPowerFromData(cartridgeInfo) - 2.0F) > 1.0E-4F
                || blockOf(forwardInfo(rig.big())) != Block.byItem(solidShot)) {
            h.fail("positive cartridge loading must not depend on the projectile filter: result=" + p5
                    + " positive=" + countMatching(chest, positive) + " solid=" + countMatching(chest, plainSolid)
                    + " empty=" + countMatching(chest, emptyPower0) + " plain=" + countMatching(chest, plain)
                    + " chamber=" + blockName(cartridgeInfo) + " forward=" + blockName(forwardInfo(rig.big())));
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Test 4: sliding and screw breeches are fed by the proxy in two CBC stages
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_big_cannon_load")
    public static void slidingBreechBigCannonAutoLoadsFromProxyInTwoStages(GameTestHelper h) {
        assertNonQuickFiringBreechAutoLoads(h, "cast_iron", "cast_iron_sliding_breech",
                CannonMountInfo.BreechKind.SLIDING);
    }

    @GameTest(template = "chair_test", batch = "cbc_big_cannon_load")
    public static void screwBreechBigCannonAutoLoadsFromProxyInTwoStages(GameTestHelper h) {
        assertNonQuickFiringBreechAutoLoads(h, "steel", "steel_screw_breech", CannonMountInfo.BreechKind.SCREW);
    }

    private static void assertNonQuickFiringBreechAutoLoads(GameTestHelper h, String material, String breechPath,
                                                            CannonMountInfo.BreechKind expectedKind) {
        ServerLevel level = h.getLevel();
        Rig rig = assembleRig(h, material, breechPath);
        if (rig == null) {
            return;
        }
        if (rig.head().breechKind() != expectedKind || rig.head().autoLoadable() || rig.breech() != null) {
            h.fail("non-quick-firing fixture must stay outside CBC's quick-firing native loader: " + rig.head());
            return;
        }
        BlockPos proxyPos = rig.mountPos().offset(3, 0, 6);
        ChestBlockEntity chest = placeChest(level, proxyPos.east());
        if (chest == null) {
            h.fail("could not place the supply chest at " + proxyPos.east());
            return;
        }
        Item solidShot = cbcItem("solid_shot");
        Item apShot = cbcItem("ap_shot");
        ItemStack positive = BigCartridgeBlockItem.getWithPower(2);
        chest.setItem(0, new ItemStack(solidShot, 3));
        chest.setItem(1, positive.copyWithCount(3));
        chest.setItem(2, new ItemStack(apShot, 2));
        chest.setChanged();
        ItemStack apFilter = new ItemStack(apShot, 1);
        ItemStack propellantFilter = positive.copyWithCount(1);
        int projectileLoaded = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(), apFilter,
                propellantFilter);
        if (projectileLoaded != 1
                || blockOf(chamberInfo(rig.big())) != Block.byItem(apShot)
                || !isAir(forwardInfo(rig.big()))
                || countMatching(chest, new ItemStack(solidShot, 1)) != 3 || countItem(chest, apShot) != 1
                || countMatching(chest, positive) != 3) {
            h.fail("first proxy stage must load only the filtered projectile into the empty chamber: loaded="
                    + projectileLoaded + " solid=" + countMatching(chest, new ItemStack(solidShot, 1))
                    + " ap=" + countItem(chest, apShot) + " positive=" + countMatching(chest, positive)
                    + " chamber=" + blockName(chamberInfo(rig.big())) + " forward=" + blockName(forwardInfo(rig.big())));
            return;
        }
        int cartridgeLoaded = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(), apFilter,
                propellantFilter);
        if (cartridgeLoaded != 1
                || blockOf(chamberInfo(rig.big())) != Block.byItem(positive.getItem())
                || blockOf(forwardInfo(rig.big())) != Block.byItem(apShot)
                || countMatching(chest, new ItemStack(solidShot, 1)) != 3 || countItem(chest, apShot) != 1
                || countMatching(chest, positive) != 2) {
            h.fail("second proxy stage must seat one positive cartridge behind the projectile: loaded="
                    + cartridgeLoaded + " solid=" + countMatching(chest, new ItemStack(solidShot, 1))
                    + " ap=" + countItem(chest, apShot) + " positive=" + countMatching(chest, positive)
                    + " chamber=" + blockName(chamberInfo(rig.big())) + " forward=" + blockName(forwardInfo(rig.big())));
            return;
        }
        int extra = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, rig.big(), rig.entity(),
                new ItemStack(solidShot, 1), propellantFilter);
        if (extra != 0 || countMatching(chest, new ItemStack(solidShot, 1)) != 3 || countItem(chest, apShot) != 1
                || countMatching(chest, positive) != 2) {
            h.fail("a fully loaded non-quick-firing cannon must not consume extra rounds: loaded=" + extra
                    + " solid=" + countMatching(chest, new ItemStack(solidShot, 1))
                    + " ap=" + countItem(chest, apShot) + " positive=" + countMatching(chest, positive));
            return;
        }

        // The direct two-stage loader must also survive real firing: CBC consumes the
        // cartridge into a seated zero-power casing. The engine extracts that casing
        // into the adjacent chest (no deletion/loss) and can then load and fire the
        // next projectile + explicitly filtered cartridge on the same breech.
        Item cartridge = cbcItem("big_cartridge");
        MountedBigCannonContraption big = rig.big();
        PitchOrientedContraptionEntity entity = rig.entity();
        if (!CbcOrdnanceSupply.bigCannonRoundLoaded(big)) {
            h.fail("non-quick-firing cannon must report its freshly loaded round as ready");
            return;
        }
        big.fireShot(level, entity);
        if (!isSpentCartridgeChamber(big, cartridge) || CbcOrdnanceSupply.bigCannonRoundLoaded(big)) {
            h.fail("fired non-quick-firing big cannon must consume the cartridge and leave CBC's spent casing: chamber="
                    + blockName(chamberInfo(big)) + " forward=" + blockName(forwardInfo(big)));
            return;
        }
        if (!CbcOrdnanceSupply.recoverSpentBigCartridge(level, proxyPos, big, entity)
                || !isAir(chamberInfo(big)) || countPowerZeroCartridges(chest) != 1
                || countMatching(chest, new ItemStack(solidShot, 1)) != 3 || countItem(chest, apShot) != 1
                || countMatching(chest, positive) != 2) {
            h.fail("non-quick-firing spent casing must be recovered into the adjacent chest without disturbing supply: "
                    + "chamber=" + blockName(chamberInfo(big)) + " casings=" + countPowerZeroCartridges(chest));
            return;
        }
        int nextProjectile = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, big, entity, apFilter,
                propellantFilter);
        if (nextProjectile != 1 || blockOf(chamberInfo(big)) != Block.byItem(apShot)
                || countItem(chest, apShot) != 0 || countPowerZeroCartridges(chest) != 1) {
            h.fail("non-quick-firing cannon must accept the next projectile after casing recovery: result="
                    + nextProjectile + " chamber=" + blockName(chamberInfo(big)) + " ap=" + countItem(chest, apShot));
            return;
        }
        int nextCartridge = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, big, entity, apFilter,
                propellantFilter);
        if (nextCartridge != 1 || !isLoadedCartridge(big, cartridge, 2.0F)
                || blockOf(forwardInfo(big)) != Block.byItem(apShot) || countMatching(chest, positive) != 1
                || countPowerZeroCartridges(chest) != 1) {
            h.fail("non-quick-firing cannon must seat the next filtered cartridge behind its projectile: result="
                    + nextCartridge + " chamber=" + blockName(chamberInfo(big)) + " forward="
                    + blockName(forwardInfo(big)) + " positive=" + countMatching(chest, positive));
            return;
        }
        int spawnedBeforeSecond = level.getEntitiesOfClass(AbstractBigCannonProjectile.class,
                new AABB(rig.mountPos()).inflate(64.0D)).size();
        big.fireShot(level, entity);
        boolean secondFired = CbcOrdnanceSupply.recoverSpentBigCartridge(level, proxyPos, big, entity);
        int spawnedAfterSecond = level.getEntitiesOfClass(AbstractBigCannonProjectile.class,
                new AABB(rig.mountPos()).inflate(64.0D)).size();
        if (!secondFired || spawnedAfterSecond <= spawnedBeforeSecond || !isAir(chamberInfo(big))
                || countPowerZeroCartridges(chest) != 2 || countMatching(chest, positive) != 1) {
            h.fail("non-quick-firing cannon did not fire and recover the second automatically loaded round: spawned="
                    + spawnedBeforeSecond + "->" + spawnedAfterSecond + " chamber=" + blockName(chamberInfo(big))
                    + " casings=" + countPowerZeroCartridges(chest) + " positive="
                    + countMatching(chest, positive));
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Test 5: rollback / drop path with a controlled source handler
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_big_cannon_load")
    public static void bigCannonAutoLoadRollsBackOrDropsItemsCbcDidNotAccept(GameTestHelper h) {
        Rig rig = assembleRig(h, "cast_iron", "cast_iron_quickfiring_breech");
        if (rig == null) {
            return;
        }
        ServerLevel level = h.getLevel();
        QuickfiringBreechBlockEntity breech = rig.breech();
        Item solidShot = cbcItem("solid_shot");
        BlockPos proxyPos = rig.mountPos().offset(4, 1, 4);
        TestSource source = new TestSource(new ItemStack(solidShot, 3));

        // A: simulate/extract succeed, then CBC's live gate refuses the actual call.
        // The projectile must return to its source slot, with no drop and no chamber change.
        source.mode = TestSource.Mode.FLIP_COOLDOWN_ON_EXTRACT;
        source.onActualExtract = () -> breech.setLoadingCooldown(10);
        int outA = CbcOrdnanceSupply.loadBigCannonFromSourceOnce(level, proxyPos, rig.big(), rig.entity(),
                ItemStack.EMPTY, source);
        if (outA != 0 || source.count(solidShot) != 3 || !isAir(chamberInfo(rig.big()))
                || countDropped(level, proxyPos, solidShot) != 0 || breech.canBeAutomaticallyLoaded()) {
            h.fail("native refusal after extraction must return the projectile to its source slot: result=" + outA
                    + " source=" + source.count(solidShot) + " dropped=" + countDropped(level, proxyPos, solidShot)
                    + " chamber=" + blockName(chamberInfo(rig.big())) + " cbcReady=" + breech.canBeAutomaticallyLoaded());
            return;
        }
        breech.setLoadingCooldown(0);
        discardDrops(level, proxyPos);

        // B: CBC refuses and the source refuses the returned item.
        // The projectile must drop at the proxy centre: source decrease + drop == extracted count.
        source.reset(new ItemStack(solidShot, 3));
        source.mode = TestSource.Mode.FLIP_COOLDOWN_AND_REFUSE_INSERT;
        int outB = CbcOrdnanceSupply.loadBigCannonFromSourceOnce(level, proxyPos, rig.big(), rig.entity(),
                ItemStack.EMPTY, source);
        int droppedB = countDropped(level, proxyPos, solidShot);
        if (outB != 0 || source.count(solidShot) != 2 || droppedB != 1
                || source.count(solidShot) + droppedB != 3 || !isAir(chamberInfo(rig.big()))) {
            h.fail("a refused remainder must drop at the proxy centre without loss or duplication: result=" + outB
                    + " source=" + source.count(solidShot) + " dropped=" + droppedB
                    + " chamber=" + blockName(chamberInfo(rig.big())));
            return;
        }
        breech.setLoadingCooldown(0);
        discardDrops(level, proxyPos);

        // C: a misbehaving source returns an unexpected stack on the actual extraction.
        // It is never handed to CBC; the unexpected return is put back or dropped as-is.
        source.onActualExtract = null;
        source.reset(new ItemStack(solidShot, 3));
        source.mode = TestSource.Mode.RETURN_WRONG_ON_EXTRACT;
        int outC = CbcOrdnanceSupply.loadBigCannonFromSourceOnce(level, proxyPos, rig.big(), rig.entity(),
                ItemStack.EMPTY, source);
        int droppedSticks = countDropped(level, proxyPos, Items.STICK);
        if (outC != 0 || source.count(solidShot) != 2 || source.count(Items.STICK) != 0 || droppedSticks != 2
                || countDropped(level, proxyPos, solidShot) != 0 || !isAir(chamberInfo(rig.big()))
                || !breech.canBeAutomaticallyLoaded()) {
            h.fail("an unexpected extracted stack must be rolled back without touching the cannon: result=" + outC
                    + " solid=" + source.count(solidShot) + " sourceSticks=" + source.count(Items.STICK)
                    + " droppedSticks=" + droppedSticks + " chamber=" + blockName(chamberInfo(rig.big()))
                    + " cbcReady=" + breech.canBeAutomaticallyLoaded());
            return;
        }
        discardDrops(level, proxyPos);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Test 6: native bigCannonInsert semantics and CBC's spent cartridge after firing
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_big_cannon_load")
    public static void nativeBigCannonInsertIsSideEffectFreeWhenSimulatedAndLeavesNativeSpentCartridgeAfterFiring(GameTestHelper h) {
        Rig rig = assembleRig(h, "cast_iron", "cast_iron_quickfiring_breech");
        if (rig == null) {
            return;
        }
        ServerLevel level = h.getLevel();
        MountedBigCannonContraption big = rig.big();
        PitchOrientedContraptionEntity entity = rig.entity();
        Item solidShotItem = cbcItem("solid_shot");
        Item cartridgeItem = cbcItem("big_cartridge");
        ItemStack projectile = new ItemStack(solidShotItem, 1);
        ItemStack positive = BigCartridgeBlockItem.getWithPower(2);

        // Simulated projectile: empty return, no chamber or cooldown side effect.
        ItemStack simProjectile = CannonMountPoint.bigCannonInsert(projectile.copy(), true, big, entity);
        if (!simProjectile.isEmpty() || !isAir(chamberInfo(big)) || !rig.breech().canBeAutomaticallyLoaded()) {
            h.fail("native projectile simulation must be side-effect free and accepted on a fresh cannon: returned="
                    + simProjectile + " chamber=" + blockName(chamberInfo(big)));
            return;
        }
        // Simulated cartridge before any projectile: CBC hands the same cartridge stack back (unaccepted input) and
        // starts no cooldown.
        ItemStack simCartridgeEarly = CannonMountPoint.bigCannonInsert(positive.copy(), true, big, entity);
        if (simCartridgeEarly.isEmpty() || !isAir(chamberInfo(big)) || !rig.breech().canBeAutomaticallyLoaded()) {
            h.fail("native cartridge simulation without a projectile must be refused without side effects: returned="
                    + simCartridgeEarly + " chamber=" + blockName(chamberInfo(big)));
            return;
        }
        // Actual projectile: empty return, projectile stored at startPos, CBC loading cooldown set.
        ItemStack realProjectile = CannonMountPoint.bigCannonInsert(projectile.copy(), false, big, entity);
        if (!realProjectile.isEmpty() || blockOf(chamberInfo(big)) != Block.byItem(solidShotItem)
                || !isAir(forwardInfo(big)) || rig.breech().canBeAutomaticallyLoaded()) {
            h.fail("native projectile insert did not store the projectile and start CBC's loading cooldown: returned="
                    + realProjectile + " chamber=" + blockName(chamberInfo(big)) + " ready="
                    + rig.breech().canBeAutomaticallyLoaded());
            return;
        }
        // Cooling breech hands the same cartridge stack back (unaccepted input, non-empty same-components return).
        ItemStack simCartridgeCooling = CannonMountPoint.bigCannonInsert(positive.copy(), true, big, entity);
        if (simCartridgeCooling.isEmpty() || blockOf(chamberInfo(big)) != Block.byItem(solidShotItem)
                || !isAir(forwardInfo(big))) {
            h.fail("a cooling quick-firing breech must refuse cartridge simulation without side effects: returned="
                    + simCartridgeCooling + " forward=" + blockName(forwardInfo(big)));
            return;
        }
        if (!finishCbcLoadingCooldown(rig.breech())) {
            h.fail("quick-firing breech did not leave its loading cooldown in the native fixture test");
            return;
        }
        // Ready breech: cartridge simulation is accepted and side-effect free.
        ItemStack simCartridge = CannonMountPoint.bigCannonInsert(positive.copy(), true, big, entity);
        if (!simCartridge.isEmpty() || blockOf(chamberInfo(big)) != Block.byItem(solidShotItem)
                || !isAir(forwardInfo(big)) || !rig.breech().canBeAutomaticallyLoaded()) {
            h.fail("native cartridge simulation must be side-effect free: returned=" + simCartridge
                    + " chamber=" + blockName(chamberInfo(big)) + " forward=" + blockName(forwardInfo(big))
                    + " ready=" + rig.breech().canBeAutomaticallyLoaded());
            return;
        }
        // Actual cartridge: stored at startPos as CBC's hand-loaded state (FILLED stays at its default false,
        // propellant power is carried by the block-entity Power tag), projectile moved one block forward,
        // cooldown restarted.
        ItemStack realCartridge = CannonMountPoint.bigCannonInsert(positive.copy(), false, big, entity);
        StructureTemplate.StructureBlockInfo loaded = chamberInfo(big);
        if (!realCartridge.isEmpty() || loaded == null || loaded.state().getBlock() != Block.byItem(cartridgeItem)
                || loaded.state().getValue(BigCartridgeBlock.FILLED)
                || Math.abs(BigCartridgeBlock.getPowerFromData(loaded) - 2.0F) > 1.0E-4F
                || blockOf(forwardInfo(big)) != Block.byItem(solidShotItem) || rig.breech().canBeAutomaticallyLoaded()) {
            h.fail("native cartridge insert did not place the charged cartridge (Power=2) at startPos and move the projectile forward:"
                    + " returned=" + realCartridge + " chamber=" + blockName(loaded) + " power="
                    + (loaded == null ? -1.0F : BigCartridgeBlock.getPowerFromData(loaded))
                    + " forward=" + blockName(forwardInfo(big)) + " ready=" + rig.breech().canBeAutomaticallyLoaded());
            return;
        }
        // Native CBC firing: real cast-iron quick-firing cannon with a power-2 cartridge is within safe stress
        // (stress 1.0 <= 2) and charge (4 >= 1), so the shot consumes propellant and projectile and leaves CBC's
        // own spent cartridge block in the chamber.
        big.fireShot(level, entity);
        StructureTemplate.StructureBlockInfo spent = chamberInfo(big);
        int spawned = level.getEntitiesOfClass(AbstractBigCannonProjectile.class,
                new AABB(rig.mountPos()).inflate(64.0D)).size();
        if (!big.hasFired || spawned < 1 || spent == null || spent.state().getBlock() != Block.byItem(cartridgeItem)
                || spent.state().getValue(BigCartridgeBlock.FILLED)
                || Math.abs(BigCartridgeBlock.getPowerFromData(spent)) > 1.0E-4F
                || !isAir(forwardInfo(big))) {
            h.fail("native quick-firing shot did not fire and leave a spent cartridge: hasFired=" + big.hasFired
                    + " projectiles=" + spawned + " chamber=" + blockName(spent)
                    + " spentPower=" + (spent == null ? -1.0F : BigCartridgeBlock.getPowerFromData(spent))
                    + " forward=" + blockName(forwardInfo(big)));
            return;
        }
        // ---- CBC 5.11.7 return-value semantics over the spent cartridge it left in the chamber. The projectile
        //      simulation is ACCEPTED and returns the old empty cartridge (different components from the new
        //      projectile) as a by-product; it must not change the chamber or the loading cooldown.
        if (!finishCbcLoadingCooldown(rig.breech())) {
            h.fail("quick-firing breech did not leave its loading cooldown after firing");
            return;
        }
        ItemStack newProjectile = new ItemStack(solidShotItem, 1);
        ItemStack reloadSim = CannonMountPoint.bigCannonInsert(newProjectile.copy(), true, big, entity);
        boolean byproductSim = !reloadSim.isEmpty() && reloadSim.is(cartridgeItem)
                && BigCartridgeBlockItem.getPower(reloadSim) == 0
                && !ItemStack.isSameItemSameComponents(reloadSim, newProjectile)
                && CbcOrdnanceSupply.bigCannonInsertAccepted(reloadSim, newProjectile);
        if (!byproductSim || !isSpentCartridgeChamber(big, cartridgeItem) || !isAir(forwardInfo(big))
                || !rig.breech().canBeAutomaticallyLoaded()) {
            h.fail("projectile simulation over CBC's spent cartridge must be accepted with the old empty cartridge as"
                    + " by-product and no side effect: returned=" + reloadSim + " accepted="
                    + CbcOrdnanceSupply.bigCannonInsertAccepted(reloadSim, newProjectile) + " chamber="
                    + blockName(chamberInfo(big)) + " ready=" + rig.breech().canBeAutomaticallyLoaded());
            return;
        }
        // ---- Native actual reload: CBC loads the new projectile and hands the displaced old cartridge back to the
        //      caller (it neither drops nor deletes it itself). A fresh positive cartridge then loads and CBC fires
        //      a second real shot.
        ItemStack reloadActual = CannonMountPoint.bigCannonInsert(newProjectile.copy(), false, big, entity);
        StructureTemplate.StructureBlockInfo reloadedProjectile = chamberInfo(big);
        boolean byproductActual = !reloadActual.isEmpty() && reloadActual.is(cartridgeItem)
                && BigCartridgeBlockItem.getPower(reloadActual) == 0
                && !ItemStack.isSameItemSameComponents(reloadActual, newProjectile)
                && CbcOrdnanceSupply.bigCannonInsertAccepted(reloadActual, newProjectile);
        if (!byproductActual || reloadedProjectile == null
                || reloadedProjectile.state().getBlock() != Block.byItem(solidShotItem)
                || !isAir(forwardInfo(big)) || rig.breech().canBeAutomaticallyLoaded()) {
            h.fail("native projectile insert over a spent cartridge must load the projectile and return the old"
                    + " empty cartridge as a by-product: returned=" + reloadActual + " accepted="
                    + CbcOrdnanceSupply.bigCannonInsertAccepted(reloadActual, newProjectile) + " chamber="
                    + blockName(reloadedProjectile) + " forward=" + blockName(forwardInfo(big)));
            return;
        }
        if (!finishCbcLoadingCooldown(rig.breech())) {
            h.fail("quick-firing breech did not leave its reload cooldown for the second shot");
            return;
        }
        ItemStack secondCartridge = CannonMountPoint.bigCannonInsert(positive.copy(), false, big, entity);
        big.fireShot(level, entity);
        StructureTemplate.StructureBlockInfo spentAgain = chamberInfo(big);
        int spawnedAfterSecond = level.getEntitiesOfClass(AbstractBigCannonProjectile.class,
                new AABB(rig.mountPos()).inflate(64.0D)).size();
        if (!secondCartridge.isEmpty() || spentAgain == null
                || spentAgain.state().getBlock() != Block.byItem(cartridgeItem)
                || spentAgain.state().getValue(BigCartridgeBlock.FILLED)
                || Math.abs(BigCartridgeBlock.getPowerFromData(spentAgain)) > 1.0E-4F
                || !isAir(forwardInfo(big)) || spawnedAfterSecond < 2) {
            h.fail("native big cannon did not reload and fire a second shot after the by-product was handed back:"
                    + " cartridgeReturn=" + secondCartridge + " spawned=" + spawnedAfterSecond + " chamber="
                    + blockName(spentAgain) + " forward=" + blockName(forwardInfo(big)));
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Test 6b: engine recycles the displaced spent cartridge into the adjacent chest and reloads for a second shot
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_big_cannon_load")
    public static void bigCannonAutoLoadRecoversSpentCasingIntoAdjacentChestAndReloadsForSecondShot(GameTestHelper h) {
        Rig rig = assembleRig(h, "cast_iron", "cast_iron_quickfiring_breech");
        if (rig == null) {
            return;
        }
        ServerLevel level = h.getLevel();
        MountedBigCannonContraption big = rig.big();
        PitchOrientedContraptionEntity entity = rig.entity();
        QuickfiringBreechBlockEntity breech = rig.breech();
        Item solidShot = cbcItem("solid_shot");
        Item cartridge = cbcItem("big_cartridge");
        ItemStack plainSolid = new ItemStack(solidShot, 1);
        ItemStack positive = BigCartridgeBlockItem.getWithPower(2);
        ItemStack positiveOne = positive.copyWithCount(1);
        BlockPos proxyPos = rig.mountPos().offset(3, 0, 6);
        ChestBlockEntity chest = placeChest(level, proxyPos.east());
        if (chest == null) {
            h.fail("could not place the by-product recovery chest at " + proxyPos.east());
            return;
        }
        chest.setItem(0, new ItemStack(solidShot, 4));
        chest.setItem(1, positive.copyWithCount(4));
        chest.setItem(2, new ItemStack(Items.COBBLESTONE, 8));
        chest.setChanged();
        ItemStack filter = new ItemStack(solidShot, 1);
        ItemStack propellantFilter = positiveOne;

        // ---- Cycle 1: the engine loads one projectile and one positive cartridge, then CBC fires natively.
        int firstProjectile = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, big, entity, filter,
                propellantFilter);
        if (firstProjectile != 1 || countMatching(chest, plainSolid) != 3 || countMatching(chest, positiveOne) != 4
                || countPowerZeroCartridges(chest) != 0 || blockOf(chamberInfo(big)) != Block.byItem(solidShot)
                || !isAir(forwardInfo(big))) {
            h.fail("first projectile transaction failed before the by-product cycle: result=" + firstProjectile
                    + " solid=" + countMatching(chest, plainSolid) + " positive=" + countMatching(chest, positiveOne)
                    + " chamber=" + blockName(chamberInfo(big)));
            return;
        }
        if (!finishCbcLoadingCooldown(breech)) {
            h.fail("quick-firing breech did not leave its first projectile cooldown");
            return;
        }
        int firstCartridge = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, big, entity, filter,
                propellantFilter);
        if (firstCartridge != 1 || countMatching(chest, plainSolid) != 3 || countMatching(chest, positiveOne) != 3
                || !isLoadedCartridge(big, cartridge, 2.0F) || blockOf(forwardInfo(big)) != Block.byItem(solidShot)) {
            h.fail("first cartridge transaction failed before the by-product cycle: result=" + firstCartridge
                    + " solid=" + countMatching(chest, plainSolid) + " positive=" + countMatching(chest, positiveOne)
                    + " chamber=" + blockName(chamberInfo(big)) + " forward=" + blockName(forwardInfo(big)));
            return;
        }
        big.fireShot(level, entity);
        if (!big.hasFired || !isSpentCartridgeChamber(big, cartridge) || !isAir(forwardInfo(big))) {
            h.fail("first native shot did not fire and leave CBC's spent cartridge: chamber="
                    + blockName(chamberInfo(big)) + " forward=" + blockName(forwardInfo(big)) + " hasFired="
                    + big.hasFired);
            return;
        }
        if (!finishCbcLoadingCooldown(breech)) {
            h.fail("quick-firing breech did not leave its post-shot loading cooldown");
            return;
        }

        // ---- The old spent cartridge (POWER=0) differs from the new projectile. CBC accepts the projectile and
        //      hands the old casing back; the engine must store it in the adjacent chest, never return it as if it
        //      were the projectile remainder and never drop it while a container accepts it.
        int secondProjectile = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, big, entity, filter,
                propellantFilter);
        int recovered0 = countPowerZeroCartridges(chest);
        int projectilesAfterRecovery = countMatching(chest, plainSolid);
        if (secondProjectile != 1 || projectilesAfterRecovery != 2 || countMatching(chest, positiveOne) != 3
                || recovered0 != 1 || blockOf(chamberInfo(big)) != Block.byItem(solidShot) || !isAir(forwardInfo(big))
                || countItem(chest, Items.COBBLESTONE) != 8 || countDropped(level, proxyPos, cartridge) != 0
                || !CbcOrdnanceSupply.bigCannonInsertAccepted(BigCartridgeBlockItem.getWithPower(0),
                new ItemStack(solidShot, 1))) {
            h.fail("second projectile load must recycle the displaced old casing into the adjacent chest: result="
                    + secondProjectile + " solid=" + projectilesAfterRecovery + " positive="
                    + countMatching(chest, positiveOne) + " recoveredEmpty=" + recovered0 + " dropped="
                    + countDropped(level, proxyPos, cartridge) + " chamber=" + blockName(chamberInfo(big))
                    + " forward=" + blockName(forwardInfo(big)));
            return;
        }
        if (!finishCbcLoadingCooldown(breech)) {
            h.fail("quick-firing breech did not leave its second projectile cooldown");
            return;
        }
        int secondCartridge = CbcOrdnanceSupply.loadBigCannonOnce(level, proxyPos, big, entity, filter,
                propellantFilter);
        if (secondCartridge != 1 || countMatching(chest, plainSolid) != 2 || countMatching(chest, positiveOne) != 2
                || countPowerZeroCartridges(chest) != 1 || !isLoadedCartridge(big, cartridge, 2.0F)
                || blockOf(forwardInfo(big)) != Block.byItem(solidShot)) {
            h.fail("second cartridge must auto-load after the casing was recycled: result=" + secondCartridge
                    + " solid=" + countMatching(chest, plainSolid) + " positive=" + countMatching(chest, positiveOne)
                    + " recoveredEmpty=" + countPowerZeroCartridges(chest) + " chamber="
                    + blockName(chamberInfo(big)) + " forward=" + blockName(forwardInfo(big)));
            return;
        }
        big.fireShot(level, entity);
        int spawned = level.getEntitiesOfClass(AbstractBigCannonProjectile.class,
                new AABB(rig.mountPos()).inflate(64.0D)).size();
        if (spawned < 2 || !isSpentCartridgeChamber(big, cartridge) || !isAir(forwardInfo(big))) {
            h.fail("second native shot did not fire after automatic reload: spawned=" + spawned + " chamber="
                    + blockName(chamberInfo(big)) + " forward=" + blockName(forwardInfo(big)));
            return;
        }
        // Conservation after two shots: chest 2 projectiles + 2 fired = 4; chest 2 positive cartridges + 2 consumed
        // = 4; chest 1 recovered spent casing + 1 spent casing left in the chamber = 2 casings produced by 2 shots.
        int finalSolid = countMatching(chest, plainSolid);
        int finalPositive = countMatching(chest, positiveOne);
        int finalEmpty = countPowerZeroCartridges(chest);
        if (finalSolid != 2 || finalPositive != 2 || finalEmpty != 1 || countItem(chest, Items.COBBLESTONE) != 8
                || countDropped(level, proxyPos, cartridge) != 0) {
            h.fail("by-product conservation mismatch after two shots: solid=" + finalSolid + " positive="
                    + finalPositive + " recoveredEmpty=" + finalEmpty + " cobble="
                    + countItem(chest, Items.COBBLESTONE) + " dropped=" + countDropped(level, proxyPos, cartridge));
            return;
        }
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Test 6c: simulated by-product is never stored/spawned; actual by-product without containers drops visibly
    // ------------------------------------------------------------------

    @GameTest(template = "chair_test", batch = "cbc_big_cannon_load")
    public static void bigCannonByproductIsNotRecoveredOnSimulationAndDropsAtVisiblePositionWithoutContainers(GameTestHelper h) {
        Rig rig = assembleRig(h, "cast_iron", "cast_iron_quickfiring_breech");
        if (rig == null) {
            return;
        }
        ServerLevel level = h.getLevel();
        MountedBigCannonContraption big = rig.big();
        PitchOrientedContraptionEntity entity = rig.entity();
        QuickfiringBreechBlockEntity breech = rig.breech();
        Item solidShot = cbcItem("solid_shot");
        Item cartridge = cbcItem("big_cartridge");
        // Prepare CBC's own spent cartridge in the chamber through native calls and one real shot.
        ItemStack firstProjectile = CannonMountPoint.bigCannonInsert(new ItemStack(solidShot, 1), false, big, entity);
        if (!firstProjectile.isEmpty() || !finishCbcLoadingCooldown(breech)) {
            h.fail("could not prepare the native spent-cartridge fixture (projectile): returned=" + firstProjectile
                    + " ready=" + breech.canBeAutomaticallyLoaded());
            return;
        }
        ItemStack firstCartridge = CannonMountPoint.bigCannonInsert(BigCartridgeBlockItem.getWithPower(2).copy(),
                false, big, entity);
        if (!firstCartridge.isEmpty()) {
            h.fail("could not prepare the native spent-cartridge fixture (cartridge): returned=" + firstCartridge);
            return;
        }
        big.fireShot(level, entity);
        if (!big.hasFired || !isSpentCartridgeChamber(big, cartridge) || !finishCbcLoadingCooldown(breech)) {
            h.fail("native shot did not leave a spent cartridge for the by-product fallback test: hasFired="
                    + big.hasFired + " chamber=" + blockName(chamberInfo(big)) + " ready="
                    + breech.canBeAutomaticallyLoaded());
            return;
        }
        // Plain air point far enough from the rig: none of its six direct neighbours is a container.
        BlockPos proxyPos = rig.mountPos().offset(4, 1, 5);
        TestSource source = new TestSource(new ItemStack(solidShot, 1));

        // ---- Simulation over the spent cartridge returns the old casing as a by-product. The source refuses its
        //      simulated extraction, so no commit may happen: zero deduction, chamber unchanged, no deposit or drop.
        source.refuseSimulatedExtract = true;
        int simulatedOnly = CbcOrdnanceSupply.loadBigCannonFromSourceOnce(level, proxyPos, big, entity,
                ItemStack.EMPTY, source);
        if (simulatedOnly != 0 || source.count(solidShot) != 1 || !isSpentCartridgeChamber(big, cartridge)
                || !isAir(forwardInfo(big)) || !breech.canBeAutomaticallyLoaded()
                || countDropped(level, proxyPos, cartridge) != 0 || countAnyDropped(level, proxyPos) != 0) {
            h.fail("a simulated by-product must not be recovered, dropped or charged to the source: result="
                    + simulatedOnly + " source=" + source.count(solidShot) + " chamber="
                    + blockName(chamberInfo(big)) + " droppedCasings=" + countDropped(level, proxyPos, cartridge)
                    + " anyDrops=" + countAnyDropped(level, proxyPos) + " cbcReady="
                    + breech.canBeAutomaticallyLoaded());
            return;
        }

        // ---- Actual commit: CBC loads the projectile and returns the old casing. With no adjacent container the
        //      by-product drops as a normal pickup-delayed ItemEntity at the visible plain proxy centre.
        source.refuseSimulatedExtract = false;
        int committed = CbcOrdnanceSupply.loadBigCannonFromSourceOnce(level, proxyPos, big, entity,
                ItemStack.EMPTY, source);
        ItemEntity drop = droppedItem(level, proxyPos, cartridge);
        Vec3 expectedDrop = Vec3.atCenterOf(proxyPos);
        boolean dropOk = drop != null && drop.isAlive() && drop.getItem().is(cartridge)
                && drop.getItem().getCount() == 1 && BigCartridgeBlockItem.getPower(drop.getItem()) == 0
                // Default pickup delay is intentionally kept (vanilla pickup).
                && drop.hasPickUpDelay();
        if (committed != 1 || source.count(solidShot) != 0 || blockOf(chamberInfo(big)) != Block.byItem(solidShot)
                || !isAir(forwardInfo(big)) || breech.canBeAutomaticallyLoaded() || !dropOk
                || drop == null || drop.position().distanceTo(expectedDrop) > 0.01D
                || countDropped(level, proxyPos, solidShot) != 0 || countAnyDropped(level, proxyPos) != 1) {
            h.fail("actual by-product without any adjacent container must drop at the visible proxy centre: result="
                    + committed + " source=" + source.count(solidShot) + " chamber=" + blockName(chamberInfo(big))
                    + " forward=" + blockName(forwardInfo(big)) + " cbcReady=" + breech.canBeAutomaticallyLoaded()
                    + " drop=" + (drop == null ? "none" : drop.position() + "/" + drop.getItem() + "/delay="
                    + drop.hasPickUpDelay()) + " expectedPos=" + expectedDrop + " anyDrops="
                    + countAnyDropped(level, proxyPos));
            return;
        }
        discardDrops(level, proxyPos);
        h.succeed();
    }

    // ------------------------------------------------------------------
    // Test 7: real Sable walker hull, real proxy + adjacent chest, real coordinator/station tick
    // ------------------------------------------------------------------

    @GameTest(template = "walker_arena", timeoutTicks = 900, batch = "cbc_big_cannon_load")
    public static void realHullQuickfiringBigCannonAutoLoadsFromAdjacentProxyChestAndFires(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 101);
        BlockPos placedCore = DemoWalkers.place(level, pad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        Component assembled = WalkerAssembler.assemble(level, placedCore);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for CBC big cannon auto-load test failed: " + assembled);
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> runHullAutoLoadScenario(h, level, pad));
    }

    private record HullRig(SubLevel hull, WalkerCoreBlockEntity core, CombatWalkerAccess access, WalkerWeaponState weapon,
                           CannonMountBlockEntity mount, CbcFireControlMount control, MountedBigCannonContraption big,
                           PitchOrientedContraptionEntity entity, QuickfiringBreechBlockEntity breech,
                           CbcCannonHeadClassifier.Head head, BlockPos mountPos, BlockPos proxyPos, BlockPos chestPos,
                           Vec3 target) {
    }

    private static void runHullAutoLoadScenario(GameTestHelper h, ServerLevel level, BlockPos pad) {
        HullRig rig = prepareHullRig(h, level, pad);
        if (rig == null) {
            return;
        }
        if (!(level.getBlockEntity(rig.chestPos()) instanceof ChestBlockEntity chest)) {
            h.fail("adjacent supply chest missing in the hull big cannon rig at " + rig.chestPos());
            return;
        }
        Item solidShot = cbcItem("solid_shot");
        ItemStack plainSolid = new ItemStack(solidShot, 1);
        ItemStack positive = BigCartridgeBlockItem.getWithPower(2);
        ItemStack positiveOne = positive.copyWithCount(1);
        clearChest(chest);
        chest.setItem(0, new ItemStack(solidShot, 5));
        chest.setItem(1, positive.copyWithCount(5));
        chest.setItem(2, new ItemStack(Items.COBBLESTONE, 8));
        chest.setChanged();
        WalkerWeaponState weapon = rig.weapon();
        weapon.setProxyPos(rig.proxyPos());
        weapon.setCannonPropellantFilter(rig.mountPos(), positiveOne);
        CbcOrdnanceSupply.invalidate(weapon);
        if (!rig.proxyPos().equals(CbcOrdnanceSupply.supplyProxy(level, rig.core(), weapon))) {
            h.fail("hull weapon proxy did not resolve as the big cannon supply endpoint: pointer=" + weapon.proxyPos()
                    + " resolved=" + CbcOrdnanceSupply.supplyProxy(level, rig.core(), weapon) + " proxy=" + rig.proxyPos());
            return;
        }
        int heldMask = TriggerGroup.PRIMARY.bit();

        // ---- Released trigger while aligned: no logistics run, nothing is pre-deducted.
        for (int i = 0; i < 6; i++) {
            tickHullOnce(level, rig.core(), rig.access(), rig.mount(), rig.target(), 0);
        }
        if (countMatching(chest, plainSolid) != 5 || countMatching(chest, positiveOne) != 5
                || !isAir(chamberInfo(rig.big()))) {
            h.fail("hull big cannon auto-load must not run without a held fire request: projectiles="
                    + countMatching(chest, plainSolid) + " cartridges=" + countMatching(chest, positiveOne)
                    + " chamber=" + blockName(chamberInfo(rig.big())));
            return;
        }

        // ---- Safety lock: a held request while the fire control is disarmed still deducts nothing.
        rig.access().setFireControlArmed(false);
        for (int i = 0; i < 10; i++) {
            tickHullOnce(level, rig.core(), rig.access(), rig.mount(), rig.target(), heldMask);
        }
        rig.access().setFireControlArmed(true);
        if (countMatching(chest, plainSolid) != 5 || countMatching(chest, positiveOne) != 5
                || !isAir(chamberInfo(rig.big()))) {
            h.fail("hull big cannon auto-load must stay behind the fire-control safety lock: projectiles="
                    + countMatching(chest, plainSolid) + " cartridges=" + countMatching(chest, positiveOne)
                    + " chamber=" + blockName(chamberInfo(rig.big())));
            return;
        }

        // A single tick starts the first round. Releasing during the breech cooldown
        // must let the cartridge follow, without authorizing a delayed shot.
        tickHullOnce(level, rig.core(), rig.access(), rig.mount(), rig.target(), heldMask);
        if (blockOf(chamberInfo(rig.big())) != Block.byItem(solidShot)
                || countMatching(chest, plainSolid) != 4 || countMatching(chest, positiveOne) != 5) {
            h.fail("first trigger tick must seat exactly one projectile and leave the propellant in supply");
            return;
        }
        for (int i = 0; i < 400 && !CbcOrdnanceSupply.bigCannonRoundLoaded(rig.big()); i++) {
            tickHullOnce(level, rig.core(), rig.access(), rig.mount(), rig.target(), 0);
        }
        if (!isLoadedCartridge(rig.big(), cbcItem("big_cartridge"), 2.0F)
                || blockOf(forwardInfo(rig.big())) != Block.byItem(solidShot)
                || countMatching(chest, plainSolid) != 4 || countMatching(chest, positiveOne) != 4
                || countPowerZeroCartridges(chest) != 0) {
            h.fail("released trigger must finish charging the first round without firing it");
            return;
        }

        // ---- Held request, repeated for two real shots. Each shot is observed as CBC spawning one new projectile.
        //      The station immediately recovers each fired big cartridge's empty casing into the adjacent chest,
        //      then automatically loads another projectile and positive cartridge and fires again.
        int shotsObserved = 0;
        int firstShotTick = -1;
        int secondShotTick = -1;
        int spawnedAtSecondShot = 0;
        int recoveredAtSecondShot = 0;
        int previousSpawned = level.getEntitiesOfClass(AbstractBigCannonProjectile.class,
                new AABB(rig.mountPos()).inflate(64.0D)).size();
        for (int i = 1; i <= 500 && shotsObserved < 2; i++) {
            tickHullOnce(level, rig.core(), rig.access(), rig.mount(), rig.target(), heldMask);
            int nowSpawned = level.getEntitiesOfClass(AbstractBigCannonProjectile.class,
                    new AABB(rig.mountPos()).inflate(64.0D)).size();
            if (nowSpawned > previousSpawned) {
                shotsObserved++;
                if (shotsObserved == 1) {
                    firstShotTick = i;
                } else {
                    secondShotTick = i;
                    spawnedAtSecondShot = nowSpawned;
                    recoveredAtSecondShot = countPowerZeroCartridges(chest);
                }
            }
            previousSpawned = nowSpawned;
        }
        if (shotsObserved < 2) {
            h.fail("hull-mounted quick-firing big cannon did not auto-load and fire a second shot within 500 held"
                    + " ticks: shots=" + shotsObserved + " firstShotTick=" + firstShotTick + " chamber="
                    + blockName(chamberInfo(rig.big())) + " forward=" + blockName(forwardInfo(rig.big()))
                    + " projectiles=" + countMatching(chest, plainSolid) + " cartridges="
                    + countMatching(chest, positiveOne) + " recoveredCasings=" + countPowerZeroCartridges(chest)
                    + " cbcReady=" + rig.breech().canBeAutomaticallyLoaded() + " aimError="
                    + rig.control().cbw$controlledAimErrorDegrees(rig.target()) + " takeover="
                    + rig.control().cbw$isFireControlTakeover());
            return;
        }

        // ---- Accounting right after the second shot: 5 - 2 = 3 projectiles and 3 positive cartridges left in the
        //      chest; both shots' empty casings were immediately recovered into the chest (2 casings for 2 shots)
        //      and the chamber is clear for the following round. Two projectile entities were spawned by CBC.
        int projectilesLeft = countMatching(chest, plainSolid);
        int cartridgesLeft = countMatching(chest, positiveOne);
        int recoveredCasings = countPowerZeroCartridges(chest);
        StructureTemplate.StructureBlockInfo spent = chamberInfo(rig.big());
        boolean chamberRecovered = isAir(spent) && isAir(forwardInfo(rig.big()));
        if (spawnedAtSecondShot < 2 || recoveredAtSecondShot < 1 || projectilesLeft != 3 || cartridgesLeft != 3
                || recoveredCasings != 2
                || countItem(chest, Items.COBBLESTONE) != 8 || !chamberRecovered
                || !rig.control().cbw$isFireControlTakeover()) {
            h.fail("hull big cannon second-shot accounting mismatch: firstShotTick=" + firstShotTick
                    + " secondShotTick=" + secondShotTick + " spawned=" + spawnedAtSecondShot
                    + " recoveredAtSecondShot=" + recoveredAtSecondShot + " projectilesLeft=" + projectilesLeft
                    + " cartridgesLeft=" + cartridgesLeft + " recoveredCasings=" + recoveredCasings
                    + " cobble=" + countItem(chest, Items.COBBLESTONE) + " chamber=" + blockName(spent)
                    + " spentPower=" + (spent == null ? -1.0F : BigCartridgeBlock.getPowerFromData(spent))
                    + " forward=" + blockName(forwardInfo(rig.big())) + " takeover="
                    + rig.control().cbw$isFireControlTakeover());
            return;
        }

        // ---- Release the trigger immediately after the second shot. The fired casing is already recovered and
        //      the station must finish loading the next complete round automatically without any held trigger,
        //      without firing it while released. Once loaded it stays chambered and no further items are taken.
        int roundsBeforeReload = countPowerZeroCartridges(chest);
        boolean reloaded = false;
        for (int i = 0; i < 400; i++) {
            tickHullOnce(level, rig.core(), rig.access(), rig.mount(), rig.target(), 0);
            if (isLoadedCartridge(rig.big(), cbcItem("big_cartridge"), 2.0F)
                    && blockOf(forwardInfo(rig.big())) == Block.byItem(solidShot)) {
                reloaded = true;
                break;
            }
        }
        int projectilesReloaded = countMatching(chest, plainSolid);
        int cartridgesReloaded = countMatching(chest, positiveOne);
        int spawnedWhileReleased = level.getEntitiesOfClass(AbstractBigCannonProjectile.class,
                new AABB(rig.mountPos()).inflate(64.0D)).size();
        for (int i = 0; i < 40; i++) {
            tickHullOnce(level, rig.core(), rig.access(), rig.mount(), rig.target(), 0);
        }
        if (!reloaded || projectilesReloaded != 2 || cartridgesReloaded != 2
                || countPowerZeroCartridges(chest) != roundsBeforeReload
                || spawnedWhileReleased != spawnedAtSecondShot
                || countMatching(chest, plainSolid) != 2 || countMatching(chest, positiveOne) != 2
                || !isLoadedCartridge(rig.big(), cbcItem("big_cartridge"), 2.0F)
                || blockOf(forwardInfo(rig.big())) != Block.byItem(solidShot)) {
            h.fail("big cannon did not automatically chamber the next complete round after release: loaded="
                    + blockName(chamberInfo(rig.big())) + " forward=" + blockName(forwardInfo(rig.big()))
                    + " projectiles=" + countMatching(chest, plainSolid) + " cartridges="
                    + countMatching(chest, positiveOne) + " casings=" + countPowerZeroCartridges(chest)
                    + " spawned=" + spawnedWhileReleased + " reloaded=" + reloaded);
            return;
        }
        h.succeed();
    }

    @Nullable
    private static HullRig prepareHullRig(GameTestHelper h, ServerLevel level, BlockPos pad) {
        SubLevel hull = findWalker(h, pad);
        WalkerCoreBlockEntity core = hull == null ? null : coreAt(level, hull);
        if (hull == null || core == null || !(core instanceof CombatWalkerAccess access)) {
            h.fail("assembled Sable walker/core missing for the CBC big cannon auto-load test");
            return null;
        }
        BlockPos mountPos = findRigOrigin(level, hull, core.getBlockPos());
        if (mountPos == null) {
            h.fail("no free five-block big cannon rig volume in the hull plot around " + core.getBlockPos());
            return null;
        }
        if (!placeBigCannon(level, mountPos, "cast_iron", "cast_iron_quickfiring_breech")
                || !(level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount)
                || !(mount instanceof CbcFireControlMount control)) {
            h.fail("could not place the native quick-firing CBC big cannon rig in the Sable hull at " + mountPos);
            return null;
        }
        mount.onRedstoneUpdate(true, false, false, false, 0);
        PitchOrientedContraptionEntity entity = mount.getContraption();
        if (!mount.isRunning() || entity == null
                || !(entity.getContraption() instanceof MountedBigCannonContraption big)) {
            h.fail("native CBC big cannon assembly failed inside the Sable hull: "
                    + (mount.getLastAssemblyException() == null ? "no exception"
                    : mount.getLastAssemblyException().component.getString()));
            return null;
        }
        CbcCannonHeadClassifier.Head head = CbcCannonHeadClassifier.classify(big);
        QuickfiringBreechBlockEntity breech = liveQuickfiringBreech(big);
        if (head == null || head.family() != CbcCannonHeadClassifier.Family.BIG_CANNON
                || head.breechKind() != CannonMountInfo.BreechKind.QUICKFIRING || !head.autoLoadable() || breech == null
                || !breech.canBeAutomaticallyLoaded()) {
            h.fail("hull big cannon fixture is not a live auto-loadable quick-firing cannon: head=" + head
                    + " breech=" + breech);
            return null;
        }
        // Walker control exists only through a bound CBC mount proxy: place it
        // directly above the mount (kept free by isFreeRigVolume) and bind it.
        BlockPos mountProxyPos = mountPos.above();
        level.setBlock(mountProxyPos, ModRegistry.CBC_MOUNT_PROXY.get().defaultBlockState(), 3);
        if (!(level.getBlockEntity(mountProxyPos) instanceof CbcMountProxyBlockEntity mountProxy)
                || !mountProxy.bindTo(mountPos) || !mountProxy.isBoundTo(mountPos)) {
            h.fail("could not place and bind the CBC mount proxy beside " + mountPos);
            return null;
        }
        BlockPos proxyPos = findProxySite(level, hull, core.getBlockPos());
        if (proxyPos == null) {
            h.fail("no free hull volume for a weapon proxy next to a container around " + core.getBlockPos());
            return null;
        }
        proxyPos = proxyPos.immutable();
        level.setBlock(proxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState(), 3);
        if (!(level.getBlockEntity(proxyPos) instanceof CombatWalkerWeaponProxyBlockEntity)) {
            h.fail("weapon proxy block entity missing inside the hull at " + proxyPos);
            return null;
        }
        BlockPos chestPos = null;
        for (Direction direction : Direction.values()) {
            BlockPos candidate = proxyPos.relative(direction);
            if (!isFreeHullCell(level, hull, candidate)) {
                continue;
            }
            level.setBlock(candidate, Blocks.CHEST.defaultBlockState(), 3);
            if (level.getBlockEntity(candidate) instanceof ChestBlockEntity) {
                chestPos = candidate.immutable();
                break;
            }
        }
        if (chestPos == null) {
            h.fail("no adjacent chest could be placed next to the hull weapon proxy at " + proxyPos);
            return null;
        }
        if (!access.isCombatWalker() && !access.convertToCombatWalker()) {
            h.fail("could not convert the assembled walker to a combat walker");
            return null;
        }
        WalkerWeaponState weapon = access.getOrCreateWeaponState();
        if (weapon == null || access.getCombatWalkerState() == null) {
            h.fail("combat walker weapon/combat state missing for the CBC big cannon auto-load test");
            return null;
        }
        access.setFireControlArmed(true);
        Vec3 target = mountWorldPivot(mount).add(-8.0D, 1.0D, 1.0D);
        for (int i = 0; i < 100; i++) {
            tickHullOnce(level, core, access, mount, target, 0);
            if (control.cbw$controlledAimErrorDegrees(target) <= CbcCannonMountStation.FIRE_ALIGNMENT_DEGREES) {
                break;
            }
        }
        float error = control.cbw$controlledAimErrorDegrees(target);
        if (error > CbcCannonMountStation.FIRE_ALIGNMENT_DEGREES) {
            h.fail("hull-mounted big cannon did not align before auto-loading: error=" + error
                    + " hullOrientation=" + hull.logicalPose().orientation());
            return null;
        }
        return new HullRig(hull, core, access, weapon, mount, control, big, entity, breech, head,
                mountPos.immutable(), proxyPos, chestPos, target);
    }

    /**
     * One simulated game tick on the real hull rig: record fresh pilot aim/trigger input through the production
     * access API, run the production coordinator (station tick), then step the mount and CBC's mounted big cannon
     * tick (quick-firing breech loading cooldown/animation) synchronously.
     */
    private static void tickHullOnce(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                                     CannonMountBlockEntity mount, Vec3 target, int mask) {
        long now = level.getGameTime();
        access.setAimTarget(target, now);
        access.setPilotTriggerMask(mask, now);
        ArmamentCoordinator.tick(core);
        mount.tick();
        PitchOrientedContraptionEntity entity = mount.getContraption();
        if (entity != null && entity.isAlive() && entity.getContraption() instanceof MountedBigCannonContraption big) {
            big.tick(level, entity);
        }
    }

    // ------------------------------------------------------------------
    // Real-assembly fixture helpers
    // ------------------------------------------------------------------

    @Nullable
    private static Rig assembleRig(GameTestHelper h, String material, String breechPath) {
        ServerLevel level = h.getLevel();
        BlockPos mountPos = h.absolutePos(new BlockPos(2, 1, 2));
        if (!placeBigCannon(level, mountPos, material, breechPath)
                || !(level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount)) {
            h.fail("big cannon mount block entity missing for " + material + "/" + breechPath);
            return null;
        }
        mount.onRedstoneUpdate(true, false, false, false, 0);
        PitchOrientedContraptionEntity entity = mount.getContraption();
        if (!mount.isRunning() || entity == null
                || !(entity.getContraption() instanceof MountedBigCannonContraption big)) {
            h.fail("native big cannon assembly failed for " + material + "/" + breechPath + ": "
                    + (mount.getLastAssemblyException() == null ? "no exception"
                    : mount.getLastAssemblyException().component.getString()));
            return null;
        }
        CbcCannonHeadClassifier.Head head = CbcCannonHeadClassifier.classify(big);
        if (head == null || head.family() != CbcCannonHeadClassifier.Family.BIG_CANNON) {
            h.fail("assembled big cannon is not classified as BIG_CANNON for " + material + "/" + breechPath + ": " + head);
            return null;
        }
        QuickfiringBreechBlockEntity breech = liveQuickfiringBreech(big);
        if (head.breechKind() == CannonMountInfo.BreechKind.QUICKFIRING
                && (breech == null || !head.autoLoadable() || !breech.canBeAutomaticallyLoaded())) {
            h.fail("quick-firing big cannon fixture is not live auto-loadable: head=" + head + " breech=" + breech);
            return null;
        }
        return new Rig(mount, big, entity, breech, head, mountPos.immutable());
    }

    /**
     * Places and assembles the standard mounted big cannon used by the S2/S6 tests: two barrels, one chamber and
     * the requested breech opening towards -X (WEST) with the breech on the +X side of the chamber, mounted on a
     * vanilla CBC cannon mount at {@code mountPos}. The mount is not assembled here.
     */
    private static boolean placeBigCannon(ServerLevel level, BlockPos mountPos, String material, String breechPath) {
        Direction facing = Direction.WEST;
        Block barrel = cbcBlock(material + "_cannon_barrel");
        Block chamber = cbcBlock(material + "_cannon_chamber");
        Block breech = cbcBlock(breechPath);
        Block mountBlock = cbcBlock("cannon_mount");
        level.setBlock(mountPos.offset(-2, 2, 0), barrel.defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing), 3);
        level.setBlock(mountPos.offset(-1, 2, 0), barrel.defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing), 3);
        level.setBlock(mountPos.offset(0, 2, 0), chamber.defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing), 3);
        // A screw breech's cannon-facing side is the opposite of its property facing.
        Direction breechFacing = breech.defaultBlockState().getBlock() instanceof ScrewBreechBlock
                ? facing.getOpposite() : facing;
        level.setBlock(mountPos.offset(1, 2, 0), breech.defaultBlockState()
                .setValue(BlockStateProperties.FACING, breechFacing), 3);
        for (int dx = -2; dx <= 1; dx++) {
            BigCannonBlock.onPlace(level, mountPos.offset(dx, 2, 0));
        }
        level.setBlock(mountPos, mountBlock.defaultBlockState()
                .setValue(CannonMountBlock.HORIZONTAL_FACING, facing)
                .setValue(CannonMountBlock.VERTICAL_DIRECTION, Direction.DOWN), 3);
        return level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity;
    }

    @Nullable
    private static QuickfiringBreechBlockEntity liveQuickfiringBreech(MountedBigCannonContraption big) {
        BlockPos startPos = big.getStartPos();
        Direction orientation = big.initialOrientation();
        if (startPos == null || orientation == null) {
            return null;
        }
        BlockEntity breech = big.presentBlockEntities.get(startPos.relative(orientation.getOpposite()));
        return breech instanceof QuickfiringBreechBlockEntity quickfiring ? quickfiring : null;
    }

    /** Runs CBC's own animation tick until the quick-firing breech reports itself automatic-loadable again. */
    private static boolean finishCbcLoadingCooldown(QuickfiringBreechBlockEntity breech) {
        for (int i = 0; i < 400 && !breech.canBeAutomaticallyLoaded(); i++) {
            breech.tickAnimation();
        }
        return breech.canBeAutomaticallyLoaded();
    }

    /** Cannon contents at the CBC chamber ({@code startPos}); read-only through the public block-entity API. */
    @Nullable
    private static StructureTemplate.StructureBlockInfo chamberInfo(MountedBigCannonContraption big) {
        BlockEntity be = big.presentBlockEntities.get(big.getStartPos());
        if (!(be instanceof IBigCannonBlockEntity cannon)) {
            return null;
        }
        return ((BigCannonBehavior) cannon.cannonBehavior()).block();
    }

    /** Cannon contents one step forward of the chamber (where a loaded projectile moves once a cartridge is in). */
    @Nullable
    private static StructureTemplate.StructureBlockInfo forwardInfo(MountedBigCannonContraption big) {
        BlockEntity be = big.presentBlockEntities.get(big.getStartPos().relative(big.initialOrientation()));
        return be instanceof IBigCannonBlockEntity cannon ? ((BigCannonBehavior) cannon.cannonBehavior()).block() : null;
    }

    private static boolean isAir(@Nullable StructureTemplate.StructureBlockInfo info) {
        return info == null || info.state().isAir();
    }

    private static Block blockOf(@Nullable StructureTemplate.StructureBlockInfo info) {
        return info == null ? Blocks.AIR : info.state().getBlock();
    }

    /** CBC's own spent cartridge left in the chamber after a shot: big_cartridge[filled=false], power 0. */
    private static boolean isSpentCartridgeChamber(MountedBigCannonContraption big, Item cartridgeItem) {
        StructureTemplate.StructureBlockInfo info = chamberInfo(big);
        return info != null && info.state().getBlock() == Block.byItem(cartridgeItem)
                && info.state().hasProperty(BigCartridgeBlock.FILLED)
                && !info.state().getValue(BigCartridgeBlock.FILLED)
                && Math.abs(BigCartridgeBlock.getPowerFromData(info)) < 1.0E-4F;
    }

    /**
     * A positive cartridge loaded at the chamber by CBC's own hand-loading path with the expected stored
     * propellant power. CBC's {@code getHandloadingInfo} leaves {@code FILLED} at its default false and stores
     * the charge in the {@code Power} tag, so the native loaded state is {@code big_cartridge[filled=false]} with
     * positive power.
     */
    private static boolean isLoadedCartridge(MountedBigCannonContraption big, Item cartridgeItem, float expectedPower) {
        StructureTemplate.StructureBlockInfo info = chamberInfo(big);
        return info != null && info.state().getBlock() == Block.byItem(cartridgeItem)
                && info.state().hasProperty(BigCartridgeBlock.FILLED)
                && !info.state().getValue(BigCartridgeBlock.FILLED)
                && Math.abs(BigCartridgeBlock.getPowerFromData(info) - expectedPower) < 1.0E-4F;
    }

    private static String blockName(@Nullable StructureTemplate.StructureBlockInfo info) {
        if (info == null) {
            return "<none>";
        }
        BlockState state = info.state();
        String name = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        if (state.hasProperty(BigCartridgeBlock.FILLED)) {
            name += "[filled=" + state.getValue(BigCartridgeBlock.FILLED) + ",power="
                    + BigCartridgeBlock.getPowerFromData(info) + "]";
        }
        return name;
    }

    private static ItemStack named(ItemStack stack, String name) {
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static ResourceLocation cbc(String path) {
        return ResourceLocation.fromNamespaceAndPath(CBC, path);
    }

    private static Item cbcItem(String path) {
        return BuiltInRegistries.ITEM.get(cbc(path));
    }

    private static Block cbcBlock(String path) {
        return BuiltInRegistries.BLOCK.get(cbc(path));
    }

    // ------------------------------------------------------------------
    // Containers, drops and the controlled source handler
    // ------------------------------------------------------------------

    @Nullable
    private static ChestBlockEntity placeChest(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 3);
        return level.getBlockEntity(pos) instanceof ChestBlockEntity chest ? chest : null;
    }

    private static void clearChest(ChestBlockEntity chest) {
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            chest.setItem(slot, ItemStack.EMPTY);
        }
        chest.setChanged();
    }

    private static int countItem(ChestBlockEntity chest, Item item) {
        int total = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** Counts stacks with the exact item and components of {@code sample}; the sample's count is ignored. */
    private static int countMatching(ChestBlockEntity chest, ItemStack sample) {
        int total = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, sample)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** Counts emptied big cartridges (POWER = 0, whether carried as a component or absent) stored in {@code chest}. */
    private static int countPowerZeroCartridges(ChestBlockEntity chest) {
        int total = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (!stack.isEmpty() && stack.is(cbcItem("big_cartridge")) && BigCartridgeBlockItem.getPower(stack) == 0) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static int countDropped(ServerLevel level, BlockPos around, Item item) {
        AABB search = new AABB(around).inflate(4.0D);
        int total = 0;
        for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, search,
                candidate -> candidate.isAlive() && !candidate.getItem().isEmpty() && candidate.getItem().is(item))) {
            total += entity.getItem().getCount();
        }
        return total;
    }

    @Nullable
    private static ItemEntity droppedItem(ServerLevel level, BlockPos around, Item item) {
        AABB search = new AABB(around).inflate(4.0D);
        for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, search,
                candidate -> candidate.isAlive() && !candidate.getItem().isEmpty() && candidate.getItem().is(item))) {
            return entity;
        }
        return null;
    }

    private static int countAnyDropped(ServerLevel level, BlockPos around) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(around).inflate(4.0D), ItemEntity::isAlive).size();
    }

    private static void discardDrops(ServerLevel level, BlockPos around) {
        AABB search = new AABB(around).inflate(4.0D);
        for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, search, Entity -> true)) {
            entity.discard();
        }
    }

    /**
     * Controlled source handler for the rollback tests: a real single-item-capable slot list that can flip CBC's
     * loading cooldown during the actual extraction (making the real native call refuse the extracted item),
     * refuse returned items, or hand back an unexpected stack from the actual extraction.
     */
    private static final class TestSource implements IItemHandler {
        enum Mode {
            NORMAL,
            FLIP_COOLDOWN_ON_EXTRACT,
            FLIP_COOLDOWN_AND_REFUSE_INSERT,
            RETURN_WRONG_ON_EXTRACT
        }

        private final List<ItemStack> slots = new ArrayList<>();
        private Mode mode = Mode.NORMAL;
        /** When true, only the simulated single-item extraction is refused (no actual extraction is attempted). */
        private boolean refuseSimulatedExtract;
        @Nullable
        private Runnable onActualExtract;

        private TestSource(ItemStack... initial) {
            reset(initial);
        }

        private void reset(ItemStack... initial) {
            slots.clear();
            for (ItemStack stack : initial) {
                slots.add(stack.copy());
            }
        }

        private int count(Item item) {
            int total = 0;
            for (ItemStack stack : slots) {
                if (!stack.isEmpty() && stack.is(item)) {
                    total += stack.getCount();
                }
            }
            return total;
        }

        @Override
        public int getSlots() {
            return slots.size();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slots.get(slot);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (stack == null || stack.isEmpty()) {
                return ItemStack.EMPTY;
            }
            if (mode == Mode.FLIP_COOLDOWN_AND_REFUSE_INSERT) {
                return stack.copy();
            }
            ItemStack current = slots.get(slot);
            int limit = Math.min(64, stack.getMaxStackSize());
            int accepted;
            if (current.isEmpty()) {
                accepted = Math.min(stack.getCount(), limit);
            } else if (ItemStack.isSameItemSameComponents(current, stack)) {
                accepted = Math.min(stack.getCount(), limit - current.getCount());
            } else {
                accepted = 0;
            }
            if (accepted <= 0) {
                return stack.copy();
            }
            if (!simulate) {
                if (current.isEmpty()) {
                    slots.set(slot, stack.copyWithCount(accepted));
                } else {
                    current.grow(accepted);
                }
            }
            return accepted >= stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - accepted);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            ItemStack current = slots.get(slot);
            if (current.isEmpty() || amount <= 0) {
                return ItemStack.EMPTY;
            }
            if (simulate && refuseSimulatedExtract) {
                return ItemStack.EMPTY;
            }
            int taken = Math.min(amount, current.getCount());
            if (simulate) {
                return current.copyWithCount(taken);
            }
            ItemStack removed = current.copyWithCount(taken);
            current.shrink(taken);
            if (current.isEmpty()) {
                slots.set(slot, ItemStack.EMPTY);
            }
            if (onActualExtract != null) {
                onActualExtract.run();
            }
            if (mode == Mode.RETURN_WRONG_ON_EXTRACT) {
                return new ItemStack(Items.STICK, 2);
            }
            return removed;
        }

        @Override
        public int getSlotLimit(int slot) {
            return 64;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return true;
        }
    }

    // ------------------------------------------------------------------
    // Real Sable hull helpers (same fixture pattern as CbcCannonOrdnanceGameTests)
    // ------------------------------------------------------------------

    private static Vec3 mountWorldPivot(CannonMountBlockEntity mount) {
        SubLevel sub = Sable.HELPER.getContaining(mount.getContraption());
        Vec3 local = mount.getContraption().position();
        return sub == null ? local : sub.logicalPose().transformPosition(local);
    }

    @Nullable
    private static BlockPos findRigOrigin(ServerLevel level, SubLevel hull, BlockPos core) {
        for (int dy = 8; dy >= -4; dy--) {
            for (int dx = 8; dx <= 24; dx++) {
                for (int dz = -8; dz <= 8; dz++) {
                    BlockPos mountPos = core.offset(dx, dy, dz);
                    if (isFreeRigVolume(level, hull, mountPos)) {
                        return mountPos;
                    }
                }
            }
        }
        return null;
    }

    private static boolean isFreeRigVolume(ServerLevel level, SubLevel hull, BlockPos mountPos) {
        BlockPos[] rig = {
                mountPos,
                mountPos.above(),
                mountPos.offset(-2, 2, 0), mountPos.offset(-1, 2, 0),
                mountPos.offset(0, 2, 0), mountPos.offset(1, 2, 0)
        };
        for (BlockPos pos : rig) {
            if (!level.getBlockState(pos).isAir() || !hull.equals(Sable.HELPER.getContaining(level, pos))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Finds free hull space for the weapon proxy with at least one (preferably two) free direct neighbours for
     * chests, avoiding the already placed rig.
     */
    @Nullable
    private static BlockPos findProxySite(ServerLevel level, SubLevel hull, BlockPos core) {
        BlockPos fallback = null;
        for (int dy = 10; dy >= -6; dy--) {
            for (int dx = 4; dx <= 32; dx++) {
                for (int dz = -12; dz <= 12; dz++) {
                    BlockPos pos = core.offset(dx, dy, dz);
                    if (!isFreeHullCell(level, hull, pos)) {
                        continue;
                    }
                    int freeNeighbours = 0;
                    for (Direction direction : Direction.values()) {
                        if (isFreeHullCell(level, hull, pos.relative(direction))) {
                            freeNeighbours++;
                        }
                    }
                    if (freeNeighbours >= 2) {
                        return pos;
                    }
                    if (freeNeighbours >= 1 && fallback == null) {
                        fallback = pos;
                    }
                }
            }
        }
        return fallback;
    }

    private static boolean isFreeHullCell(ServerLevel level, SubLevel hull, BlockPos pos) {
        return level.getBlockState(pos).isAir() && hull.equals(Sable.HELPER.getContaining(level, pos));
    }

    private static BlockPos giantPad(ServerLevel level, int slot) {
        BlockPos pad = new BlockPos(slot * 96, 100, 0);
        for (int cx = pad.getX() - 40 >> 4; cx <= pad.getX() + 40 >> 4; cx++) {
            for (int cz = pad.getZ() - 40 >> 4; cz <= pad.getZ() + 130 >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
            }
        }
        for (int x = -20; x < 20; x++) {
            for (int z = -20; z < 160; z++) {
                level.setBlock(pad.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 3);
                for (int y = 1; y < 42; y++) {
                    level.setBlock(pad.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        return pad;
    }

    @Nullable
    private static SubLevel findWalker(GameTestHelper h, BlockPos pad) {
        BoundingBox3d box = new BoundingBox3d(pad.getX() - 30, pad.getY() - 4, pad.getZ() - 30,
                pad.getX() + 30, pad.getY() + 40, pad.getZ() + 140);
        for (SubLevel sub : Sable.HELPER.getAllIntersecting(h.getLevel(), box)) {
            if (WalkerTracker.coreOf(sub) != null) {
                return sub;
            }
        }
        return null;
    }

    @Nullable
    private static WalkerCoreBlockEntity coreAt(ServerLevel level, SubLevel sub) {
        BlockPos pos = WalkerTracker.coreOf(sub);
        return pos != null ? WalkerCoreBlockEntity.at(level, pos) : null;
    }
}
