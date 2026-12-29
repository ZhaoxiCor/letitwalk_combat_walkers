package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.AimIntent;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.ExecutionStatus;
import com.combatwalkers.armament.contract.StationTickContext;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.armament.own.TrainingFirearmStation;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.TrainingAutocannonItem;
import com.combatwalkers.content.WalkerFirearm;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.gametest.WalkerEquipmentTestSupport;
import com.combatwalkers.firecontrol.model.AssistAimState;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.model.PilotAimInput;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.combatwalkers.firecontrol.sensor.AssistTargetSensor;
import com.combatwalkers.firecontrol.sensor.TargetObservation;
import com.combatwalkers.firecontrol.track.AssistAimTracker;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import com.combatwalkers.network.CombatWalkerAssistAimPayload;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.demo.DemoWalkers;
import dev.letitwalk.walker.WalkerAssembler;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AssistAimGameTests {
    private AssistAimGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    private static void clearTestVolume(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        for (int x = 0; x <= 8; x++) {
            for (int y = 1; y <= 5; y++) {
                for (int z = 0; z <= 8; z++) {
                    level.setBlockAndUpdate(h.absolutePos(new BlockPos(x, y, z)),
                            Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    private static Vec3 clearOrigin(GameTestHelper h) {
        return Vec3.atCenterOf(h.absolutePos(new BlockPos(0, 2, 2)));
    }

    private static Pillager spawnPillager(GameTestHelper h, Vec3 center) {
        Pillager pillager = EntityType.PILLAGER.create(h.getLevel());
        if (pillager == null) {
            throw new IllegalStateException("could not create pillager");
        }
        pillager.setNoAi(true);
        pillager.setNoGravity(true);
        pillager.setSilent(true);
        pillager.setPos(center.x, center.y - pillager.getBbHeight() / 2.0D, center.z);
        h.getLevel().addFreshEntity(pillager);
        return pillager;
    }

    private static PilotAimInput input(Vec3 origin, Vec3 direction, long time) {
        return new PilotAimInput(origin, direction, null, time);
    }

    @GameTest(template = "chair_test", batch = "assist_aim")
    public static void assistSelectsNearestAngleBeforeWorldDistance(GameTestHelper h) {
        clearTestVolume(h);
        ServerLevel level = h.getLevel();
        TestWalkerCore core = new TestWalkerCore(h.absolutePos(new BlockPos(4, 1, 4)));
        core.setLevel(level);
        Vec3 origin = clearOrigin(h);
        Vec3 look = new Vec3(1.0D, 0.0D, 0.0D);
        LivingEntity bestAngle = spawnPillager(h, origin.add(
                6.0D, 0.0D, Math.tan(Math.toRadians(6.0D)) * 6.0D));
        LivingEntity closerButWiderAngle = spawnPillager(h, origin.add(
                4.0D, 0.0D, Math.tan(Math.toRadians(7.5D)) * 4.0D));

        AssistAimTracker tracker = new AssistAimTracker();
        AssistAimState state = tracker.update(level, core, input(origin, look, 100L));
        if (state == null || tracker.lockedKey() == null) {
            h.fail("assist tracker did not acquire a target inside the capture cone");
            return;
        }
        if (!tracker.lockedKey().id().equals(bestAngle.getUUID())
                || tracker.lockedKey().kind() != AssistTargetKind.LIVING) {
            h.fail("assist should pick the smallest angular error even when another target is closer: "
                    + tracker.lockedKey() + " expected=" + bestAngle.getUUID()
                    + " closer=" + closerButWiderAngle.getUUID());
            return;
        }
        if (state.targetCenter().distanceTo(bestAngle.getBoundingBox().getCenter()) > 1.0E-4D) {
            h.fail("assist aim point did not follow the selected target centre: " + state.targetCenter());
            return;
        }
        if (state.bounds().maxX <= state.bounds().minX) {
            h.fail("assist target HUD bounds are empty");
            return;
        }
        Player mockPlayer = h.makeMockPlayer(GameType.SURVIVAL);
        if (AssistTargetSensor.kindFor(mockPlayer) != AssistTargetKind.PLAYER) {
            h.fail("player targets must be classified separately from living mobs");
            return;
        }
        bestAngle.discard();
        closerButWiderAngle.discard();
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "assist_aim")
    public static void assistUsesCaptureReleaseHysteresis(GameTestHelper h) {
        clearTestVolume(h);
        ServerLevel level = h.getLevel();
        TestWalkerCore core = new TestWalkerCore(h.absolutePos(new BlockPos(4, 1, 4)));
        core.setLevel(level);
        Vec3 origin = clearOrigin(h);
        Vec3 look = new Vec3(1.0D, 0.0D, 0.0D);
        LivingEntity target = spawnPillager(h, origin.add(3.0D, 0.0D, 0.0D));
        AssistAimTracker tracker = new AssistAimTracker();

        AssistAimState acquired = tracker.update(level, core, input(origin, look, 100L));
        if (acquired == null || tracker.lockedKey() == null
                || !tracker.lockedKey().id().equals(target.getUUID())) {
            h.fail("initial assist lock failed");
            return;
        }
        // 9 degrees lies outside the 8-degree capture cone but inside the 10-degree release cone,
        // and the crosshair ray no longer intersects this chicken's bounding box.
        target.setPos(origin.x + 3.0D, origin.y - target.getBbHeight() / 2.0D,
                origin.z + Math.tan(Math.toRadians(9.0D)) * 3.0D);
        AssistAimState held = tracker.update(level, core, input(origin, look, 101L));
        if (held == null || tracker.lockedKey() == null
                || !tracker.lockedKey().id().equals(target.getUUID())) {
            h.fail("assist lock did not hold inside the release hysteresis cone");
            return;
        }
        target.setPos(origin.x + 3.0D, origin.y - target.getBbHeight() / 2.0D,
                origin.z + Math.tan(Math.toRadians(10.5D)) * 3.0D);
        AssistAimState released = tracker.update(level, core, input(origin, look, 102L));
        if (released != null || tracker.lockedKey() != null) {
            h.fail("assist lock did not release beyond the release cone");
            return;
        }
        target.setPos(origin.x + 3.0D, origin.y - target.getBbHeight() / 2.0D,
                origin.z + Math.tan(Math.toRadians(7.0D)) * 3.0D);
        AssistAimState reacquired = tracker.update(level, core, input(origin, look, 103L));
        if (reacquired == null || tracker.lockedKey() == null
                || !tracker.lockedKey().id().equals(target.getUUID())) {
            h.fail("assist did not reacquire the target inside the capture cone");
            return;
        }
        target.discard();
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "assist_aim")
    public static void assistRetargetsWhenCrosshairPointsAtAnotherUnit(GameTestHelper h) {
        clearTestVolume(h);
        ServerLevel level = h.getLevel();
        TestWalkerCore core = new TestWalkerCore(h.absolutePos(new BlockPos(4, 1, 4)));
        core.setLevel(level);
        Vec3 origin = clearOrigin(h);
        Vec3 lookA = new Vec3(1.0D, 0.0D, 0.0D);
        LivingEntity locked = spawnPillager(h, origin.add(3.0D, 0.0D, 0.0D));
        Pillager pointed = spawnPillager(h, origin.add(4.0D, 0.0D,
                Math.tan(Math.toRadians(9.0D)) * 4.0D));
        AssistAimTracker tracker = new AssistAimTracker();

        AssistAimState first = tracker.update(level, core, input(origin, lookA, 100L));
        if (first == null || tracker.lockedKey() == null
                || !tracker.lockedKey().id().equals(locked.getUUID())) {
            h.fail("assist did not initially lock the chicken under the crosshair");
            return;
        }
        Vec3 lookB = pointed.getBoundingBox().getCenter().subtract(origin).normalize();
        AssistAimState switched = tracker.update(level, core, input(origin, lookB, 101L));
        if (switched == null || tracker.lockedKey() == null
                || !tracker.lockedKey().id().equals(pointed.getUUID())) {
            h.fail("assist stayed on the sticky lock instead of switching to the unit directly under the crosshair: "
                    + tracker.lockedKey() + " expected=" + pointed.getUUID());
            return;
        }
        double oldTargetAngle = Math.toDegrees(Math.acos(lookB.dot(new Vec3(1.0D, 0.0D, 0.0D))));
        if (oldTargetAngle > AssistAimTracker.RELEASE_ANGLE_DEGREES) {
            h.fail("test setup invalid: old target was not inside the release cone: " + oldTargetAngle);
            return;
        }
        AssistAimState sustained = tracker.update(level, core, input(origin, lookB, 102L));
        if (sustained == null || tracker.lockedKey() == null
                || !tracker.lockedKey().id().equals(pointed.getUUID())) {
            h.fail("assist did not keep the newly pointed-at unit locked on the next tick");
            return;
        }
        locked.discard();
        pointed.discard();
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "assist_aim")
    public static void assistRespectsBlockLineOfSight(GameTestHelper h) {
        clearTestVolume(h);
        ServerLevel level = h.getLevel();
        TestWalkerCore core = new TestWalkerCore(h.absolutePos(new BlockPos(4, 1, 4)));
        core.setLevel(level);
        Vec3 origin = clearOrigin(h);
        Vec3 look = new Vec3(1.0D, 0.0D, 0.0D);
        Pillager target = spawnPillager(h, origin.add(3.0D, 0.0D, 0.0D));
        AssistAimTracker tracker = new AssistAimTracker();

        BlockPos wall = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        AssistAimState blocked = tracker.update(level, core, input(origin, look, 100L));
        if (blocked != null || tracker.lockedKey() != null) {
            h.fail("assist acquired a target fully occluded by stone");
            return;
        }
        level.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
        AssistAimState visible = tracker.update(level, core, input(origin, look, 101L));
        if (visible == null || tracker.lockedKey() == null
                || !tracker.lockedKey().id().equals(target.getUUID())) {
            h.fail("assist did not acquire after line of sight was restored");
            return;
        }
        target.discard();
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "assist_aim")
    public static void assistLeadAndAlignmentGateKeepDirectShotBehavior(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(1, 1, 1));
        Vec3 eye = Vec3.atCenterOf(corePos);
        Vec3 targetPoint = eye.add(0.0D, 0.0D, 12.0D);
        AimIntent.Assisted moving = new AimIntent.Assisted(
                targetPoint, new Vec3(1.0D, 0.0D, 0.0D), eye);
        Vec3 hitscanAim = moving.aimPointFor(0.0D);
        Vec3 cannonAim = moving.aimPointFor(TrainingAutocannonItem.PROJECTILE_SPEED);
        if (hitscanAim.distanceTo(targetPoint) > 1.0E-6D
                || Math.abs(cannonAim.x - targetPoint.x - 2.0D) > 1.0E-6D
                || Math.abs(cannonAim.z - targetPoint.z) > 1.0E-6D) {
            h.fail("per-weapon lead mismatch: hitscan=" + hitscanAim + " autocannon=" + cannonAim);
            return;
        }
        ItemStack smg = new ItemStack(ModRegistry.TRAINING_SMG.get());
        ItemStack cannon = new ItemStack(ModRegistry.TRAINING_AUTOCANNON.get());
        if (!(smg.getItem() instanceof WalkerFirearm smgFirearm)
                || !(cannon.getItem() instanceof WalkerFirearm cannonFirearm)
                || smgFirearm.projectileSpeed(smg) != 0.0D
                || cannonFirearm.projectileSpeed(cannon) != TrainingAutocannonItem.PROJECTILE_SPEED) {
            h.fail("training weapon projectile speeds do not match ballistic behavior");
            return;
        }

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
        BlockPos alignedHand = corePos.immutable();
        state.setWeapon(alignedHand, new ItemStack(ModRegistry.TRAINING_SMG.get()));
        WalkerWeaponState.HandEntry alignedEntry = state.handEntry(alignedHand);
        alignedEntry.setMagazine(30);
        TrainingFirearmStation alignedStation = new TrainingFirearmStation(
                WalkerWeaponSystem.HAND_LEFT, alignedHand, state);
        TriggerIntent held = new TriggerIntent(TriggerGroup.PRIMARY, true, true, false, true, true);
        // This fixture has no articulated arm. Even a perfectly aligned synthetic
        // muzzle must not fire with assistance enabled, including during lock loss.
        access.setAssistAimEnabled(true);
        for (AimIntent aim : new AimIntent[]{moving, new AimIntent.Direct(targetPoint), AimIntent.NONE}) {
            ExecutionResult unsolved = alignedStation.tick(new StationTickContext(
                    level, core, access, 100L, aim), held);
            if (unsolved.status() != ExecutionStatus.BLOCKED || unsolved.reason() != ExecutionReason.NOT_ALIGNED
                    || alignedEntry.magazine() != 30 || alignedEntry.fireCooldown() != 0) {
                h.fail("assisted hand without a current IK solution fired or consumed a shot: " + unsolved);
                return;
            }
        }
        access.setAssistAimEnabled(false);
        ExecutionResult alignedResult = alignedStation.tick(new StationTickContext(
                level, core, access, 100L, moving), held);
        if (alignedResult.status() != ExecutionStatus.FIRED || alignedResult.reason() != ExecutionReason.NONE
                || alignedEntry.magazine() != 29) {
            h.fail("aligned assisted SMG should fire along its muzzle: " + alignedResult
                    + " mag=" + alignedEntry.magazine());
            return;
        }

        BlockPos misalignedHand = corePos.offset(4, 0, 0);
        state.setWeapon(misalignedHand, new ItemStack(ModRegistry.TRAINING_SMG.get()));
        WalkerWeaponState.HandEntry misalignedEntry = state.handEntry(misalignedHand);
        misalignedEntry.setMagazine(30);
        TrainingFirearmStation misalignedStation = new TrainingFirearmStation(
                WalkerWeaponSystem.HAND_LEFT, misalignedHand, state);
        Vec3 offAxis = Vec3.atCenterOf(misalignedHand).add(12.0D, 0.0D, 0.0D);
        AimIntent.Assisted notAlignedAim = new AimIntent.Assisted(
                offAxis, Vec3.ZERO, Vec3.atCenterOf(misalignedHand));
        double capBefore = access.getCombatWalkerState().capacitance();
        double heatBefore = access.getCombatWalkerState().heat();
        ExecutionResult blocked = misalignedStation.tick(new StationTickContext(
                level, core, access, 100L, notAlignedAim), held);
        if (blocked.status() != ExecutionStatus.BLOCKED
                || blocked.reason() != ExecutionReason.NOT_ALIGNED
                || misalignedEntry.magazine() != 30
                || Math.abs(access.getCombatWalkerState().capacitance() - capBefore) > 1.0E-6D
                || Math.abs(access.getCombatWalkerState().heat() - heatBefore) > 1.0E-6D) {
            h.fail("assisted trigger fired before muzzle alignment or consumed resources: "
                    + blocked + " mag=" + misalignedEntry.magazine());
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "assist_aim")
    public static void controlChairAimModePersistsAndSyncsHudMode(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockState state = ModRegistry.CONTROL_CHAIR.get().defaultBlockState();
        level.setBlockAndUpdate(pos, state);
        if (!(level.getBlockEntity(pos) instanceof ControlChairBlockEntity chair)) {
            h.fail("control chair block entity missing");
            return;
        }
        if (chair.isAimAssistEnabled()) {
            h.fail("control chair aim assist must default to direct aim");
            return;
        }
        if (CombatWalkerAssistAimPayload.forChair(level, pos).enabled()) {
            h.fail("direct-aim chair must report assist HUD disabled");
            return;
        }
        if (!chair.setAimAssistEnabled(true) || !chair.isAimAssistEnabled()
                || chair.setAimAssistEnabled(true)) {
            h.fail("aim-assist toggle did not update the chair state");
            return;
        }
        CompoundTag saved = chair.saveWithFullMetadata(level.registryAccess());
        BlockEntity loaded = BlockEntity.loadStatic(pos, state, saved, level.registryAccess());
        if (!(loaded instanceof ControlChairBlockEntity loadedChair)
                || !loadedChair.isAimAssistEnabled()) {
            h.fail("aim-assist selection was not persisted in chair NBT");
            return;
        }
        CombatWalkerAssistAimPayload hud = CombatWalkerAssistAimPayload.forChair(level, pos);
        if (hud.enabled() || hud.hasTarget()) {
            h.fail("chair without a linked walker carrying the auxiliary lock controller must report "
                    + "assist HUD disabled: " + hud);
            return;
        }
        if (!chair.setAimAssistEnabled(false) || chair.isAimAssistEnabled()) {
            h.fail("aim-assist toggle could not be cleared back to direct aim");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "assist_aim")
    public static void coordinatorPublishesAndClearsAssistState(GameTestHelper h) {
        clearTestVolume(h);
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 1, 4));
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        access.convertToCombatWalker();
        if (access.getOrCreateWeaponState() == null) {
            h.fail("weapon state missing for coordinator assist test");
            return;
        }
        Vec3 origin = clearOrigin(h);
        Vec3 look = new Vec3(1.0D, 0.0D, 0.0D);
        Pillager target = spawnPillager(h, origin.add(3.0D, 0.0D, 0.0D));
        long now = level.getGameTime();
        access.setFireControlArmed(true);
        access.setAssistAimEnabled(true);
        access.setPilotAimInput(origin, look, null, now);

        ArmamentCoordinator.tick(core);
        if (access.getAssistAimState(now) != null || access.isAssistAimEnabled()) {
            h.fail("walker without auxiliary lock controller must not enable or publish assist aim");
            return;
        }
        if (!WalkerEquipmentTestSupport.install(level, core, access,
                WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER)) {
            h.fail("could not install auxiliary lock controller for coordinator assist test");
            return;
        }
        access.setAssistAimEnabled(true);
        ArmamentCoordinator.tick(core);
        AssistAimState state = access.getAssistAimState(now);
        if (state == null
                || state.targetCenter().distanceTo(target.getBoundingBox().getCenter()) > 1.0E-4D) {
            h.fail("coordinator did not publish resolved assist state: " + state);
            return;
        }
        access.setAssistAimEnabled(false);
        ArmamentCoordinator.tick(core);
        if (access.getAssistAimState(now) != null) {
            h.fail("switching back to direct aim did not clear assist state");
            return;
        }
        access.setAssistAimEnabled(true);
        access.setPilotAimInput(origin, look, null, now);
        ArmamentCoordinator.tick(core);
        if (access.getAssistAimState(now) == null) {
            h.fail("re-enabled assist mode did not reacquire the target");
            return;
        }
        access.setFireControlArmed(false);
        if (access.getAssistAimState(now) != null) {
            h.fail("disarming fire control did not immediately clear assist state");
            return;
        }
        ArmamentCoordinator.tick(core);
        if (access.getAssistAimState(now) != null) {
            h.fail("disarmed coordinator kept publishing an assist target");
            return;
        }
        WalkerEquipmentTestSupport.remove(level, core, access,
                WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER);
        access.setFireControlArmed(true);
        access.setAssistAimEnabled(true);
        access.setPilotAimInput(origin, look, null, now);
        ArmamentCoordinator.tick(core);
        if (access.getAssistAimState(now) != null || access.isAssistAimEnabled()) {
            h.fail("removing auxiliary lock controller must immediately disable assist aim");
            return;
        }
        target.discard();
        h.succeed();
    }

    @GameTest(template = "walker_arena", timeoutTicks = 400, batch = "assist_aim")
    public static void assistTargetsOtherCombatWalkers(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 88);
        BlockPos at = pad.above();
        int groundY = pad.getY() + 1;
        BlockPos corePos = DemoWalkers.place(level, at, Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, groundY);
        Component assembled = WalkerAssembler.assemble(level, corePos);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for assist target test failed: " + assembled);
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel walker = findWalker(h, pad);
            WalkerCoreBlockEntity other = walker == null ? null : coreAt(level, walker);
            if (other == null || !(other instanceof CombatWalkerAccess access)
                    || (!access.isCombatWalker() && !access.convertToCombatWalker())) {
                h.fail("assembled walker could not be converted into a combat walker target");
                return;
            }
            Vec3 targetCenter = walker.logicalPose().transformPosition(
                    Vec3.atCenterOf(other.getBlockPos()));
            Vec3 origin = targetCenter.add(0.0D, 12.0D, 0.0D);
            Vec3 look = targetCenter.subtract(origin).normalize();
            TestWalkerCore observer = new TestWalkerCore(h.absolutePos(new BlockPos(2, 2, 2)));
            observer.setLevel(level);
            if (CombatWalkersConfig.LOCK_COMBAT_WALKERS.get()) {
                h.fail("other combat walkers must be opt-in and denied by the default lockCombatWalkers=false");
                return;
            }
            AssistAimTracker denied = new AssistAimTracker();
            AssistAimState deniedState = denied.update(level, observer,
                    new PilotAimInput(origin, look, null, level.getGameTime()));
            List<TargetObservation> deniedObservations = AssistTargetSensor.collect(
                    level, observer, origin, null, AssistAimTracker.MAX_RANGE, EngagementPolicy.fromConfig());
            if (deniedState != null || denied.lockedKey() != null
                    || deniedObservations.stream().anyMatch(o -> o.key().kind() == AssistTargetKind.COMBAT_WALKER)) {
                h.fail("lockCombatWalkers=false still exposed or locked the other combat walker: state="
                        + deniedState + " lock=" + denied.lockedKey());
                return;
            }
            try {
                CombatWalkersConfig.LOCK_COMBAT_WALKERS.set(true);
                AssistAimTracker tracker = new AssistAimTracker();
                AssistAimState state = tracker.update(level, observer,
                        new PilotAimInput(origin, look, null, level.getGameTime() + 1L));
                if (state == null || tracker.lockedKey() == null
                        || tracker.lockedKey().kind() != AssistTargetKind.COMBAT_WALKER
                        || !tracker.lockedKey().id().equals(other.walkerId())) {
                    h.fail("lockCombatWalkers=true did not let assist target the other combat walker: "
                            + (tracker.lockedKey() == null ? "no lock" : tracker.lockedKey())
                            + " expected=" + other.walkerId());
                    return;
                }
            } finally {
                CombatWalkersConfig.LOCK_COMBAT_WALKERS.set(false);
            }
            h.succeed();
        });
    }

    /**
     * Regression: a raid-sized crowd must not make crosshair assist lose
     * candidates just because the bounded shared track table only keeps
     * {@link SharedTrackTable#MAX_TRACKS} long-lived tracks, and a pilot aim
     * packet whose timestamp lags the server observation tick must not empty
     * the candidate list. The locked target keeps lead through the local
     * fallback when it was evicted from the shared table.
     */
    @GameTest(template = "chair_test", batch = "assist_aim")
    public static void assistLockIgnoresSharedTableCapacityAndStalePacketTimestamp(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        for (int x = -2; x <= 20; x++) {
            for (int y = 0; y <= 8; y++) {
                for (int z = -10; z <= 12; z++) {
                    level.setBlockAndUpdate(h.absolutePos(new BlockPos(x, y, z)), Blocks.AIR.defaultBlockState());
                }
            }
        }
        TestWalkerCore core = new TestWalkerCore(h.absolutePos(new BlockPos(4, 1, 4)));
        core.setLevel(level);
        Vec3 origin = clearOrigin(h);
        List<Pillager> pillagers = new ArrayList<>();
        // More than 2 * MAX_TRACKS candidates: after a full second observation
        // pass the originally evicted candidate must still be outside the
        // bounded shared table, exercising the tracker's local fallback.
        int crowdSize = 40;
        for (int i = 0; i < crowdSize; i++) {
            Pillager pillager = EntityType.PILLAGER.create(level);
            if (pillager == null) {
                h.fail("could not create pillager for crowd assist test");
                return;
            }
            pillager.setNoAi(true);
            pillager.setNoGravity(true);
            pillager.setSilent(true);
            Vec3 center = origin.add(5.0D + (i % 5) * 0.8D,
                    ((i % 3) - 1) * 0.6D, ((i / 5) - 1.5D) * 1.2D);
            pillager.setPos(center.x, center.y - pillager.getBbHeight() / 2.0D, center.z);
            if (!level.addFreshEntity(pillager)) {
                h.fail("could not spawn pillager " + i + " for crowd assist test");
                return;
            }
            pillagers.add(pillager);
        }
        List<TargetObservation> observations = AssistTargetSensor.collect(
                level, core, origin, null, AssistAimTracker.MAX_RANGE);
        // Entity query order is not guaranteed and UUIDs are random. Inserting
        // nearest-first makes the first evicted candidate deterministic and
        // ensures the crosshair ray directly selects it (nothing is nearer).
        observations.sort(Comparator.comparingDouble(observation ->
                observation.center().distanceToSqr(origin)));
        SharedTrackTable shared = new SharedTrackTable();
        for (TargetObservation observation : observations) {
            shared.observe(100L, observation);
        }
        TargetObservation evicted = null;
        for (TargetObservation observation : observations) {
            if (shared.track(observation.key(), 100L) == null) {
                evicted = observation;
                break;
            }
        }
        if (observations.size() <= SharedTrackTable.MAX_TRACKS || evicted == null) {
            h.fail("crowd setup invalid: observations=" + observations.size()
                    + " sharedSize=" + shared.size() + " evicted=" + evicted);
            return;
        }
        Vec3 look = evicted.center().subtract(origin).normalize();
        // input.gameTime (97) deliberately differs from the server observation tick (100).
        AssistAimTracker tracker = new AssistAimTracker();
        AssistAimState state = tracker.update(level, core,
                new PilotAimInput(origin, look, null, 97L), shared, observations, 100L);
        if (state == null || tracker.lockedKey() == null || !tracker.lockedKey().equals(evicted.key())) {
            h.fail("assist failed to lock an evicted crowd candidate: locked=" + tracker.lockedKey()
                    + " expected=" + evicted.key() + " observations=" + observations.size()
                    + " sharedSize=" + shared.size());
            return;
        }
        Entity entity = level.getEntity(evicted.key().id());
        if (entity == null) {
            h.fail("evicted candidate entity disappeared");
            return;
        }
        entity.setPos(entity.getX() + 0.5D, entity.getY(), entity.getZ());
        List<TargetObservation> next = AssistTargetSensor.collect(
                level, core, origin, null, AssistAimTracker.MAX_RANGE);
        next.sort(Comparator.comparingDouble(observation ->
                observation.center().distanceToSqr(origin)));
        // The next pass must explicitly reinsert the moved evicted candidate
        // first, then observe the other crowd members. With 40 candidates the
        // bounded table has to evict it again regardless of entity query order.
        TargetObservation evictedNext = null;
        List<TargetObservation> others = new ArrayList<>(next.size());
        for (TargetObservation observation : next) {
            if (observation.key().equals(evicted.key())) {
                evictedNext = observation;
            } else {
                others.add(observation);
            }
        }
        if (evictedNext == null) {
            h.fail("moved evicted candidate absent from second observation pass");
            return;
        }
        shared.observe(101L, evictedNext);
        for (TargetObservation observation : others) {
            shared.observe(101L, observation);
        }
        int evictedStillOut = shared.track(evicted.key(), 101L) == null ? 1 : 0;
        AssistAimState moved = tracker.update(level, core,
                new PilotAimInput(origin, look, null, 98L), shared, next, 101L);
        if (moved == null || tracker.lockedKey() == null || !tracker.lockedKey().equals(evicted.key())
                || evictedStillOut != 1 || moved.velocityPerTick().x <= 0.1D) {
            h.fail("evicted lock lost fallback velocity/continuity: state=" + moved
                    + " evictedStillOut=" + evictedStillOut);
            return;
        }
        for (Pillager pillager : pillagers) {
            pillager.discard();
        }
        h.succeed();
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
