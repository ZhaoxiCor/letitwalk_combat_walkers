package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.TrainingHandWeaponItem;
import com.combatwalkers.content.TrainingAutocannonProjectile;
import com.combatwalkers.content.TrainingMachineGunProjectile;
import com.combatwalkers.content.WalkerFirearm;
import com.combatwalkers.content.WalkerWeaponCombat;
import com.combatwalkers.content.WalkerWeaponRules;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import com.mojang.authlib.GameProfile;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CombatWalkerFiringCostGameTests {
    private static final double EPS = 1.0E-6D;

    private CombatWalkerFiringCostGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    @GameTest(template = "chair_test", batch = "firing_cost")
    public static void trainingWeaponsPerShotPowerAndHeat(GameTestHelper h) {
        ItemStack smg = new ItemStack(ModRegistry.TRAINING_SMG.get());
        ItemStack cannon = new ItemStack(ModRegistry.TRAINING_AUTOCANNON.get());
        if (!(smg.getItem() instanceof TrainingHandWeaponItem smgFirearm)
                || !(cannon.getItem() instanceof TrainingHandWeaponItem cannonFirearm)) {
            h.fail("training weapons must be TrainingHandWeaponItem firearms");
            return;
        }
        // Per-shot values come from the fire interval: 0.5/s * interval / 20.
        checkStat(h, "SMG energy per shot", smgFirearm.energyPerShot(smg), 0.075D);
        checkStat(h, "SMG heat per shot", smgFirearm.heatPerShot(smg), 0.075D);
        checkStat(h, "autocannon energy per shot", cannonFirearm.energyPerShot(cannon), 0.25D);
        checkStat(h, "autocannon heat per shot", cannonFirearm.heatPerShot(cannon), 0.25D);
        checkStat(h, "SMG sustained energy per second",
                smgFirearm.energyPerShot(smg) * CombatWalkerState.TICKS_PER_SECOND
                        / smgFirearm.fireIntervalTicks(smg), TrainingHandWeaponItem.TARGET_ENERGY_PER_SECOND);
        checkStat(h, "SMG sustained heat per second",
                smgFirearm.heatPerShot(smg) * CombatWalkerState.TICKS_PER_SECOND
                        / smgFirearm.fireIntervalTicks(smg), TrainingHandWeaponItem.TARGET_HEAT_PER_SECOND);
        checkStat(h, "autocannon sustained energy per second",
                cannonFirearm.energyPerShot(cannon) * CombatWalkerState.TICKS_PER_SECOND
                        / cannonFirearm.fireIntervalTicks(cannon), TrainingHandWeaponItem.TARGET_ENERGY_PER_SECOND);
        checkStat(h, "autocannon sustained heat per second",
                cannonFirearm.heatPerShot(cannon) * CombatWalkerState.TICKS_PER_SECOND
                        / cannonFirearm.fireIntervalTicks(cannon), TrainingHandWeaponItem.TARGET_HEAT_PER_SECOND);

        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos handPos = h.absolutePos(new BlockPos(2, 1, 1));
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker()) {
            h.fail("could not convert test walker");
            return;
        }
        access.setFireControlArmed(true);
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (combat == null || state == null) {
            h.fail("combat or weapon state missing");
            return;
        }

        // Two real autocannon shots: each spends 0.25 energy and adds 0.25 heat.
        state.setWeapon(handPos, cannon);
        if (!state.setAmmoFilter(handPos, new ItemStack(Items.IRON_INGOT))) {
            h.fail("autocannon setup rejected its real iron-ingot ammo mark");
            return;
        }
        WalkerWeaponState.HandEntry entry = state.handEntry(handPos);
        entry.setMagazine(new ItemStack(Items.IRON_INGOT), 10);
        access.setFireHeld(true, false, 0L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 0L);
        if (entry.magazine() != 9 || entry.fireCooldown() != 10) {
            h.fail("autocannon did not fire once: mag=" + entry.magazine()
                    + " cooldown=" + entry.fireCooldown());
            return;
        }
        checkStat(h, "capacitance after 1 autocannon shot", combat.capacitance(), 9.75D);
        checkStat(h, "heat after 1 autocannon shot", combat.heat(), 0.25D);
        // The physical autocannon projectile must spawn at the muzzle origin the
        // fire path resolved, without an extra forward offset. With no arm rig in
        // this test the fallback muzzle is the hand block centre facing +Z.
        List<TrainingAutocannonProjectile> projectiles = level.getEntitiesOfClass(
                TrainingAutocannonProjectile.class, new AABB(handPos).inflate(6.0D));
        if (projectiles.isEmpty()) {
            h.fail("autocannon shot did not spawn a projectile");
            return;
        }
        Vec3 expectedSpawn = Vec3.atCenterOf(handPos);
        if (projectiles.get(0).position().distanceToSqr(expectedSpawn) > 1.0E-8D) {
            h.fail("autocannon projectile spawned off the muzzle: expected " + expectedSpawn
                    + " got " + projectiles.get(0).position());
            return;
        }
        Vec3 projectileDirection = projectiles.get(0).getDeltaMovement().normalize();
        if (projectileDirection.dot(new Vec3(0.0D, 0.0D, 1.0D)) < 0.999D) {
            h.fail("autocannon projectile did not fly forward from the muzzle: " + projectileDirection);
            return;
        }
        entry.setFireCooldown(0);
        access.setFireHeld(true, false, 1L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 1L);
        checkStat(h, "capacitance after 2 autocannon shots", combat.capacitance(), 9.5D);
        checkStat(h, "heat after 2 autocannon shots", combat.heat(), 0.5D);

        // A real SMG shot: spends 0.075 energy and adds 0.075 heat.
        WalkerWeaponState.HandMutation swap = state.replaceWeapon(handPos, smg);
        if (!swap.changed() || swap.ejected().size() != 1
                || !swap.ejected().get(0).is(Items.IRON_INGOT)
                || swap.ejected().get(0).getCount() != 8) {
            h.fail("swapping the gun with 8 live autocannon rounds must return exactly 8 iron ingots: "
                    + swap.ejected());
            return;
        }
        entry = state.handEntry(handPos);
        if (!state.setAmmoFilter(handPos, new ItemStack(Items.IRON_NUGGET))) {
            h.fail("SMG setup rejected its real iron-nugget ammo mark");
            return;
        }
        entry.setMagazine(new ItemStack(Items.IRON_NUGGET), 30);
        access.setFireHeld(true, false, 2L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 2L);
        if (entry.magazine() != 29 || entry.fireCooldown() != 3) {
            h.fail("SMG did not fire once: mag=" + entry.magazine()
                    + " cooldown=" + entry.fireCooldown());
            return;
        }
        checkStat(h, "capacitance after SMG shot", combat.capacitance(), 9.425D);
        checkStat(h, "heat after SMG shot", combat.heat(), 0.575D);
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "firing_cost")
    public static void trainingWeaponsRequireWalkerPower(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos handPos = h.absolutePos(new BlockPos(2, 1, 1));
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        access.convertToCombatWalker();
        access.setFireControlArmed(true);
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (combat == null || state == null) {
            h.fail("combat or weapon state missing");
            return;
        }
        state.setWeapon(handPos, new ItemStack(ModRegistry.TRAINING_AUTOCANNON.get()));
        WalkerWeaponState.HandEntry entry = state.handEntry(handPos);
        entry.setMagazine(10);
        combat.addCapacitance(-9.8D); // 0.2 left, less than one 0.25 autocannon shot.
        checkStat(h, "low capacitance setup", combat.capacitance(), 0.2D);

        access.setFireHeld(true, false, 0L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 0L);
        if (entry.magazine() != 10 || entry.fireCooldown() != 0) {
            h.fail("shot fired without enough power: mag=" + entry.magazine()
                    + " cooldown=" + entry.fireCooldown());
            return;
        }
        checkStat(h, "capacitance after failed shot", combat.capacitance(), 0.2D);
        checkStat(h, "heat after failed shot", combat.heat(), 0.0D);

        // Top up to exactly one shot's cost: the shot now fires and empties the charge.
        combat.addCapacitance(0.05D);
        checkStat(h, "exact-shot capacitance setup", combat.capacitance(), 0.25D);
        access.setFireHeld(true, false, 1L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 1L);
        if (entry.magazine() != 9 || entry.fireCooldown() != 10) {
            h.fail("shot did not fire with exactly enough power: mag=" + entry.magazine()
                    + " cooldown=" + entry.fireCooldown());
            return;
        }
        checkStat(h, "capacitance after exact-cost shot", combat.capacitance(), 0.0D);
        checkStat(h, "heat after exact-cost shot", combat.heat(), 0.25D);
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "firing_cost")
    public static void firingHeatDoesNotPausePassiveDissipation(GameTestHelper h) {
        // Passive base dissipation (no water): 5.0 -> 4.9 over one second.
        CombatWalkerState base = new CombatWalkerState();
        base.setHeat(5.0D);
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            base.tickHeat(false, false);
        }
        checkStat(h, "base dissipation alone", base.heat(), 4.9D);

        // Firing heat is added after each tick's dissipation. Cooling is still
        // applied on every one of the 20 ticks, so the difference is exactly the
        // gross heat produced: 20 shots * 0.075 = 1.5.
        CombatWalkerState firing = new CombatWalkerState();
        firing.setHeat(5.0D);
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            firing.tickHeat(false, false);
            firing.addHeat(0.075D);
        }
        checkStat(h, "heat with firing while dissipating", firing.heat(), 6.4D);
        checkStat(h, "gross firing heat over 1s", firing.heat() - base.heat(), 1.5D);

        // Water-boosted dissipation (1/s): 5.0 -> 4.0 over one second.
        CombatWalkerState wetBase = new CombatWalkerState();
        wetBase.setHeat(5.0D);
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            wetBase.tickHeat(false, true);
        }
        checkStat(h, "water-boosted dissipation alone", wetBase.heat(), 4.0D);

        CombatWalkerState wetFiring = new CombatWalkerState();
        wetFiring.setHeat(5.0D);
        for (int i = 0; i < CombatWalkerState.TICKS_PER_SECOND; i++) {
            wetFiring.tickHeat(false, true);
            wetFiring.addHeat(0.075D);
        }
        checkStat(h, "heat with firing while water-boosted", wetFiring.heat(), 5.5D);
        checkStat(h, "gross firing heat with water boost", wetFiring.heat() - wetBase.heat(), 1.5D);
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "firing_cost")
    public static void fireControlInsuranceBlocksBothHands(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos leftHand = h.absolutePos(new BlockPos(2, 1, 1));
        BlockPos rightHand = h.absolutePos(new BlockPos(2, 1, 2));
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        access.convertToCombatWalker();
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (combat == null || state == null) {
            h.fail("combat or weapon state missing");
            return;
        }
        ItemStack smg = new ItemStack(ModRegistry.TRAINING_SMG.get());
        state.setWeapon(leftHand, smg);
        state.setWeapon(rightHand, smg);
        WalkerWeaponState.HandEntry left = state.handEntry(leftHand);
        WalkerWeaponState.HandEntry right = state.handEntry(rightHand);
        left.setMagazine(30);
        right.setMagazine(30);

        // Fresh walker defaults to insurance ON (fire control locked).
        if (access.isFireControlArmed() || WalkerWeaponCombat.fireControlAllowsFire(access)) {
            h.fail("fresh combat walker must default to fire control locked");
            return;
        }
        access.setFireHeld(true, true, 0L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, leftHand, 0L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_RIGHT, rightHand, 0L);
        if (left.magazine() != 30 || right.magazine() != 30
                || left.fireCooldown() != 0 || right.fireCooldown() != 0
                || combat.capacitance() != 10.0D || combat.heat() != 0.0D) {
            h.fail("locked fire control allowed a hand weapon to fire: leftMag=" + left.magazine()
                    + " rightMag=" + right.magazine() + " cap=" + combat.capacitance()
                    + " heat=" + combat.heat());
            return;
        }

        // Unlocked: both hands fire.
        access.setFireControlArmed(true);
        access.setFireHeld(true, true, 1L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, leftHand, 1L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_RIGHT, rightHand, 1L);
        if (left.magazine() != 29 || right.magazine() != 29
                || left.fireCooldown() != 3 || right.fireCooldown() != 3) {
            h.fail("unlocked fire control did not allow both hands to fire: leftMag=" + left.magazine()
                    + " rightMag=" + right.magazine());
            return;
        }
        checkStat(h, "capacitance after both hands fire", combat.capacitance(), 9.85D);
        checkStat(h, "heat after both hands fire", combat.heat(), 0.15D);

        // Re-enabling insurance disarms immediately and clears held triggers.
        access.setFireControlArmed(false);
        if (access.isFireControlArmed() || WalkerWeaponCombat.fireControlAllowsFire(access)
                || access.isFireHeld(true, 1L) || access.isFireHeld(false, 1L)) {
            h.fail("disarming fire control did not clear armed state / held triggers");
            return;
        }
        // Even if fire input is latched again directly, the gate still blocks both
        // hands. The same central predicate is what future mounted weapons use.
        left.setFireCooldown(0);
        right.setFireCooldown(0);
        access.setFireHeld(true, true, 2L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, leftHand, 2L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_RIGHT, rightHand, 2L);
        if (left.magazine() != 29 || right.magazine() != 29) {
            h.fail("disarmed fire control still allowed firing: leftMag=" + left.magazine()
                    + " rightMag=" + right.magazine());
            return;
        }
        checkStat(h, "capacitance after blocked shots", combat.capacitance(), 9.85D);
        checkStat(h, "heat after blocked shots", combat.heat(), 0.15D);
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "firing_cost")
    public static void smgFollowsMuzzleNotAimTargetAndKnocksBack(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos handPos = h.absolutePos(new BlockPos(2, 1, 1));
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        access.convertToCombatWalker();
        access.setFireControlArmed(true);
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (state == null) {
            h.fail("weapon state missing");
            return;
        }
        SeatedTestPlayer pilot = new SeatedTestPlayer(level, new GameProfile(UUID.randomUUID(), "smg-pilot"));
        access.bindAuthenticatedPilot(pilot, 0L);
        state.setWeapon(handPos, new ItemStack(ModRegistry.TRAINING_SMG.get()));
        WalkerWeaponState.HandEntry entry = state.handEntry(handPos);
        entry.setMagazine(30);

        Vec3 muzzle = Vec3.atCenterOf(handPos);
        pilot.setPos(muzzle.x, muzzle.y, muzzle.z);
        Pillager target = EntityType.PILLAGER.create(level);
        if (target == null) {
            h.fail("could not create hostile target");
            return;
        }
        target.setNoAi(true);
        target.setPos(muzzle.x, muzzle.y - 0.4D, muzzle.z + 3.0D);
        if (!level.addFreshEntity(target)) {
            h.fail("could not add hostile target");
            return;
        }
        float healthBefore = target.getHealth();

        // Deliberately point the pilot aim target well off the gun axis. A shot
        // must follow the hand/gun forward axis, not home toward this target.
        access.setAimTarget(muzzle.add(8.0D, 6.0D, 0.0D), 0L);
        access.setFireHeld(true, false, 0L);
        WalkerWeaponCombat.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 0L);
        if (entry.magazine() != 29) {
            h.fail("SMG did not fire: mag=" + entry.magazine());
            return;
        }
        if (target.getHealth() >= healthBefore) {
            h.fail("SMG missed the target straight ahead of its muzzle; aim target may have redirected the shot");
            return;
        }
        if (target.getLastHurtByMob() != pilot) {
            h.fail("SMG damage was not attributed to the authenticated pilot: lastHurtByMob="
                    + target.getLastHurtByMob());
            return;
        }
        Vec3 knockback = target.getDeltaMovement();
        if (knockback.z < 0.3D || Math.abs(knockback.x) > 1.0E-6D) {
            h.fail("SMG knockback should push the target forward like a bare-hand hit, got " + knockback);
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "firing_cost")
    public static void heldWeaponMuzzleMatchesRendererGeometry(GameTestHelper h) {
        // Drooping 90 degrees straight down, back of hand facing +Z. The rendered
        // barrel tip is 0.8 down the aim axis plus 0.19125 toward the dorsal side.
        Vec3 droopMuzzle = WalkerWeaponRules.heldWeaponMuzzle(
                new Vec3(1.0D, 2.0D, 3.0D), new Vec3(0.0D, -1.0D, 0.0D), new Vec3(0.0D, 0.0D, 1.0D), 0.80D);
        checkVec(h, "droop muzzle", droopMuzzle,
                new Vec3(1.0D, 1.2D, 3.0D + WalkerWeaponRules.HELD_WEAPON_DORSAL_OFFSET));

        // Aiming north with the dorsal side to the west.
        Vec3 northMuzzle = WalkerWeaponRules.heldWeaponMuzzle(
                Vec3.ZERO, new Vec3(0.0D, 0.0D, -1.0D), new Vec3(-1.0D, 0.0D, 0.0D), 0.80D);
        checkVec(h, "north muzzle", northMuzzle,
                new Vec3(-WalkerWeaponRules.HELD_WEAPON_DORSAL_OFFSET, 0.0D, -0.80D));

        // Degenerate parallel outward uses the renderer's up-hint fallback.
        Vec3 parallelMuzzle = WalkerWeaponRules.heldWeaponMuzzle(
                Vec3.ZERO, new Vec3(1.0D, 0.0D, 0.0D), new Vec3(1.0D, 0.0D, 0.0D), 0.80D);
        checkVec(h, "parallel muzzle", parallelMuzzle,
                new Vec3(0.80D, WalkerWeaponRules.HELD_WEAPON_DORSAL_OFFSET, 0.0D));

        if (WalkerWeaponRules.dorsalAxis(new Vec3(0.0D, -1.0D, 0.0D), new Vec3(0.0D, 0.0D, 1.0D))
                .dot(new Vec3(0.0D, -1.0D, 0.0D)) > 1.0E-6D) {
            h.fail("dorsal axis must stay perpendicular to the drooping aim axis");
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "firing_cost")
    public static void smgTracerExtendsForwardFromMuzzle(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        TrainingMachineGunProjectile tracer = new TrainingMachineGunProjectile(
                ModRegistry.TRAINING_MACHINE_GUN_PROJECTILE.get(), level);
        Vec3 start = new Vec3(12.5D, 70.25D, 3.5D);
        Vec3 direction = new Vec3(0.0D, 0.0D, 1.0D);
        tracer.configureVisualTracer(start, direction, 8.0F, 16.0F);
        if (tracer.getTotalDisplacement() != 0.0D
                || tracer.xo != start.x || tracer.xOld != start.x || tracer.zo != start.z) {
            h.fail("visual tracer not initialised at the muzzle: total=" + tracer.getTotalDisplacement()
                    + " xo=" + tracer.xo + " xOld=" + tracer.xOld);
            return;
        }
        tracer.tick();
        Vec3 firstHead = start.add(direction.scale(8.0D));
        if (tracer.position().distanceToSqr(firstHead) > 1.0E-8D
                || tracer.getTotalDisplacement() != 8.0D
                || tracer.xo != start.x || tracer.xOld != start.x) {
            h.fail("first tracer tick mismatch: pos=" + tracer.position()
                    + " total=" + tracer.getTotalDisplacement() + " xo=" + tracer.xo + " xOld=" + tracer.xOld);
            return;
        }
        // Mirror CBC's tracer formula for the first tick: at every partial frame
        // the segment tail (head minus drawn length) must stay at the muzzle.
        double moved = tracer.position().subtract(new Vec3(tracer.xOld, tracer.yOld, tracer.zOld)).length();
        for (double partial : new double[]{0.0D, 0.25D, 0.5D, 0.75D, 1.0D}) {
            Vec3 head = new Vec3(
                    tracer.xo + (tracer.getX() - tracer.xo) * partial,
                    tracer.yo + (tracer.getY() - tracer.yo) * partial,
                    tracer.zo + (tracer.getZ() - tracer.zo) * partial);
            double cumulative = tracer.getTotalDisplacement() - moved * (1.0D - partial);
            double drawn = Math.min(moved, cumulative);
            Vec3 tail = head.subtract(direction.scale(drawn));
            if (tail.distanceToSqr(start) > 1.0E-8D) {
                h.fail("tracer tail left the muzzle at partial " + partial + ": tail=" + tail);
                return;
            }
        }
        tracer.tick();
        if (!tracer.isRemoved() && tracer.getTotalDisplacement() != 16.0D) {
            h.fail("second tracer tick did not accumulate displacement: " + tracer.getTotalDisplacement());
            return;
        }
        tracer.tick();
        if (!tracer.isRemoved()) {
            h.fail("finished visual tracer was not discarded");
            return;
        }
        h.succeed();
    }

    private static void checkVec(GameTestHelper h, String name, Vec3 actual, Vec3 expected) {
        if (actual.distanceToSqr(expected) > EPS * EPS) {
            h.fail(name + " mismatch: expected " + expected + " got " + actual);
        }
    }

    private static void checkStat(GameTestHelper h, String name, double actual, double expected) {
        if (Math.abs(actual - expected) > EPS) {
            h.fail(name + " mismatch: expected " + expected + " got " + actual);
        }
    }
}
