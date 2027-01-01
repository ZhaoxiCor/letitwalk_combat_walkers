package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcBallisticsCache;
import com.combatwalkers.armament.compat.createbigcannons.CbcBreechState;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonHeadClassifier;
import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyBlockEntity;
import com.combatwalkers.armament.compat.createbigcannons.CbcMuzzlePose;
import com.combatwalkers.armament.compat.createbigcannons.CbcRoundBallistics;
import com.combatwalkers.armament.compat.createbigcannons.CbcSelfOcclusion;
import com.combatwalkers.armament.contract.BallisticResolution;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionStatus;
import com.combatwalkers.armament.contract.StationFireControlReadout;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerWeaponProxyBlockEntity;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.FaceRef;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.LavaMotorBlockEntity;
import com.combatwalkers.content.WalkerPoseAccess;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.firecontrol.ballistics.BallisticSolver;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import com.combatwalkers.network.PilotAuthority;
import com.mojang.authlib.GameProfile;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.demo.DemoWalkers;
import dev.letitwalk.walker.WalkerAssembler;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.monster.Vindicator;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlock;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBarrelBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AbstractAutocannonBreechBlockEntity;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AutocannonBreechBlock;
import rbasamoyai.createbigcannons.index.CBCDataComponents;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonCartridgeItem;
import rbasamoyai.createbigcannons.munitions.autocannon.ammo_container.AutocannonAmmoContainerItem;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Real-assembly acceptance tests for autonomous engagement (§14.10): a real
 * cast-iron CBC autocannon mounted on a real assembled Sable walker hull, with
 * the production armament coordinator and a live target entity. Covers pose
 * parking on safety lock, autonomous live-fire ammunition consumption, safety
 * lock/re-arm latch clearing and resumption after re-activation. Excludes the
 * two-cannon/two-target allocation scenario.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AutonomousRealMountGameTests {
    private static final int TRIGGER_AUTONOMOUS_1 = TriggerGroup.AUTONOMOUS_1.bit();

    private AutonomousRealMountGameTests() {
    }

    /** FakePlayer cannot call startRiding; this routes through the real seat hooks. */
    private static final class TestSeat extends ControlChairSeatEntity {
        private TestSeat(ServerLevel level) {
            super(ModRegistry.CONTROL_CHAIR_SEAT.get(), level);
        }

        private boolean mount(SeatedTestPlayer player) {
            if (player.getVehicle() != null || player.isPassenger()) {
                return false;
            }
            player.setReportedVehicle(this);
            super.addPassenger(player);
            return player.getVehicle() == this && getPassengers().contains(player);
        }

        private void unmount(SeatedTestPlayer player) {
            player.setReportedVehicle(null);
            super.removePassenger(player);
        }

    }

    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "autonomous_real_mount")
    public static void realAutocannonAutonomousFireParkAndSafetyRelock(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 130);
        // The radar sector follows the hull front; face the walker toward the
        // same general direction as the west-facing CBC rig and its targets.
        BlockPos placedCore = DemoWalkers.place(level, pad.above(), Direction.WEST,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        var assembled = WalkerAssembler.assemble(level, placedCore);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for autonomous real-mount test failed: " + assembled);
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel hull = findWalker(h, pad);
            WalkerCoreBlockEntity core = hull == null ? null : coreAt(level, hull);
            if (hull == null || core == null || !(core instanceof CombatWalkerAccess access)) {
                h.fail("assembled Sable walker/core missing for autonomous real-mount test");
                return;
            }
            BlockPos mountPos = findRigOrigin(level, hull, core.getBlockPos());
            if (mountPos == null || !placeNativeAutocannon(level, mountPos)
                    || !(level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount)
                    || !(mount instanceof CbcFireControlMount control)) {
                h.fail("could not place native CBC rig in Sable hull at " + mountPos);
                return;
            }
            mount.onRedstoneUpdate(true, false, false, false, 0);
            if (!mount.isRunning() || mount.getContraption() == null
                    || !(mount.getContraption().getContraption() instanceof MountedAutocannonContraption auto)) {
                h.fail("native CBC assembly failed inside Sable hull: "
                        + (mount.getLastAssemblyException() == null ? "no exception"
                        : mount.getLastAssemblyException().component.getString()));
                return;
            }
            if (!placeAndBindMountProxy(level, mountPos)) {
                h.fail("could not place and bind the CBC mount proxy beside " + mountPos);
                return;
            }
            if (!access.isCombatWalker() && !access.convertToCombatWalker()) {
                h.fail("could not convert assembled walker to combat walker");
                return;
            }
            WalkerWeaponState weapon = access.getOrCreateWeaponState();
            if (weapon == null) {
                h.fail("weapon state missing for autonomous real-mount test");
                return;
            }
            if (!WalkerEquipmentTestSupport.installOnHull(level, hull, core, access,
                    WalkerEquipmentSlot.RADAR_CONTROLLER)) {
                h.fail("could not install radar controller for autonomous real-mount test");
                return;
            }
            // A plain casing without a projectile component is a blank round
            // and must stay UNRESOLVED; load real machine-gun rounds instead.
            ItemStack round = new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "machine_gun_round")), 1);
            ItemStack ammo = new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "machine_gun_round")), 5);
            if (CbcRoundBallistics.probe(level, new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "autocannon_cartridge")), 1)) != null) {
                h.fail("blank cartridge without projectile component must stay unresolved");
                return;
            }
            ItemStack remainder = auto.insertItemIntoCannon(ammo, false);
            if (!remainder.isEmpty() || ammoCount(auto) != 5) {
                h.fail("could not load real autocannon breech: remainder=" + remainder + " count=" + ammoCount(auto));
                return;
            }
            // Live ballistic probe must accept the calibrated built-in round.
            ItemStack sample = breechOf(auto).getInputBuffer().peekFirst();
            BallisticSolver.Profile profile = CbcRoundBallistics.probe(level, sample);
            if (profile == null || !profile.fullModel() || profile.fingerprint().isEmpty()
                    || profile.gravity() != 0.025D || profile.dragPerTick() != 0.01D) {
                h.fail("calibrated CBC autocannon round was not accepted by the live ballistic probe: "
                        + profile + " sample=" + sample + " diag=" + CbcRoundBallistics.diagnose(level, sample));
                return;
            }
            ItemStack flakRound = new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "flak_autocannon_round")), 1);
            ItemStack flakCartridge = new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "autocannon_cartridge")), 1);
            AutocannonCartridgeItem.writeProjectile(flakRound, flakCartridge);
            BallisticSolver.Profile flakProfile = CbcRoundBallistics.probe(level, flakCartridge);
            if (flakProfile == null || !flakProfile.fullModel() || flakProfile.gravity() != 0.025D
                    || flakProfile.dragPerTick() != 0.01D) {
                h.fail("vanilla flak round follows CBC's standard linear-drag flight and must resolve FULL: "
                        + flakProfile + " diag=" + CbcRoundBallistics.diagnose(level, flakCartridge));
                return;
            }
            weapon.setCannonAssignment(mountPos, FireAssignment.AUTONOMOUS_1);
            weapon.setCannonAimSource(mountPos, AimSource.AUTONOMOUS);
            Vec3 pivot = mountWorldPivot(mount);
            Vec3 targetCenter = pivot.add(-14.0D, 4.0D, 3.0D);
            Pillager target = EntityType.PILLAGER.create(level);
            if (target == null) {
                h.fail("could not create autonomous target");
                return;
            }
            target.setNoAi(true);
            target.setNoGravity(true);
            target.setSilent(true);
            target.setPos(targetCenter.x, targetCenter.y - target.getBbHeight() / 2.0D, targetCenter.z);
            if (!level.addFreshEntity(target)) {
                h.fail("could not spawn autonomous target");
                return;
            }
            int[] ammoSeen = {5};

            // Phase 1: safety closed -> park at the assembly default pose, no ammo consumed.
            access.setFireControlArmed(false);
            for (int i = 0; i < 30; i++) {
                long now = level.getGameTime();
                access.setPilotTriggerMask(0, now);
                ArmamentCoordinator.tick(core);
                mount.tick();
                ammoSeen[0] = ammoCount(auto);
            }
            if (!control.cbw$isAtDefaultPose() || !control.cbw$isFireControlTakeover() || ammoSeen[0] != 5) {
                h.fail("safety-closed autonomous station must park at default pose without firing: atDefault="
                        + control.cbw$isAtDefaultPose() + " takeover=" + control.cbw$isFireControlTakeover()
                        + " ammo=" + ammoSeen[0]);
                return;
            }

            // Phase 2: safety on, trigger latched -> autonomous live fire consumes ammunition.
            access.setFireControlArmed(true);
            int ticksToFirstShot = -1;
            int safetyLockTick = -1;
            int ammoAtLock = -1;
            for (int i = 0; i < 160 && ticksToFirstShot < 0; i++) {
                long now = level.getGameTime();
                access.setPilotTriggerMask(TRIGGER_AUTONOMOUS_1, now);
                access.setAimTarget(pivot.add(20.0D, 10.0D, -20.0D), now); // ignored by autonomous aim
                ArmamentCoordinator.tick(core);
                mount.tick();
                if (ammoCount(auto) < 5) {
                    ticksToFirstShot = i + 1;
                    break;
                }
            }
            if (ticksToFirstShot < 0 || ammoCount(auto) >= 5) {
                h.fail("autonomous station never consumed a round: ammo=" + ammoCount(auto)
                        + " errorToTarget=" + control.cbw$controlledAimErrorDegrees(target.getBoundingBox().getCenter())
                        + " muzzle=" + control.cbw$muzzleWorldPose() + " target=" + target.getBoundingBox().getCenter()
                        + " running=" + mount.isRunning() + " contraptionAlive="
                        + (mount.getContraption() != null && mount.getContraption().isAlive())
                        + " startPos=" + auto.getStartPos() + " initialOrientation=" + auto.initialOrientation()
                        + " localDelta=" + (mount.getContraption() == null ? "no-entity"
                        : mount.getContraption().toGlobalVector(Vec3.atCenterOf(auto.getStartPos().relative(auto.initialOrientation())), 0.0F)
                        .subtract(mount.getContraption().toGlobalVector(Vec3.atCenterOf(BlockPos.ZERO), 0.0F)))
                        + " breech=" + control.cbw$breechState());
                return;
            }
            ammoAtLock = ammoCount(auto);

            // Phase 3: safety locked mid-engagement -> immediate stop, latch cleared, barrel parked.
            access.setFireControlArmed(false);
            for (int i = 0; i < 40; i++) {
                long now = level.getGameTime();
                access.setPilotTriggerMask(TRIGGER_AUTONOMOUS_1, now); // still held physically
                ArmamentCoordinator.tick(core);
                mount.tick();
                if (i == 0) {
                    safetyLockTick = level.getGameTime() > 0 ? 1 : 1;
                }
            }
            if (!control.cbw$isAtDefaultPose() || ammoCount(auto) != ammoAtLock) {
                h.fail("safety lock must stop firing and park at default pose: atDefault="
                        + control.cbw$isAtDefaultPose() + " ammo=" + ammoCount(auto) + " expected=" + ammoAtLock);
                return;
            }

            // Phase 4: re-arm with the trigger still held -> latch was cleared, no shot until released and pressed again.
            access.setFireControlArmed(true);
            for (int i = 0; i < 40; i++) {
                long now = level.getGameTime();
                access.setPilotTriggerMask(TRIGGER_AUTONOMOUS_1, now);
                ArmamentCoordinator.tick(core);
                mount.tick();
            }
            if (ammoCount(auto) != ammoAtLock) {
                h.fail("re-arming with a held toggle key must not resume firing without a fresh activation: ammo="
                        + ammoCount(auto) + " expected=" + ammoAtLock);
                return;
            }
            // Release, then a fresh press toggles ON again and firing resumes.
            int[] resumed = {0};
            for (int i = 0; i < 200 && resumed[0] == 0; i++) {
                long now = level.getGameTime();
                access.setPilotTriggerMask(i < 3 ? 0 : TRIGGER_AUTONOMOUS_1, now);
                ArmamentCoordinator.tick(core);
                mount.tick();
                // The synchronous loop does not advance server ticks, so tick
                // the contraption entity explicitly to let CBC's native firing
                // cooldown elapse between iterations.
                if (mount.getContraption() != null && mount.getContraption().isAlive()) {
                    mount.getContraption().tick();
                }
                if (ammoCount(auto) < ammoAtLock) {
                    resumed[0] = i + 1;
                }
            }
            if (resumed[0] == 0) {
                h.fail("fresh toggle activation after re-arm did not resume autonomous fire: ammo="
                        + ammoCount(auto) + " expected<" + ammoAtLock + " lockTick=" + safetyLockTick
                        + " targetAlive=" + target.isAlive() + " targetHealth=" + target.getHealth()
                        + " targetRemoved=" + target.isRemoved()
                        + " errorToTarget=" + control.cbw$controlledAimErrorDegrees(target.getBoundingBox().getCenter())
                        + " muzzle=" + control.cbw$muzzleWorldPose() + " target=" + target.getBoundingBox().getCenter()
                        + " breech=" + control.cbw$breechState() + " atDefault=" + control.cbw$isAtDefaultPose());
                return;
            }
            target.discard();
            h.succeed();
        });
    }

    /**
     * The CBC autocannon's material envelope is wider than its autonomous
     * acquisition cap. A valid hostile at 65 blocks must stay in the shared
     * scan but never be assigned to the station or consume ammunition.
     */
    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "autonomous_real_mount")
    public static void realAutocannonAutonomousDoesNotAcquireOutside64BlockCap(GameTestHelper h) {
        RigStart start = beginAutonomousRig(h, 146);
        if (start == null) {
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            Rig rig = assembleAutonomousRig(h, start, 5);
            if (rig == null) {
                return;
            }
            CbcMuzzlePose muzzle = rig.control().cbw$muzzleWorldPose();
            if (muzzle == null) {
                h.fail("muzzle pose missing for autonomous range-cap test");
                return;
            }
            Vec3 outsideCenter = muzzle.referencePoint().add(0.0D, 0.0D, 65.0D);
            Pillager outside = spawnHostile(rig.level(), outsideCenter, true);
            if (outside == null) {
                h.fail("could not spawn hostile 65 blocks from the autonomous muzzle");
                return;
            }
            rig.access().setFireControlArmed(true);
            for (int i = 0; i < 80; i++) {
                tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
            }
            StationFireControlReadout fc = fireControl(rig);
            if (ammoCount(rig.auto()) != 5 || fc == null || fc.hasTarget()
                    || fc.reason() != ExecutionReason.NO_ENGAGEMENT_TARGET) {
                h.fail("autonomous CBC autocannon must not acquire or fire at a hostile 65 blocks away: "
                        + "ammo=" + ammoCount(rig.auto()) + " readout=" + fc
                        + " targetCenter=" + outside.getBoundingBox().getCenter()
                        + " muzzle=" + muzzle.referencePoint());
                return;
            }
            outside.discard();
            h.succeed();
        });
    }

    // ------------------------------------------------------------------
    // Remaining §14.10 real-assembly acceptance scenarios (excluding two cannons / two targets)
    // ------------------------------------------------------------------

    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "autonomous_real_mount")
    public static void realAutocannonWorldBlockOccludesAndRecovers(GameTestHelper h) {
        RigStart start = beginAutonomousRig(h, 132);
        if (start == null) {
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            Rig rig = assembleAutonomousRig(h, start, 5);
            if (rig == null) {
                return;
            }
            Pillager target = spawnHostile(rig.level(), mountWorldPivot(rig.mount()).add(-14.0D, 4.0D, 3.0D), true);
            if (target == null) {
                h.fail("could not spawn world-occlusion target");
                return;
            }
            rig.access().setFireControlArmed(true);
            int firstShot = tickUntilAmmoBelow(rig, 5, 180);
            StationFireControlReadout fc = fireControl(rig);
            if (firstShot < 0 || ammoCount(rig.auto()) != 4 || fc == null
                    || fc.targetKind() != AssistTargetKind.LIVING
                    || !fc.targetNameKey().equals("entity.minecraft.pillager")
                    || fc.trackState() != SharedTrackTable.State.OBSERVED
                    || fc.aimSource() != AimSource.AUTONOMOUS
                    || fc.triggerGroup() != TriggerGroup.AUTONOMOUS_1) {
                h.fail("world-occlusion baseline shot/readout failed: firstShot=" + firstShot
                        + " ammo=" + ammoCount(rig.auto()) + " readout=" + fc);
                return;
            }
            CbcMuzzlePose muzzle = rig.control().cbw$muzzleWorldPose();
            if (muzzle == null) {
                h.fail("muzzle pose missing for world-occlusion test");
                return;
            }
            Vec3 rayStart = muzzle.referencePoint().add(muzzle.axis().scale(1.0D));
            BlockPos blocker = findWorldBlocker(rig.level(), rig.hull(), rayStart, target.getBoundingBox().getCenter());
            if (blocker == null) {
                h.fail("no free world block cell on the muzzle ray: rayStart=" + rayStart
                        + " target=" + target.getBoundingBox().getCenter());
                return;
            }
            rig.level().setBlock(blocker, Blocks.STONE.defaultBlockState(), 3);
            int beforeBlocked = ammoCount(rig.auto());
            for (int i = 0; i < 40; i++) {
                tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
            }
            fc = fireControl(rig);
            if (ammoCount(rig.auto()) != beforeBlocked || fc == null
                    || fc.status() != ExecutionStatus.BLOCKED
                    || fc.reason() != ExecutionReason.LINE_OF_SIGHT_BLOCKED) {
                h.fail("world block must occlude the muzzle ray without consuming ammo: blocker=" + blocker
                        + " ammo=" + ammoCount(rig.auto()) + " expected=" + beforeBlocked + " readout=" + fc
                        + " muzzle=" + muzzle + " target=" + target.getBoundingBox().getCenter());
                return;
            }
            rig.level().setBlock(blocker, Blocks.AIR.defaultBlockState(), 3);
            int recovered = tickUntilAmmoBelow(rig, beforeBlocked, 120);
            if (recovered < 0) {
                h.fail("removing the world block did not resume autonomous fire: blocker=" + blocker
                        + " ammo=" + ammoCount(rig.auto()) + " readout=" + fireControl(rig));
                return;
            }
            target.discard();
            rig.level().setBlock(blocker, Blocks.AIR.defaultBlockState(), 3);
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "autonomous_real_mount")
    public static void realAutocannonOwnHullBlockOccludesAndRecovers(GameTestHelper h) {
        RigStart start = beginAutonomousRig(h, 134);
        if (start == null) {
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            Rig rig = assembleAutonomousRig(h, start, 5);
            if (rig == null) {
                return;
            }
            Pillager target = spawnHostile(rig.level(), mountWorldPivot(rig.mount()).add(-14.0D, 4.0D, 3.0D), true);
            if (target == null) {
                h.fail("could not spawn own-hull-occlusion target");
                return;
            }
            rig.access().setFireControlArmed(true);
            if (tickUntilAmmoBelow(rig, 5, 180) < 0) {
                h.fail("own-hull baseline shot did not fire: ammo=" + ammoCount(rig.auto())
                        + " readout=" + fireControl(rig));
                return;
            }
            CbcMuzzlePose muzzle = rig.control().cbw$muzzleWorldPose();
            if (muzzle == null) {
                h.fail("muzzle pose missing for own-hull-occlusion test");
                return;
            }
            Vec3 rayStart = muzzle.referencePoint().add(muzzle.axis().scale(1.0D));
            var plotAccess = rig.hull().getPlot().getEmbeddedLevelAccessor();
            BlockPos blocker = findLocalHullBlocker(rig.hull(), rayStart, muzzle.axis());
            if (blocker == null) {
                h.fail("no free own-hull plot cell ahead of the muzzle: rayStart=" + rayStart
                        + " axis=" + muzzle.axis() + " hull=" + rig.hull().getUniqueId()
                        + " hullWorldBounds=" + hullWorldBounds(rig.hull()));
                return;
            }
            if (!plotAccess.setBlock(blocker, Blocks.STONE.defaultBlockState(), 3, 512)) {
                h.fail("could not place own-hull blocker in the Sable plot at local " + blocker);
                return;
            }
            // The occluder extends the hull outside its previous global bounds;
            // refresh Sable's collision bounds immediately (the synchronous
            // test loop does not advance server ticks between these steps).
            rig.hull().onPlotBoundsChanged();
            rig.hull().updateBoundingBox();
            rig.hull().forceUpdateGlobalBounds();
            int beforeBlocked = ammoCount(rig.auto());
            for (int i = 0; i < 40; i++) {
                tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
            }
            StationFireControlReadout fc = fireControl(rig);
            if (ammoCount(rig.auto()) != beforeBlocked || fc == null
                    || fc.status() != ExecutionStatus.BLOCKED
                    || fc.reason() != ExecutionReason.LINE_OF_SIGHT_BLOCKED) {
                h.fail("own Sable hull block must occlude the muzzle ray without consuming ammo: localBlocker="
                        + blocker + " localState=" + plotAccess.getBlockState(blocker)
                        + " ammo=" + ammoCount(rig.auto()) + " expected=" + beforeBlocked
                        + " readout=" + fc + " rayStart=" + rayStart + " axis=" + muzzle.axis());
                return;
            }
            plotAccess.setBlock(blocker, Blocks.AIR.defaultBlockState(), 3, 512);
            rig.hull().onPlotBoundsChanged();
            rig.hull().updateBoundingBox();
            rig.hull().forceUpdateGlobalBounds();
            int recovered = tickUntilAmmoBelow(rig, beforeBlocked, 120);
            if (recovered < 0) {
                h.fail("removing the own-hull block did not resume autonomous fire: blocker=" + blocker
                        + " ammo=" + ammoCount(rig.auto()) + " readout=" + fireControl(rig));
                return;
            }
            target.discard();
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "autonomous_real_mount")
    public static void realAutocannonFollowAimOwnBodyBlocksAndRecovers(GameTestHelper h) {
        RigStart start = beginAutonomousRig(h, 138);
        if (start == null) {
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            Rig rig = assembleAutonomousRig(h, start, 5);
            if (rig == null) {
                return;
            }
            if (!rig.weapon().setCannonAssignment(rig.mountPos(), FireAssignment.FOLLOW_LEFT)
                    || !rig.weapon().setCannonAimSource(rig.mountPos(), AimSource.FOLLOW_MOUSE)) {
                h.fail("could not bind the real autocannon to FOLLOW_LEFT + FOLLOW_MOUSE");
                return;
            }
            rig.access().setFireControlArmed(true);
            Vec3 target = mountWorldPivot(rig.mount()).add(-16.0D, 2.0D, 2.0D);
            CbcMuzzlePose muzzle = rig.control().cbw$muzzleWorldPose();
            if (muzzle == null) {
                h.fail("follow own-body test could not sample the initial muzzle pose");
                return;
            }
            Vec3 desired = target.subtract(muzzle.referencePoint());
            if (desired.lengthSqr() < 1.0E-6D) {
                h.fail("follow own-body test target coincides with the muzzle");
                return;
            }
            Vec3 direction = desired.normalize();
            var plotAccess = rig.hull().getPlot().getEmbeddedLevelAccessor();
            BlockPos blocker = findLocalHullBlocker(rig.hull(),
                    muzzle.referencePoint().add(direction), direction);
            if (blocker == null) {
                h.fail("no free own-hull plot cell on the follow aim trajectory");
                return;
            }
            if (!plotAccess.setBlock(blocker, Blocks.STONE.defaultBlockState(), 3, 512)) {
                h.fail("could not place follow own-body blocker at local " + blocker);
                return;
            }
            rig.hull().onPlotBoundsChanged();
            rig.hull().updateBoundingBox();
            rig.hull().forceUpdateGlobalBounds();
            boolean straightHit = CbcSelfOcclusion.straightRayHitsOwnBody(
                    rig.level(), rig.core(), muzzle, direction, desired.length());
            CbcBreechState breech = rig.control().cbw$breechState();
            BallisticSolver.Profile profile = breech == null || !breech.hasRound() ? null
                    : CbcBallisticsCache.resolve(rig.level(), breech.roundSample()).profile();
            boolean curvedHit = straightHit;
            if (profile != null) {
                double speed = CbcCannonHeadClassifier.classify(rig.auto()).autocannonLeadSpeed();
                curvedHit = CbcSelfOcclusion.curvedTrajectoryHitsOwnBody(rig.level(), rig.core(),
                        new CbcMuzzlePose(muzzle.referencePoint(), direction, muzzle.spawnBackoff()),
                        direction, speed, profile, 25, desired.length());
            }
            if (!straightHit || !curvedHit) {
                h.fail("follow own-body fixture did not place an intersected blocker: straightHit=" + straightHit
                        + " curvedHit=" + curvedHit + " profile=" + profile + " blockerLocal=" + blocker
                        + " localState=" + plotAccess.getBlockState(blocker) + " direction=" + direction
                        + " reference=" + muzzle.referencePoint() + " target=" + target);
                return;
            }
            int beforeBlocked = ammoCount(rig.auto());
            float errorBefore = rig.control().cbw$controlledAimErrorDegrees(target);
            tickFollow(rig, target, 0);
            StationFireControlReadout firstBlocked = fireControl(rig);
            if (firstBlocked == null || firstBlocked.status() != ExecutionStatus.BLOCKED
                    || firstBlocked.reason() != ExecutionReason.OWN_BODY_BLOCKED) {
                h.fail("first follow tick must already be blocked by the own-body trajectory: readout="
                        + firstBlocked + " blocker=" + blocker + " localState="
                        + plotAccess.getBlockState(blocker) + " errorBefore=" + errorBefore
                        + " errorAfter=" + rig.control().cbw$controlledAimErrorDegrees(target));
                return;
            }
            for (int i = 1; i < 20; i++) {
                tickFollow(rig, target, 0);
            }
            StationFireControlReadout blocked = fireControl(rig);
            float errorAfter = rig.control().cbw$controlledAimErrorDegrees(target);
            if (ammoCount(rig.auto()) != beforeBlocked || blocked == null
                    || blocked.status() != ExecutionStatus.BLOCKED
                    || blocked.reason() != ExecutionReason.OWN_BODY_BLOCKED
                    || blocked.aimSource() != AimSource.FOLLOW_MOUSE
                    || errorAfter < errorBefore - 0.05F) {
                h.fail("own Sable block on the follow trajectory must block aiming without moving the gun or"
                        + " consuming ammo: blocker=" + blocker + " ammo=" + ammoCount(rig.auto())
                        + " expected=" + beforeBlocked + " readout=" + blocked
                        + " errorBefore=" + errorBefore + " errorAfter=" + errorAfter);
                return;
            }
            plotAccess.setBlock(blocker, Blocks.AIR.defaultBlockState(), 3, 512);
            rig.hull().onPlotBoundsChanged();
            rig.hull().updateBoundingBox();
            rig.hull().forceUpdateGlobalBounds();
            for (int i = 0; i < 40; i++) {
                tickFollow(rig, target, 0);
            }
            StationFireControlReadout clear = fireControl(rig);
            if (clear == null || clear.reason() == ExecutionReason.OWN_BODY_BLOCKED
                    || ammoCount(rig.auto()) != beforeBlocked) {
                h.fail("removing the follow blocker must resume aiming without firing on a released trigger: "
                        + "readout=" + clear + " ammo=" + ammoCount(rig.auto()));
                return;
            }
            int heldMask = TriggerGroup.PRIMARY.bit();
            for (int i = 0; i < 80 && ammoCount(rig.auto()) == beforeBlocked; i++) {
                tickFollow(rig, target, heldMask);
            }
            if (ammoCount(rig.auto()) >= beforeBlocked) {
                h.fail("cleared follow trajectory did not resume firing: ammo=" + ammoCount(rig.auto())
                        + " readout=" + fireControl(rig));
                return;
            }
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "autonomous_real_mount")
    public static void realAutocannonServiceRateIsOneQuarterInSixtyFourTicks(GameTestHelper h) {
        RigStart start = beginAutonomousRig(h, 136);
        if (start == null) {
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            Rig rig = assembleAutonomousRig(h, start, 5);
            if (rig == null) {
                return;
            }
            Pillager target = spawnHostile(rig.level(), mountWorldPivot(rig.mount()).add(-14.0D, 4.0D, 3.0D), true);
            if (target == null) {
                h.fail("could not spawn rate-limit target");
                return;
            }
            rig.access().setFireControlArmed(true);
            int firstShot = tickUntilAmmoBelow(rig, 5, 200);
            if (firstShot < 0) {
                h.fail("rate-limit baseline shot did not fire: ammo=" + ammoCount(rig.auto())
                        + " readout=" + fireControl(rig));
                return;
            }
            int before = ammoCount(rig.auto());
            boolean earlyShot = false;
            for (int i = 0; i < 15; i++) {
                tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
                if (ammoCount(rig.auto()) != before) {
                    earlyShot = true;
                    break;
                }
            }
            if (earlyShot) {
                h.fail("autonomous throttle fired earlier than 16 ticks after a shot: before=" + before
                        + " ammo=" + ammoCount(rig.auto()));
                return;
            }
            tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
            int after16 = ammoCount(rig.auto());
            if (after16 != before - 1) {
                h.fail("autonomous throttle must fire exactly on the 16th tick after a shot: before=" + before
                        + " after16=" + after16 + " readout=" + fireControl(rig));
                return;
            }
            for (int i = 0; i < 48; i++) {
                tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
            }
            int totalShotsIn64 = before - ammoCount(rig.auto());
            if (totalShotsIn64 != 4) {
                h.fail("autonomous service rate over 64 station ticks must be 4 shots (1/4 of 16): got "
                        + totalShotsIn64 + " before=" + before + " after=" + ammoCount(rig.auto())
                        + " readout=" + fireControl(rig));
                return;
            }
            target.discard();
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "autonomous_real_mount")
    public static void realAutocannonEmptyBreechReportsNoAmmoAndRecoversFromSupplyChest(GameTestHelper h) {
        RigStart start = beginAutonomousRig(h, 138);
        if (start == null) {
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            Rig rig = assembleAutonomousRig(h, start, 0);
            if (rig == null) {
                return;
            }
            BlockPos proxyPos = findProxySite(rig.level(), rig.hull(), rig.core().getBlockPos());
            if (proxyPos == null) {
                h.fail("no free hull proxy site for autonomous supply test");
                return;
            }
            proxyPos = proxyPos.immutable();
            rig.level().setBlock(proxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState(), 3);
            if (!(rig.level().getBlockEntity(proxyPos) instanceof CombatWalkerWeaponProxyBlockEntity)) {
                h.fail("hull weapon proxy missing for autonomous supply test at " + proxyPos);
                return;
            }
            BlockPos chestPos = null;
            for (Direction direction : Direction.values()) {
                BlockPos candidate = proxyPos.relative(direction);
                if (!isFreeHullCell(rig.level(), rig.hull(), candidate)) {
                    continue;
                }
                rig.level().setBlock(candidate, Blocks.CHEST.defaultBlockState(), 3);
                if (rig.level().getBlockEntity(candidate) instanceof ChestBlockEntity) {
                    chestPos = candidate.immutable();
                    break;
                }
            }
            if (chestPos == null || !(rig.level().getBlockEntity(chestPos) instanceof ChestBlockEntity chest)) {
                h.fail("no adjacent supply chest could be placed next to hull proxy at " + proxyPos);
                return;
            }
            rig.weapon().setProxyPos(proxyPos);
            Pillager target = spawnHostile(rig.level(), mountWorldPivot(rig.mount()).add(-14.0D, 4.0D, 3.0D), true);
            if (target == null) {
                h.fail("could not spawn supply-recovery target");
                return;
            }
            rig.access().setFireControlArmed(true);
            for (int i = 0; i < 160; i++) {
                tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
            }
            StationFireControlReadout emptyReadout = fireControl(rig);
            if (ammoCount(rig.auto()) != 0 || countItem(chest, "machine_gun_round") != 0
                    || emptyReadout == null || emptyReadout.reason() != ExecutionReason.NO_AMMUNITION
                    || emptyReadout.ballisticDiagnostic() == null
                    || emptyReadout.ballisticDiagnostic().resolution() != BallisticResolution.NO_ROUND) {
                h.fail("empty breech must report NO_AMMUNITION without consuming anything: ammo="
                        + ammoCount(rig.auto()) + " chest=" + countItem(chest, "machine_gun_round")
                        + " readout=" + emptyReadout);
                return;
            }
            chest.setItem(0, new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "machine_gun_round")), 6));
            chest.setChanged();
            boolean supplied = false;
            boolean fired = false;
            int ammoAfterSupply = -1;
            for (int i = 0; i < 120 && !fired; i++) {
                tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
                int chestNow = countItem(chest, "machine_gun_round");
                int ammoNow = ammoCount(rig.auto());
                if (!supplied && chestNow < 6) {
                    supplied = true;
                    ammoAfterSupply = ammoNow;
                } else if (supplied && ammoNow < ammoAfterSupply) {
                    fired = true;
                }
            }
            if (!supplied || !fired || ammoAfterSupply != 5
                    || countItem(chest, "machine_gun_round") != 1
                    || fireControl(rig) == null || fireControl(rig).ballisticDiagnostic() == null
                    || fireControl(rig).ballisticDiagnostic().resolution() != BallisticResolution.FULL
                    || !fireControl(rig).ballisticDiagnostic().roundId()
                    .equals("createbigcannons:machine_gun_round")) {
                h.fail("supply recovery failed: supplied=" + supplied + " fired=" + fired
                        + " ammoAfterSupply=" + ammoAfterSupply + " ammo=" + ammoCount(rig.auto())
                        + " chest=" + countItem(chest, "machine_gun_round") + " proxy=" + proxyPos
                        + " readout=" + fireControl(rig));
                return;
            }
            target.discard();
            h.succeed();
        });
    }

    /**
     * A real loaded blank casing stays tracking-only, but its HUD readout now
     * identifies the exact cause and pending item instead of only showing the
     * generic BALLISTICS_UNRESOLVED. No round is consumed by the probe.
     */
    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "autonomous_real_mount")
    public static void realAutocannonExplainsBlankRoundWithoutFiring(GameTestHelper h) {
        RigStart start = beginAutonomousRig(h, 148);
        if (start == null) {
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            Rig rig = assembleAutonomousRig(h, start, 0);
            if (rig == null) {
                return;
            }
            ItemStack blank = new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "autocannon_cartridge")), 1);
            ItemStack remainder = rig.auto().insertItemIntoCannon(blank, false);
            if (!remainder.isEmpty() || ammoCount(rig.auto()) != 1) {
                h.fail("could not load a blank CBC casing for the diagnostic test: remainder=" + remainder
                        + " ammo=" + ammoCount(rig.auto()));
                return;
            }
            Pillager target = spawnHostile(rig.level(), mountWorldPivot(rig.mount()).add(-14.0D, 4.0D, 3.0D), true);
            if (target == null) {
                h.fail("could not spawn diagnostic test target");
                return;
            }
            rig.access().setFireControlArmed(true);
            StationFireControlReadout readout = null;
            int firstDiagnosticTick = -1;
            for (int i = 1; i <= 120; i++) {
                tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
                readout = fireControl(rig);
                if (readout != null && readout.reason() == ExecutionReason.BALLISTICS_UNRESOLVED) {
                    firstDiagnosticTick = i;
                    break;
                }
            }
            // Let further scans and tracking refreshes run: the warning log is
            // rate-limited, and the visible diagnostic/cached reason must stay stable.
            for (int i = 0; i < 40 && readout != null
                    && readout.reason() == ExecutionReason.BALLISTICS_UNRESOLVED; i++) {
                tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
                readout = fireControl(rig);
            }
            if (firstDiagnosticTick < 0 || readout == null
                    || readout.reason() != ExecutionReason.BALLISTICS_UNRESOLVED
                    || readout.ballisticDiagnostic() == null
                    || readout.ballisticDiagnostic().resolution() != BallisticResolution.NO_PROJECTILE
                    || !readout.ballisticDiagnostic().roundId().equals("createbigcannons:autocannon_cartridge")
                    || ammoCount(rig.auto()) != 1) {
                h.fail("real blank round must report NO_PROJECTILE with its pending item id and never fire: tick="
                        + firstDiagnosticTick + " ammo=" + ammoCount(rig.auto()) + " readout=" + readout);
                target.discard();
                return;
            }
            target.discard();
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "autonomous_real_mount")
    public static void realAutocannonSwitchesTargetOnNextTickAfterDeath(GameTestHelper h) {
        RigStart start = beginAutonomousRig(h, 140);
        if (start == null) {
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            Rig rig = assembleAutonomousRig(h, start, 5);
            if (rig == null) {
                return;
            }
            CbcMuzzlePose muzzle = rig.control().cbw$muzzleWorldPose();
            if (muzzle == null) {
                h.fail("muzzle pose missing for target-switch test");
                return;
            }
            // The nearer pillager sits straight ahead of the current barrel
            // (zero response time); the vindicator is farther and off-axis, so
            // the deterministic allocator must pick the pillager first.
            Vec3 firstCenter = muzzle.referencePoint().add(muzzle.axis().scale(14.0D));
            Pillager firstTarget = spawnHostile(rig.level(), firstCenter, false);
            if (firstTarget == null) {
                h.fail("could not spawn first target for switching test");
                return;
            }
            Vec3 secondCenter = muzzle.referencePoint().add(muzzle.axis().scale(20.0D))
                    .add(0.0D, 0.8D, 2.0D);
            Vindicator secondTarget = EntityType.VINDICATOR.create(rig.level());
            if (secondTarget == null) {
                h.fail("could not create second target entity");
                return;
            }
            secondTarget.setNoAi(true);
            secondTarget.setNoGravity(true);
            secondTarget.setSilent(true);
            secondTarget.setPos(secondCenter.x, secondCenter.y - secondTarget.getBbHeight() / 2.0D, secondCenter.z);
            if (!rig.level().addFreshEntity(secondTarget)) {
                h.fail("could not spawn second target");
                return;
            }
            rig.access().setFireControlArmed(true);
            int firstShot = tickUntilAmmoBelow(rig, 5, 200);
            StationFireControlReadout before = fireControl(rig);
            if (firstShot < 0 || ammoCount(rig.auto()) != 4 || before == null
                    || !before.targetNameKey().equals("entity.minecraft.pillager")) {
                h.fail("initial engagement did not select the nearer pillager: firstShot=" + firstShot
                        + " ammo=" + ammoCount(rig.auto()) + " readout=" + before
                        + " secondHealth=" + secondTarget.getHealth());
                return;
            }
            firstTarget.hurt(rig.level().damageSources().generic(), 100000.0F);
            if (firstTarget.isAlive()) {
                firstTarget.discard();
            }
            if (!firstTarget.isRemoved() && firstTarget.isAlive()) {
                h.fail("could not kill/remove the first target for switching test");
                return;
            }
            int beforeSwitchAmmo = ammoCount(rig.auto());
            tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
            StationFireControlReadout after = fireControl(rig);
            if (after == null || after.targetKind() != AssistTargetKind.LIVING
                    || !after.targetNameKey().equals("entity.minecraft.vindicator")
                    || after.trackState() != SharedTrackTable.State.OBSERVED
                    || ammoCount(rig.auto()) != beforeSwitchAmmo) {
                h.fail("target death must switch to the next qualifying target on the very next tick without firing:"
                        + " ammo=" + ammoCount(rig.auto()) + " before=" + beforeSwitchAmmo
                        + " readout=" + after + " firstRemoved=" + firstTarget.isRemoved()
                        + " firstAlive=" + firstTarget.isAlive());
                return;
            }
            int secondShot = tickUntilAmmoBelow(rig, beforeSwitchAmmo, 160);
            if (secondShot < 0) {
                h.fail("autonomous station did not fire at the replacement target: ammo=" + ammoCount(rig.auto())
                        + " readout=" + fireControl(rig)
                        + " secondTargetPos=" + secondTarget.getBoundingBox().getCenter());
                return;
            }
            secondTarget.discard();
            h.succeed();
        });
    }

    /**
     * Regression for real CBC ammo-container magazines: the breech's magazine
     * is an ammo container stack, not a raw round. Autonomous fire-control
     * must probe the next contained AP cartridge read-only and actually fire
     * it, instead of reporting BALLISTICS_UNRESOLVED forever.
     */
    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "autonomous_real_mount")
    public static void realAutocannonFiresApRoundsFromAmmoContainerMagazine(GameTestHelper h) {
        RigStart start = beginAutonomousRig(h, 142);
        if (start == null) {
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            Rig rig = assembleAutonomousRig(h, start, 0);
            if (rig == null) {
                return;
            }
            ItemStack apRound = new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "ap_autocannon_round")));
            ItemStack cartridge = new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "autocannon_cartridge")));
            AutocannonCartridgeItem.writeProjectile(apRound, cartridge);
            ItemStack magazine = new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "autocannon_ammo_container")));
            magazine.set(CBCDataComponents.AMMO, ItemContainerContents.fromItems(
                    List.of(cartridge.copyWithCount(8))));
            AbstractAutocannonBreechBlockEntity breech = breechOf(rig.auto());
            breech.setMagazine(magazine);
            int before = AutocannonAmmoContainerItem.getTotalAmmoCount(breech.getMagazine());
            var breechState = rig.control().cbw$breechState();
            BallisticSolver.Profile profile = breechState == null ? null
                    : CbcRoundBallistics.probe(rig.level(), breechState.roundSample());
            if (before != 8 || profile == null || !profile.fullModel()) {
                h.fail("real CBC magazine did not resolve to the contained AP round: ammo=" + before
                        + " state=" + breechState + " profile=" + profile
                        + " diag=" + (breechState == null ? "no-state"
                        : CbcRoundBallistics.diagnose(rig.level(), breechState.roundSample())));
                return;
            }
            Pillager target = spawnHostile(rig.level(), mountWorldPivot(rig.mount()).add(-14.0D, 4.0D, 3.0D), true);
            if (target == null) {
                h.fail("could not spawn magazine-fire target");
                return;
            }
            rig.access().setFireControlArmed(true);
            int ticks = -1;
            for (int i = 1; i <= 220; i++) {
                tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
                int remaining = AutocannonAmmoContainerItem.getTotalAmmoCount(breech.getMagazine());
                if (remaining < before) {
                    ticks = i;
                    break;
                }
            }
            StationFireControlReadout fc = fireControl(rig);
            if (ticks < 0 || fc == null || fc.reason() == ExecutionReason.BALLISTICS_UNRESOLVED
                    || fc.reason() == ExecutionReason.NO_AMMUNITION) {
                h.fail("autonomous station did not fire AP rounds from the real CBC magazine: ticks=" + ticks
                        + " ammoBefore=" + before + " ammoAfter="
                        + AutocannonAmmoContainerItem.getTotalAmmoCount(breech.getMagazine())
                        + " readout=" + fc + " breech=" + rig.control().cbw$breechState());
                return;
            }
            target.discard();
            h.succeed();
        });
    }

    /**
     * Real-walker regression for the hardened client/server boundary: only
     * the player actually riding the addressed chair may send aim, trigger or
     * output packets for its walker. A second player next to the same chair
     * must not be able to arm fire control, overwrite the aim point or drive
     * face/redstone outputs.
     */
    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "autonomous_real_mount")
    public static void seatedPilotAuthorityRejectsBystanderPacketsOnRealWalker(GameTestHelper h) {
        RigStart start = beginAutonomousRig(h, 144);
        if (start == null) {
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            Rig rig = assembleAutonomousRig(h, start, 0);
            if (rig == null) {
                return;
            }
            ServerLevel level = rig.level();
            BlockPos chairPos = null;
            for (int dx = -19; dx <= -15 && chairPos == null; dx++) {
                for (int dz = -19; dz <= -15; dz++) {
                    BlockPos candidate = start.pad().offset(dx, 1, dz);
                    if (level.getBlockState(candidate).isAir()
                            && Sable.HELPER.getContaining(level, candidate) == null) {
                        chairPos = candidate.immutable();
                        break;
                    }
                }
            }
            if (chairPos == null) {
                h.fail("no free world cell beside the walker pad for the authority test chair");
                return;
            }
            level.setBlockAndUpdate(chairPos, ModRegistry.CONTROL_CHAIR.get().defaultBlockState());
            if (!(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity chair)) {
                h.fail("authority test control chair block entity missing");
                return;
            }
            chair.linkedWalker = rig.core().walkerId();
            chair.setChanged();
            Vec3 center = Vec3.atCenterOf(chairPos);
            TestSeat seat = new TestSeat(level);
            seat.setChairPos(chairPos);
            seat.setPos(center.x, center.y + ControlChairSeatEntity.SEAT_Y_OFFSET, center.z);
            if (!level.addFreshEntity(seat)) {
                h.fail("could not spawn authority test seat");
                return;
            }
            SeatedTestPlayer pilot = new SeatedTestPlayer(level, new GameProfile(UUID.randomUUID(), "real-pilot"));
            SeatedTestPlayer bystander = new SeatedTestPlayer(level, new GameProfile(UUID.randomUUID(), "real-bystander"));
            pilot.setPos(center.x, center.y, center.z);
            bystander.setPos(center.x, center.y, center.z);
            if (!seat.mount(pilot)) {
                h.fail("real authority-test pilot could not board the chair seat");
                return;
            }
            PilotAuthority.SeatedPilot seated = PilotAuthority.requireSeatedPilot(level, pilot, chairPos);
            if (seated == null || seated.access() != rig.access()
                    || PilotAuthority.requireSeatedPilot(level, bystander, chairPos) != null) {
                h.fail("seated pilot resolution failed: seated=" + seated
                        + " bystander=" + PilotAuthority.requireSeatedPilot(level, bystander, chairPos));
                return;
            }
            if (!PilotAuthority.applyChairConfig(pilot, chairPos, true) || !chair.isFireControlUnlocked()) {
                h.fail("seated pilot could not unlock chair fire control");
                return;
            }
            rig.access().setFireControlArmed(false);
            if (PilotAuthority.applyTrigger(bystander, chairPos, TRIGGER_AUTONOMOUS_1, false)
                    || rig.access().isFireControlArmed() || rig.access().pilotTriggerMask(level.getGameTime()) != 0) {
                h.fail("bystander trigger packet armed or latched the walker");
                return;
            }
            if (!PilotAuthority.applyTrigger(pilot, chairPos, TRIGGER_AUTONOMOUS_1, false)
                    || !rig.access().isFireControlArmed()
                    || rig.access().pilotTriggerMask(level.getGameTime()) != TRIGGER_AUTONOMOUS_1) {
                h.fail("seated pilot trigger packet was rejected");
                return;
            }
            if (!PilotAuthority.applyTrigger(pilot, chairPos, 0, true)
                    || rig.access().isFireControlArmed()
                    || rig.access().pilotTriggerMask(level.getGameTime()) != 0) {
                h.fail("seated pilot explicit release did not clear fire control");
                return;
            }
            long now = level.getGameTime();
            Vec3 aimPoint = new Vec3(center.x + 3.0D, center.y + 1.0D, center.z);
            if (!PilotAuthority.applyAim(pilot, chairPos, true, aimPoint)) {
                h.fail("seated pilot aim packet to visible open air was rejected: eye="
                        + pilot.getEyePosition() + " target=" + aimPoint);
                return;
            }
            Vec3 stored = rig.access().getAimTarget(now);
            if (stored == null || stored.distanceToSqr(aimPoint) > 1.0E-6D) {
                h.fail("seated pilot aim point was not stored: stored=" + stored + " expected=" + aimPoint);
                return;
            }
            if (PilotAuthority.applyAim(bystander, chairPos, true, aimPoint.add(0.0D, 2.0D, 0.0D))
                    || rig.access().getAimTarget(now) == null
                    || rig.access().getAimTarget(now).distanceToSqr(aimPoint) > 1.0E-6D) {
                h.fail("bystander aim packet overwrote or cleared the pilot's target");
                return;
            }
            Vec3 tooFar = pilot.getEyePosition().add(PilotAuthority.MAX_AIM_RANGE + 1.0D, 0.0D, 0.0D);
            if (PilotAuthority.applyAim(pilot, chairPos, true, tooFar)
                    || rig.access().getAimTarget(now) == null
                    || rig.access().getAimTarget(now).distanceToSqr(aimPoint) > 1.0E-6D) {
                h.fail("out-of-range aim packet was accepted or changed the pilot target");
                return;
            }
            if (!PilotAuthority.applyFaceActivation(pilot, chairPos, List.of())
                    || PilotAuthority.applyFaceActivation(bystander, chairPos, List.of())
                    || !PilotAuthority.applyRedstoneChannels(pilot, chairPos, List.of())
                    || PilotAuthority.applyRedstoneChannels(bystander, chairPos, List.of())
                    || PilotAuthority.applyControllerConfig(bystander, chairPos, true, false, true)
                    || PilotAuthority.applyControllerConfig(pilot, chairPos, true, false, true)) {
                h.fail("chair output/controller packets were not bound to the seated pilot/menu authority");
                return;
            }
            PilotAuthority.clearPlayer(pilot.getUUID());
            PilotAuthority.clearPlayer(bystander.getUUID());
            rig.access().clearAimTarget();
            seat.unmount(pilot);
            seat.discard();
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "pilot_authority_queue")
    public static void firstSeatedPilotKeepsControlUntilDismount(GameTestHelper h) {
        RigStart start = beginAutonomousRig(h, 181);
        if (start == null) {
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            Rig rig = assembleAutonomousRig(h, start, 0);
            if (rig == null) {
                return;
            }
            ServerLevel level = rig.level();
            BlockPos[] chairPositions = findWorldChairPositions(level, start.pad(), 3);
            if (chairPositions == null) {
                h.fail("could not find three loaded world cells for linked pilot chairs");
                return;
            }
            ControlChairBlockEntity[] chairs = new ControlChairBlockEntity[chairPositions.length];
            TestSeat[] seats = new TestSeat[chairPositions.length];
            for (int i = 0; i < seats.length; i++) {
                BlockPos pos = chairPositions[i];
                level.setBlockAndUpdate(pos, ModRegistry.CONTROL_CHAIR.get().defaultBlockState());
                if (!(level.getBlockEntity(pos) instanceof ControlChairBlockEntity chair)) {
                    h.fail("linked pilot chair block entity missing at " + pos);
                    return;
                }
                chair.linkedWalker = rig.core().walkerId();
                if (i == 1) {
                    chair.setFireControlUnlocked(true);
                }
                chair.setChanged();
                Vec3 center = Vec3.atCenterOf(pos);
                TestSeat seat = new TestSeat(level);
                seat.setChairPos(pos);
                seat.setPos(center.x, center.y + ControlChairSeatEntity.SEAT_Y_OFFSET, center.z);
                if (!level.addFreshEntity(seat)) {
                    h.fail("could not spawn linked pilot seat at " + pos);
                    return;
                }
                chairs[i] = chair;
                seats[i] = seat;
            }

            SeatedTestPlayer main = new SeatedTestPlayer(level,
                    new GameProfile(UUID.randomUUID(), "queue-main-pilot"));
            SeatedTestPlayer reserve = new SeatedTestPlayer(level,
                    new GameProfile(UUID.randomUUID(), "queue-reserve"));
            SeatedTestPlayer third = new SeatedTestPlayer(level,
                    new GameProfile(UUID.randomUUID(), "queue-third"));
            SeatedTestPlayer[] riders = {main, reserve, third};
            for (int i = 0; i < seats.length; i++) {
                Vec3 center = Vec3.atCenterOf(chairPositions[i]);
                SeatedTestPlayer player = riders[i];
                player.setPos(center.x, center.y, center.z);
                if (!seats[i].mount(player) || seats[i].pilotPosition() != i + 1) {
                    h.fail("pilot could not actually board seat " + i);
                    return;
                }
            }

            BlockPos mainChair = chairPositions[0];
            BlockPos reserveChair = chairPositions[1];
            BlockPos motorPos = findProxySite(level, rig.hull(), rig.core().getBlockPos());
            if (motorPos == null || !level.setBlockAndUpdate(motorPos, ModRegistry.LAVA_MOTOR.get().defaultBlockState())
                    || !(level.getBlockEntity(motorPos) instanceof LavaMotorBlockEntity motor)) {
                h.fail("could not install the pilot-controlled lava motor");
                return;
            }
            IFluidHandler inlet = motor.getFluidInput(Direction.WEST);
            if (inlet == null || inlet.fill(new FluidStack(Fluids.LAVA, 1000), IFluidHandler.FluidAction.EXECUTE) != 1000) {
                h.fail("could not fuel the pilot-controlled lava motor");
                return;
            }
            motor.tick();
            if (motor.getGeneratedSpeed() == 0 || motor.getSpeed() == 0) {
                h.fail("a seated pilot must enable the supplied motor before arming fire control");
                return;
            }
            if (!PilotAuthority.canDriveChair(main, mainChair)
                    || PilotAuthority.canDriveChair(reserve, reserveChair)) {
                h.fail("successful seat order did not grant movement only to the first pilot");
                return;
            }
            if (!PilotAuthority.applyChairConfig(main, mainChair, true)
                    || !chairs[0].isFireControlUnlocked()
                    || !PilotAuthority.applyTrigger(main, mainChair, TRIGGER_AUTONOMOUS_1, false)
                    || rig.access().pilotTriggerMask(level.getGameTime()) != TRIGGER_AUTONOMOUS_1) {
                h.fail("first seated pilot could not claim and hold walker trigger input");
                return;
            }

            if (PilotAuthority.applyAim(reserve, reserveChair, false, Vec3.ZERO)
                    || PilotAuthority.applyTrigger(reserve, reserveChair, 0, true)
                    || !rig.access().isFireControlArmed()
                    || rig.access().pilotTriggerMask(level.getGameTime()) != TRIGGER_AUTONOMOUS_1) {
                h.fail("queued pilot aim/release affected the main pilot's active trigger");
                return;
            }

            seats[2].unmount(third);
            if (!rig.access().isFireControlArmed() || rig.access().pilotTriggerMask(level.getGameTime()) != TRIGGER_AUTONOMOUS_1
                    || !seats[2].mount(third) || seats[2].pilotPosition() != 3) {
                h.fail("leaving and rejoining the queue interrupted the current driver");
                return;
            }

            // Locking insurance and sending a release are valid for the seated
            // driver, but neither action promotes the already seated reserve.
            if (!PilotAuthority.applyChairConfig(main, mainChair, false)
                    || chairs[0].isFireControlUnlocked()
                    || rig.access().isFireControlArmed()
                    || !PilotAuthority.applyTrigger(main, mainChair, 0, true)
                    || rig.access().pilotTriggerMask(level.getGameTime()) != 0) {
                h.fail("main pilot could not lock insurance and release held inputs");
                return;
            }

            long now = level.getGameTime();
            if (PilotAuthority.applyAim(reserve, reserveChair, false, Vec3.ZERO)) {
                h.fail("queued pilot aim was accepted before the first pilot dismounted");
                return;
            }
            if (PilotAuthority.applyTrigger(reserve, reserveChair, TRIGGER_AUTONOMOUS_1, false)) {
                h.fail("queued pilot trigger was accepted before the first pilot dismounted");
                return;
            }
            if (PilotAuthority.applyChairConfig(reserve, reserveChair, false) || !chairs[1].isFireControlUnlocked()) {
                h.fail("queued pilot changed chair fire-control insurance");
                return;
            }
            if (PilotAuthority.cycleRadarMode(reserve, reserveChair)) {
                h.fail("queued pilot changed the walker's radar mode");
                return;
            }
            if (PilotAuthority.applyChairAimMode(reserve, reserveChair, false)) {
                h.fail("queued pilot changed chair aim-assist mode");
                return;
            }
            if (PilotAuthority.applyFaceActivation(reserve, reserveChair, List.of())) {
                h.fail("queued pilot changed marked-face outputs");
                return;
            }
            if (PilotAuthority.applyRedstoneChannels(reserve, reserveChair, List.of())) {
                h.fail("queued pilot changed wireless redstone outputs");
                return;
            }
            if (rig.access().pilotTriggerMask(now) != 0) {
                h.fail("queued pilot changed the main pilot's held trigger mask");
                return;
            }

            // The first pilot remains authorized after locking and releasing,
            // then leaves through the seat's passenger removal hook.
            if (!PilotAuthority.applyChairConfig(main, mainChair, true)
                    || !PilotAuthority.applyAim(main, mainChair, false, Vec3.ZERO)
                    || !PilotAuthority.applyTrigger(main, mainChair, TRIGGER_AUTONOMOUS_1, false)) {
                h.fail("main pilot lost authority after a safety lock/release cycle");
                return;
            }
            WalkerPoseAccess.applyRememberWalkKeys(rig.core(), true);
            int latchedForward = (1 << 19) | 1;
            rig.core().receiveInput(latchedForward, now);
            seats[0].unmount(main);
            motor.tick();
            if (motor.getGeneratedSpeed() == 0) {
                h.fail("driver handoff must keep the motor running while a passenger remains");
                return;
            }
            if (main.getVehicle() != null || seats[0].getPassengers().contains(main)
                    || ((rig.core().input | rig.core().latchedInput) & 1) != 0
                    || seats[1].pilotPosition() != 1 || seats[2].pilotPosition() != 2
                    || PilotAuthority.canDriveChair(third, chairPositions[2])
                    || PilotAuthority.canDriveChair(main, mainChair)
                    || !PilotAuthority.canDriveChair(reserve, reserveChair)
                    || rig.access().pilotTriggerMask(level.getGameTime()) != 0
                    || rig.access().isFireControlArmed()) {
                h.fail("main dismount left riding state or trigger/armed input behind");
                return;
            }

            if (!PilotAuthority.applyChairConfig(reserve, reserveChair, true)
                    || !chairs[1].isFireControlUnlocked()
                    || !PilotAuthority.applyAim(reserve, reserveChair, false, Vec3.ZERO)
                    || !PilotAuthority.applyTrigger(reserve, reserveChair, TRIGGER_AUTONOMOUS_1, false)
                    || rig.access().pilotTriggerMask(level.getGameTime()) != TRIGGER_AUTONOMOUS_1) {
                h.fail("next seated pilot did not receive clean control after the main pilot left");
                return;
            }
            if (PilotAuthority.applyTrigger(main, mainChair, 0, true)
                    || !rig.access().isFireControlArmed()
                    || rig.access().pilotTriggerMask(level.getGameTime()) != TRIGGER_AUTONOMOUS_1) {
                h.fail("former pilot's delayed release cleared the new pilot's inputs");
                return;
            }
            if (!seats[0].mount(main) || seats[0].pilotPosition() != 3) {
                h.fail("a returning driver did not join at the back of the queue");
                return;
            }
            PilotAuthority.clearPlayer(reserve.getUUID());
            if (!PilotAuthority.canDriveChair(third, chairPositions[2])
                    || PilotAuthority.canDriveChair(main, mainChair)
                    || seats[0].pilotPosition() != 2 || rig.access().isFireControlArmed()) {
                h.fail("driver disconnect did not promote the longest waiting pilot");
                return;
            }
            rig.core().receiveInput(latchedForward, now);
            seats[0].unmount(main);
            if ((rig.core().input & 1) == 0) {
                h.fail("a waiting passenger leaving interrupted the driver");
                return;
            }
            seats[2].unmount(third);
            motor.tick();
            if (motor.getGeneratedSpeed() != 0 || motor.getSpeed() != 0) {
                h.fail("remembered walking must not keep an uncrewed motor running");
                return;
            }
            if ((rig.core().latchedInput & 1) == 0 || (rig.core().input & 1) == 0) {
                h.fail("last driver did not retain walking with the setting enabled");
                return;
            }
            WalkerPoseAccess.applyRememberWalkKeys(rig.core(), false);
            if (((rig.core().input | rig.core().latchedInput) & 1) != 0 || !seats[2].mount(third)) {
                h.fail("disabling remembered walking failed to stop the walker or allow remount");
                return;
            }
            motor.tick();
            if (motor.getGeneratedSpeed() == 0) {
                h.fail("remounting must restart the motor without another fluid transfer");
                return;
            }
            WalkerPoseAccess.applyGaitOptimization(rig.core(), true);
            rig.core().receiveInput(latchedForward, now);
            seats[2].unmount(third);
            if (((rig.core().input | rig.core().latchedInput) & 1) != 0 || rig.core().analogDrive != 0) {
                h.fail("last driver left movement behind with remembered walking disabled");
                return;
            }
            seats[1].unmount(reserve);
            for (int i = 0; i < seats.length; i++) {
                seats[i].discard();
                PilotAuthority.clearPlayer(riders[i].getUUID());
            }
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "chair_face_sublevels")
    public static void seatedPilotMarkedFacesPowerHullArmAndLegSubLevels(GameTestHelper h) {
        RigStart start = beginAutonomousRig(h, 152);
        if (start == null) {
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            ServerLevel level = start.level();
            SubLevel hull = findWalker(h, start.pad());
            WalkerCoreBlockEntity core = hull == null ? null : coreAt(level, hull);
            if (hull == null || core == null || !(core instanceof CombatWalkerAccess access)) {
                h.fail("assembled Sable walker/core missing for chair face sub-level test");
                return;
            }
            if (!access.isCombatWalker() && !access.convertToCombatWalker()) {
                h.fail("could not convert assembled walker to combat walker");
                return;
            }
            SubLevelContainer container = SubLevelContainer.getContainer(level);
            SubLevel arm = null;
            SubLevel leg = null;
            if (container != null) {
                for (LegRuntime runtime : core.legs) {
                    if (runtime == null || runtime.built == null || runtime.built.segments.isEmpty()) {
                        continue;
                    }
                    SubLevel last = container.getSubLevel(
                            runtime.built.segments.get(runtime.built.segments.size() - 1));
                    if (last == null || last.isRemoved()) {
                        continue;
                    }
                    if (runtime.arm && arm == null) {
                        arm = last;
                    } else if (!runtime.arm && leg == null) {
                        leg = last;
                    }
                }
            }
            if (arm == null || leg == null) {
                h.fail("walker has no arm/leg Sable sub-levels: arm=" + arm + " leg=" + leg);
                return;
            }

            BlockPos chairPos = null;
            for (int dx = -19; dx <= -15 && chairPos == null; dx++) {
                for (int dz = -19; dz <= -15; dz++) {
                    BlockPos candidate = start.pad().offset(dx, 1, dz);
                    if (level.getBlockState(candidate).isAir()
                            && Sable.HELPER.getContaining(level, candidate) == null) {
                        chairPos = candidate.immutable();
                        break;
                    }
                }
            }
            if (chairPos == null) {
                h.fail("no free world cell beside the walker pad for the face sub-level test chair");
                return;
            }
            level.setBlockAndUpdate(chairPos, ModRegistry.CONTROL_CHAIR.get().defaultBlockState());
            if (!(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity chair)) {
                h.fail("face sub-level test control chair block entity missing");
                return;
            }
            chair.linkedWalker = core.walkerId();
            chair.setChanged();
            Vec3 center = Vec3.atCenterOf(chairPos);
            TestSeat seat = new TestSeat(level);
            seat.setChairPos(chairPos);
            seat.setPos(center.x, center.y + ControlChairSeatEntity.SEAT_Y_OFFSET, center.z);
            if (!level.addFreshEntity(seat)) {
                h.fail("could not spawn face sub-level test seat");
                return;
            }
            SeatedTestPlayer pilot = new SeatedTestPlayer(level,
                    new GameProfile(UUID.randomUUID(), "face-sublevel-pilot"));
            pilot.setPos(center.x, center.y, center.z);
            if (!seat.mount(pilot) || PilotAuthority.requireSeatedPilot(level, pilot, chairPos) == null) {
                h.fail("face sub-level test pilot could not board or was not authorized");
                return;
            }

            SubLevel[] bodies = {hull, arm, leg};
            String[] names = {"hull", "arm", "leg"};
            BlockPos[] lamps = new BlockPos[bodies.length];
            FaceRef[] faces = new FaceRef[bodies.length];
            for (int i = 0; i < bodies.length; i++) {
                BlockPos lampPos = WalkerEquipmentTestSupport.findFreeSegmentCell(level, bodies[i]);
                if (lampPos == null) {
                    h.fail("no free " + names[i] + " sub-level cell for a redstone lamp");
                    return;
                }
                level.setBlock(lampPos, Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
                Direction markedFace = null;
                for (Direction direction : Direction.values()) {
                    BlockPos neighbor = lampPos.relative(direction);
                    if (level.getBlockState(neighbor).isAir()
                            && bodies[i].equals(Sable.HELPER.getContaining(level, neighbor))) {
                        markedFace = direction;
                        break;
                    }
                }
                if (markedFace == null) {
                    h.fail("no free marked face beside " + names[i] + " sub-level lamp at " + lampPos);
                    return;
                }
                lamps[i] = lampPos.immutable();
                faces[i] = new FaceRef(lampPos, markedFace);
            }

            if (!PilotAuthority.applyFaceActivation(pilot, chairPos, List.of(faces))) {
                h.fail("seated pilot marked-face request for hull/arm/leg sub-levels was rejected");
                return;
            }
            for (int i = 0; i < bodies.length; i++) {
                BlockPos source = lamps[i].relative(faces[i].face());
                int signal = level.getSignal(source, faces[i].face());
                if (signal != 15 || !level.hasNeighborSignal(lamps[i])
                        || !level.getBlockState(lamps[i]).getValue(BlockStateProperties.LIT)) {
                    h.fail("marked face on " + names[i] + " sub-level did not power its lamp: signal="
                            + signal + " neighborSignal=" + level.hasNeighborSignal(lamps[i])
                            + " lit=" + level.getBlockState(lamps[i]).getValue(BlockStateProperties.LIT)
                            + " lamp=" + lamps[i] + " face=" + faces[i].face());
                    return;
                }
            }

            if (!PilotAuthority.applyFaceActivation(pilot, chairPos, List.of())) {
                h.fail("seated pilot could not release hull/arm/leg marked-face outputs");
                return;
            }
            for (int i = 0; i < bodies.length; i++) {
                BlockPos source = lamps[i].relative(faces[i].face());
                if (level.getSignal(source, faces[i].face()) != 0 || level.hasNeighborSignal(lamps[i])) {
                    h.fail("marked face on " + names[i] + " sub-level stayed powered after release");
                    return;
                }
            }

            PilotAuthority.clearPlayer(pilot.getUUID());
            seat.unmount(pilot);
            seat.discard();
            h.succeed();
        });
    }

    @Nullable
    private static BlockPos[] findWorldChairPositions(ServerLevel level, BlockPos pad, int count) {
        BlockPos[] result = new BlockPos[count];
        int found = 0;
        for (int dx = -19; dx <= -15; dx++) {
            for (int dz = -19; dz <= -15; dz++) {
                BlockPos candidate = pad.offset(dx, 1, dz);
                if (!level.getBlockState(candidate).isAir()
                        || Sable.HELPER.getContaining(level, candidate) != null) {
                    continue;
                }
                result[found++] = candidate.immutable();
                if (found == count) {
                    return result;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Shared real-rig helpers for the autonomous acceptance tests
    // ------------------------------------------------------------------

    private record Rig(ServerLevel level, SubLevel hull, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                       WalkerWeaponState weapon, BlockPos mountPos, CannonMountBlockEntity mount,
                       CbcFireControlMount control, MountedAutocannonContraption auto) {
    }

    private record RigStart(ServerLevel level, BlockPos pad) {
    }

    /**
     * Places and assembles the real Sable walker immediately when the test
     * starts. Sable needs the following server ticks to materialize/tick the
     * new sub-level before the rig can be resolved.
     */
    @Nullable
    private static RigStart beginAutonomousRig(GameTestHelper h, int slot) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, slot);
        BlockPos placedCore = DemoWalkers.place(level, pad.above(), Direction.WEST,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        var assembled = WalkerAssembler.assemble(level, placedCore);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for autonomous real-mount test failed: " + assembled);
            return null;
        }
        return new RigStart(level, pad);
    }

    @Nullable
    private static Rig assembleAutonomousRig(GameTestHelper h, RigStart start, int rounds) {
        ServerLevel level = start.level();
        SubLevel hull = findWalker(h, start.pad());
        WalkerCoreBlockEntity core = hull == null ? null : coreAt(level, hull);
        if (hull == null || core == null || !(core instanceof CombatWalkerAccess access)) {
            h.fail("assembled Sable walker/core missing for autonomous real-mount test");
            return null;
        }
        BlockPos mountPos = findRigOrigin(level, hull, core.getBlockPos());
        if (mountPos == null || !placeNativeAutocannon(level, mountPos)
                || !(level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount)
                || !(mount instanceof CbcFireControlMount control)) {
            h.fail("could not place native CBC rig in Sable hull at " + mountPos);
            return null;
        }
        mount.onRedstoneUpdate(true, false, false, false, 0);
        if (!mount.isRunning() || mount.getContraption() == null
                || !(mount.getContraption().getContraption() instanceof MountedAutocannonContraption auto)) {
            h.fail("native CBC assembly failed inside Sable hull: "
                    + (mount.getLastAssemblyException() == null ? "no exception"
                    : mount.getLastAssemblyException().component.getString()));
            return null;
        }
        if (!placeAndBindMountProxy(level, mountPos)) {
            h.fail("could not place and bind the CBC mount proxy beside " + mountPos);
            return null;
        }
        if (!access.isCombatWalker() && !access.convertToCombatWalker()) {
            h.fail("could not convert assembled walker to combat walker");
            return null;
        }
        WalkerWeaponState weapon = access.getOrCreateWeaponState();
        if (weapon == null) {
            h.fail("weapon state missing for autonomous real-mount test");
            return null;
        }
        if (!WalkerEquipmentTestSupport.installOnHull(level, hull, core, access,
                WalkerEquipmentSlot.RADAR_CONTROLLER)) {
            h.fail("could not install radar controller for autonomous real-mount rig");
            return null;
        }
        if (rounds > 0) {
            ItemStack ammo = new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "machine_gun_round")), rounds);
            ItemStack remainder = auto.insertItemIntoCannon(ammo, false);
            if (!remainder.isEmpty() || ammoCount(auto) != rounds) {
                h.fail("could not load " + rounds + " real autocannon rounds: remainder=" + remainder
                        + " queued=" + ammoCount(auto));
                return null;
            }
        }
        if (!weapon.setCannonAssignment(mountPos, FireAssignment.AUTONOMOUS_1)
                || !weapon.setCannonAimSource(mountPos, AimSource.AUTONOMOUS)) {
            h.fail("could not bind the real autocannon to AUTONOMOUS_1 + AUTONOMOUS at " + mountPos);
            return null;
        }
        return new Rig(level, hull, core, access, weapon, mountPos.immutable(), mount, control, auto);
    }

    @Nullable
    private static Pillager spawnHostile(ServerLevel level, Vec3 center, boolean invulnerable) {
        Pillager target = EntityType.PILLAGER.create(level);
        if (target == null) {
            return null;
        }
        target.setNoAi(true);
        target.setNoGravity(true);
        target.setSilent(true);
        target.setInvulnerable(invulnerable);
        target.setPos(center.x, center.y - target.getBbHeight() / 2.0D, center.z);
        return level.addFreshEntity(target) ? target : null;
    }

    private static void tickAutonomous(Rig rig, int mask) {
        long now = rig.level().getGameTime();
        rig.access().setPilotTriggerMask(mask, now);
        ArmamentCoordinator.tick(rig.core());
        rig.mount().tick();
        if (rig.mount().getContraption() != null && rig.mount().getContraption().isAlive()) {
            rig.mount().getContraption().tick();
        }
    }

    private static void tickFollow(Rig rig, Vec3 target, int mask) {
        long now = rig.level().getGameTime();
        rig.access().setAimTarget(target, now);
        rig.access().setPilotTriggerMask(mask, now);
        ArmamentCoordinator.tick(rig.core());
        rig.mount().tick();
        if (rig.mount().getContraption() != null && rig.mount().getContraption().isAlive()) {
            rig.mount().getContraption().tick();
        }
    }

    private static int tickUntilAmmoBelow(Rig rig, int threshold, int maxTicks) {
        for (int i = 1; i <= maxTicks; i++) {
            tickAutonomous(rig, TRIGGER_AUTONOMOUS_1);
            if (ammoCount(rig.auto()) < threshold) {
                return i;
            }
        }
        return -1;
    }

    @Nullable
    private static StationFireControlReadout fireControl(Rig rig) {
        var readout = rig.access().getArmamentReadout();
        return readout == null ? null : readout.fireControlFor("cbc_mount:" + rig.mountPos().asLong());
    }

    @Nullable
    private static BlockPos findWorldBlocker(ServerLevel level, SubLevel hull, Vec3 from, Vec3 to) {
        for (double t = 0.2D; t <= 0.8D; t += 0.02D) {
            Vec3 point = from.lerp(to, t);
            if (point.distanceTo(to) < 1.5D) {
                continue;
            }
            BlockPos pos = BlockPos.containing(point);
            if (level.getBlockState(pos).isAir() && level.getBlockEntity(pos) == null
                    && !hull.equals(Sable.HELPER.getContaining(level, pos))) {
                return pos.immutable();
            }
        }
        return null;
    }

    /**
     * Picks an air cell in the walker's own Sable plot along the muzzle ray.
     * The cell is written directly into the hull plot (not the ordinary world)
     * so the occluder is genuinely part of the walker's own sub-level.
     */
    @Nullable
    private static BlockPos findLocalHullBlocker(SubLevel hull, Vec3 rayStart, Vec3 axis) {
        var plot = hull.getPlot();
        var access = plot.getEmbeddedLevelAccessor();
        BlockPos center = plot.getCenterBlock();
        for (double distance = 0.1D; distance <= 6.0D; distance += 0.1D) {
            Vec3 point = rayStart.add(axis.scale(distance));
            Vec3 local = hull.logicalPose().transformPositionInverse(point);
            // The embedded accessor offsets its argument by the plot centre
            // before touching the plot level, so pass the centre-relative cell.
            BlockPos accessPos = BlockPos.containing(local).subtract(center);
            if (access.getBlockState(accessPos).isAir()) {
                return accessPos.immutable();
            }
        }
        return null;
    }

    private static String hullWorldBounds(SubLevel hull) {
        var box = hull.getPlot().getBoundingBox();
        if (box == null) {
            return "<none>";
        }
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        for (int x : new int[]{box.minX(), box.maxX() + 1}) {
            for (int y : new int[]{box.minY(), box.maxY() + 1}) {
                for (int z : new int[]{box.minZ(), box.maxZ() + 1}) {
                    Vec3 p = hull.logicalPose().transformPosition(new Vec3(x, y, z));
                    minX = Math.min(minX, p.x);
                    minY = Math.min(minY, p.y);
                    minZ = Math.min(minZ, p.z);
                    maxX = Math.max(maxX, p.x);
                    maxY = Math.max(maxY, p.y);
                    maxZ = Math.max(maxZ, p.z);
                }
            }
        }
        return String.format(Locale.ROOT, "x[%.2f,%.2f] y[%.2f,%.2f] z[%.2f,%.2f]",
                minX, maxX, minY, maxY, minZ, maxZ);
    }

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

    private static int countItem(ChestBlockEntity chest, String path) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("createbigcannons", path);
        var item = BuiltInRegistries.ITEM.get(id);
        int total = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static AbstractAutocannonBreechBlockEntity breechOf(MountedAutocannonContraption auto) {
        return (AbstractAutocannonBreechBlockEntity) auto.presentBlockEntities.get(auto.getStartPos());
    }

    private static int ammoCount(MountedAutocannonContraption auto) {
        return auto.presentBlockEntities.get(auto.getStartPos()) instanceof AbstractAutocannonBreechBlockEntity breech
                ? breech.getInputBuffer().size() : -1;
    }

    private static Vec3 mountWorldPivot(CannonMountBlockEntity mount) {
        SubLevel sub = Sable.HELPER.getContaining(mount.getContraption());
        Vec3 local = mount.getContraption().position();
        return sub == null ? local : sub.logicalPose().transformPosition(local);
    }

    private static boolean placeNativeAutocannon(ServerLevel level, BlockPos mountPos) {
        Direction facing = Direction.WEST;
        var barrel = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("createbigcannons", "cast_iron_autocannon_barrel"));
        var spring = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("createbigcannons", "cast_iron_autocannon_recoil_spring"));
        var breech = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("createbigcannons", "cast_iron_autocannon_breech"));
        var mountBlock = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("createbigcannons", "cannon_mount"));
        level.setBlock(mountPos.offset(-2, 2, 0), barrel.defaultBlockState()
                .setValue(AutocannonBarrelBlock.FACING, facing), 3);
        level.setBlock(mountPos.offset(-1, 2, 0), barrel.defaultBlockState()
                .setValue(AutocannonBarrelBlock.FACING, facing), 3);
        level.setBlock(mountPos.offset(0, 2, 0), spring.defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing), 3);
        level.setBlock(mountPos.offset(1, 2, 0), breech.defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing)
                .setValue(AutocannonBreechBlock.HANDLE, false), 3);
        for (int dx = -2; dx <= 1; dx++) {
            AutocannonBlock.onPlace(level, mountPos.offset(dx, 2, 0));
        }
        level.setBlock(mountPos, mountBlock.defaultBlockState()
                .setValue(CannonMountBlock.HORIZONTAL_FACING, facing)
                .setValue(CannonMountBlock.VERTICAL_DIRECTION, Direction.DOWN), 3);
        return level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity;
    }

    /**
     * Places a CBC mount proxy directly above the rig (kept free by
     * {@link #isFreeRigVolume}) and binds it to the mount. Walker control now
     * exists only through a bound proxy.
     */
    private static boolean placeAndBindMountProxy(ServerLevel level, BlockPos mountPos) {
        BlockPos proxyPos = mountPos.above();
        level.setBlock(proxyPos, ModRegistry.CBC_MOUNT_PROXY.get().defaultBlockState(), 3);
        if (!(level.getBlockEntity(proxyPos) instanceof CbcMountProxyBlockEntity proxy)) {
            return false;
        }
        return proxy.bindTo(mountPos) && proxy.isBoundTo(mountPos);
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
