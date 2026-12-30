package com.combatwalkers.armament.runtime;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonHeadClassifier;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStation;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStationFactory;
import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import com.combatwalkers.armament.compat.createbigcannons.CbcMuzzlePose;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyBlockEntity;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.ArmamentReadout;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.gametest.WalkerEquipmentTestSupport;
import com.combatwalkers.firecontrol.model.AssistAimState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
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
import rbasamoyai.createbigcannons.munitions.autocannon.AbstractAutocannonProjectile;

import java.util.List;

import static com.combatwalkers.ModRegistry.MOD_ID;

/**
 * Drives the real mounted-station runtime every tick against a real assembled
 * CBC autocannon. Lifecycle revisions are the only mounted-station update
 * source; unchanged revisions must not resolve or replace stations.
 */
@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class MountedStationRuntimeGameTests {
    private static final double EPS = 1.0E-6D;
    private static final double EXPECTED_CPU = 1.3D;
    private static final double EXPECTED_PG = 1.6D;

    private MountedStationRuntimeGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    @GameTest(template = "chair_test", batch = "cbc_mount_turret", timeoutTicks = 400)
    public static void mountedTurretStaysTakenOverLoadedAndAimingBetweenScans(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos mountPos = h.absolutePos(new BlockPos(2, 1, 2));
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
        if (!(level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount)
                || !(mount instanceof CbcFireControlMount control)) {
            h.fail("real CBC cannon mount with fire-control bridge missing");
            return;
        }
        mount.onRedstoneUpdate(true, false, false, false, 0);
        if (!mount.isRunning() || mount.getContraption() == null
                || !(mount.getContraption().getContraption() instanceof MountedAutocannonContraption auto)) {
            h.fail("native autocannon assembly failed: "
                    + mount.getLastAssemblyException().component.getString());
            return;
        }
        ItemStack ammo = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath("createbigcannons", "autocannon_cartridge")), 5);
        ItemStack remainder = auto.insertItemIntoCannon(ammo, false);
        if (!remainder.isEmpty() || ammoCount(auto) != 5) {
            h.fail("could not load real autocannon breech: remainder=" + remainder + " count="
                    + ammoCount(auto));
            return;
        }
        TestWalkerCore core = new TestWalkerCore(h.absolutePos(new BlockPos(1, 1, 1)));
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker()) {
            h.fail("could not convert mounted turret runtime test walker");
            return;
        }
        WalkerWeaponState weapon = access.getOrCreateWeaponState();
        if (weapon == null) {
            h.fail("weapon state missing for mounted turret runtime test");
            return;
        }
        access.setFireControlArmed(true);
        boolean[] discoverable = {true};
        long[] lifecycleRevision = {1L};
        int[] resolutions = {0};
        CbcCannonMountStationFactory factory = new CbcCannonMountStationFactory();
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(ignored -> lifecycleRevision[0],
                context -> {
                    resolutions[0]++;
                    return discoverable[0] ? factory.createStations(level, List.of(mountPos)) : List.of();
                });
        Vec3 pivot = mount.getContraption().position();
        Vec3 targetA = pivot.add(-8.0D, 3.0D, 4.0D);
        Vec3 targetB = pivot.add(-8.0D, 3.0D, -4.0D);

        var sequence = h.startSequence();
        // Tick 0 consumes the initial assembly event and discovers the native autocannon.
        sequence.thenExecute(() -> {
            tickTurret(h, runtime, mount, core, access, weapon, targetA, false, "initial scan");
        }).thenExecuteFor(39, () -> {
            // Ticks 1..39 have no lifecycle change. The same station must stay
            // attached, exclusively taken over, and charged every tick.
            tickTurret(h, runtime, mount, core, access, weapon, targetA, false, "between scans");
        }).thenExecute(() -> {
            assertContinuouslyControlled(h, mount, access, "after first 40 tick window");
            float errorA = control.cbw$controlledAimErrorDegrees(targetA);
            if (errorA > 2.0F) {
                h.fail("turret did not keep tracking direct crosshair target A across scan intervals: error="
                        + errorA);
                return;
            }
            if (ammoCount(auto) != 5) {
                h.fail("unheld trigger consumed ammunition while tracking: " + ammoCount(auto));
            }
        }).thenExecute(() -> {
            // A repeated lifecycle notification with unchanged configuration
            // must retain the live adapter, while the crosshair target changes.
            lifecycleRevision[0]++;
            tickTurret(h, runtime, mount, core, access, weapon, targetB, false, "second scan");
        }).thenExecuteFor(29, () -> {
            tickTurret(h, runtime, mount, core, access, weapon, targetB, false, "retargeting");
        }).thenExecute(() -> {
            assertContinuouslyControlled(h, mount, access, "after retargeting");
            float errorB = control.cbw$controlledAimErrorDegrees(targetB);
            if (errorB > 2.0F) {
                h.fail("turret did not follow the pilot's updated crosshair target B: error=" + errorB);
                return;
            }
            if (ammoCount(auto) != 5) {
                h.fail("turret consumed ammunition without trigger while retargeting: " + ammoCount(auto));
            }
        }).thenExecuteFor(10, () -> {
            tickTurret(h, runtime, mount, core, access, weapon, targetB, false, "external redstone probe");
            // Native assembly/disassembly and fire input on every non-scan tick.
            mount.onRedstoneUpdate(false, true, true, false, 15);
            if (!mount.isRunning() || !control.cbw$isFireControlTakeover() || ammoCount(auto) != 5) {
                h.fail("external redstone escaped exclusive control: running=" + mount.isRunning()
                        + " takeover=" + control.cbw$isFireControlTakeover() + " ammo=" + ammoCount(auto));
            }
        }).thenExecuteFor(35, () -> {
            tickTurret(h, runtime, mount, core, access, weapon, targetB, true, "held trigger");
            if (!control.cbw$isFireControlTakeover()) {
                h.fail("held trigger lost exclusive takeover between scans");
            }
        }).thenExecute(() -> {
            assertContinuouslyControlled(h, mount, access, "after firing");
            if (ammoCount(auto) >= 5) {
                h.fail("authorized continuously tracked autocannon did not consume native ammunition: "
                        + ammoCount(auto));
            }
            // Stop asking the station to fire, then simulate the mount leaving
            // the walker's discovered set. Release may wait for the next scan,
            // but reservations and takeover must clear once it is seen gone.
            discoverable[0] = false;
            lifecycleRevision[0]++;
            mount.getYawInterface().setSpeed(0.0F);
            mount.getPitchInterface().setSpeed(0.0F);
        }).thenExecuteFor(45, () -> {
            long now = level.getGameTime();
            access.setAimTarget(targetB, now);
            access.setFireHeld(false, false, now);
            runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
            CombatWalkerState state = access.getCombatWalkerState();
            if (control.cbw$isFireControlTakeover()) {
                if (!mount.isRunning() || state == null
                        || Math.abs(state.cpu() - EXPECTED_CPU) > EPS
                        || Math.abs(state.powerGrid() - EXPECTED_PG) > EPS) {
                    h.fail("still-attached turret must keep full CPU/PG reservation and stay running");
                }
            } else if (state == null || state.cpu() > EPS || state.powerGrid() > EPS || !mount.isRunning()) {
                h.fail("released turret leaked CPU/PG or broke the native mount: cpu="
                        + (state == null ? "null" : state.cpu()) + " pg="
                        + (state == null ? "null" : state.powerGrid()) + " running=" + mount.isRunning());
            }
        }).thenExecute(() -> {
            CombatWalkerState state = access.getCombatWalkerState();
            if (control.cbw$isFireControlTakeover() || state == null
                    || state.cpu() > EPS || state.powerGrid() > EPS) {
                h.fail("removed turret was not detached at the next scan: takeover="
                        + control.cbw$isFireControlTakeover() + " cpu="
                        + (state == null ? "null" : state.cpu()) + " pg="
                        + (state == null ? "null" : state.powerGrid()));
                return;
            }
            if (resolutions[0] != 3) {
                h.fail("mounted station resolver ran without lifecycle changes: " + resolutions[0]);
                return;
            }
            runtime.detachAll(core);
            h.succeed();
        });
    }

    /**
     * A rebuilt cannon with the same station id, descriptor and CPU/PG load but
     * a different classified Head must replace the cached adapter. Otherwise
     * material/spring/breech changes keep old lead speed and HUD display data.
     */
    @GameTest(template = "chair_test", batch = "cbc_mount_turret", timeoutTicks = 120)
    public static void changedCannonHeadReplacesCachedStation(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos mountPos = h.absolutePos(new BlockPos(2, 1, 2));
        Rig rig = placeAssembledAutocannon(h, mountPos);
        if (rig == null) {
            h.fail("real autocannon rig missing for cannon-head identity test");
            return;
        }
        TestWalkerCore core = combatCore(h, level);
        if (core == null) {
            h.fail("combat core missing for cannon-head identity test");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        WalkerWeaponState weapon = access.getWeaponState();
        CbcCannonHeadClassifier.Head originalHead = CbcCannonHeadClassifier.classify(rig.auto());
        if (originalHead == null || weapon == null) {
            h.fail("original cannon head or weapon state missing");
            return;
        }
        CbcCannonHeadClassifier.Head alternateHead = new CbcCannonHeadClassifier.Head(
                originalHead.family(), originalHead.nativeType(), originalHead.barrelLength(),
                originalHead.mode(), originalHead.load(), cbc("bronze"), originalHead.chamberCount(),
                originalHead.muzzleCount(), originalHead.breechCount(), originalHead.recoilSpringCount(),
                originalHead.breechKind(), originalHead.autoLoadable(), 7.0D,
                originalHead.autocannonBarrelTravelled());
        StationId stationId = new StationId("cbc_mount:" + mountPos.asLong());
        CbcCannonMountStation original = new CbcCannonMountStation(stationId, FireAssignment.FOLLOW_LEFT,
                rig.mount(), originalHead, AimSource.FOLLOW_MOUSE);
        CbcCannonMountStation alternate = new CbcCannonMountStation(stationId, FireAssignment.FOLLOW_LEFT,
                rig.mount(), alternateHead, AimSource.FOLLOW_MOUSE);
        if (!original.descriptor().equals(alternate.descriptor())
                || !original.loadRequirement().equals(alternate.loadRequirement())
                || original.hasSameAdapterIdentity(alternate)
                || !original.hasSameAdapterIdentity(original)) {
            h.fail("test setup must keep descriptor/load equal while changing Head identity");
            return;
        }
        long[] revision = {1L};
        CbcCannonMountStation[] candidate = {original};
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(
                ignored -> revision[0], context -> List.of(candidate[0]));
        Vec3 target = rig.mount().getContraption().position().add(-8.0D, 3.0D, 4.0D);
        access.setAimTarget(target, level.getGameTime());
        access.setFireHeld(false, false, level.getGameTime());
        runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
        StationReadout before = readout(access, stationId.value());
        if (before == null || !before.nameKey().endsWith(".cast_iron")
                || !rig.control().cbw$isFireControlTakeover()) {
            h.fail("original station did not publish cast-iron readout/takeover: " + before);
            return;
        }
        revision[0]++;
        candidate[0] = alternate;
        runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
        StationReadout after = readout(access, stationId.value());
        if (after == null || !after.nameKey().endsWith(".bronze")
                || !after.nameArgs().equals(List.of("4"))
                || !alternate.head().equals(alternateHead)
                || rig.control().cbw$isFireControlTakeover() != true) {
            h.fail("changed cannon Head did not replace the cached station: before=" + before
                    + " after=" + after + " takeover=" + rig.control().cbw$isFireControlTakeover());
            runtime.detachAll(core);
            return;
        }
        runtime.detachAll(core);
        h.succeed();
    }

    /**
     * The lease belongs to the live runtime only. Removing the core (the same
     * hook vanilla uses for block removal and chunk unload) must release the
     * CBC mount immediately, with no coordinator or station tick afterwards.
     */
    @GameTest(template = "chair_test", batch = "cbc_mount_turret", timeoutTicks = 100)
    public static void coreRemovalReleasesMountedTakeoverWithoutAnotherTick(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos mountPos = h.absolutePos(new BlockPos(2, 1, 2));
        Rig rig = placeAssembledAutocannon(h, mountPos);
        if (rig == null) {
            h.fail("real autocannon rig missing for core-removal lease test");
            return;
        }
        // No proxy menu, saved weapons or targeting equipment before the first tick.
        TestWalkerCore core = new TestWalkerCore(h.absolutePos(new BlockPos(1, 1, 1)));
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker() || access.getWeaponState() != null) {
            h.fail("expected a freshly converted walker without weapon state");
            return;
        }
        access.setFireControlArmed(true);
        CbcCannonHeadClassifier.Head head = CbcCannonHeadClassifier.classify(rig.auto());
        if (head == null) {
            h.fail("real cannon head missing for core-removal lease test");
            return;
        }
        CbcCannonMountStation station = new CbcCannonMountStation(
                new StationId("cbc_mount:" + mountPos.asLong()), FireAssignment.FOLLOW_LEFT,
                rig.mount(), head, AimSource.FOLLOW_MOUSE);
        long[] revision = {1L};
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(
                ignored -> revision[0], context -> List.of(station));
        ArmamentCoordinator.installRuntimeForTest(core, runtime);
        long now = level.getGameTime();
        Vec3 target = rig.mount().getContraption().position().add(-8.0D, 3.0D, 4.0D);
        access.setAimTarget(target, now);
        access.setFireHeld(false, false, now);
        ArmamentCoordinator.tick(core);
        CombatWalkerState state = access.getCombatWalkerState();
        if (access.getWeaponState() == null || !rig.control().cbw$isFireControlTakeover() || state == null
                || Math.abs(state.cpu() - EXPECTED_CPU) > EPS
                || Math.abs(state.powerGrid() - EXPECTED_PG) > EPS) {
            h.fail("production coordinator did not arm/reserve the real mounted turret: takeover="
                    + rig.control().cbw$isFireControlTakeover() + " state=" + state);
            ArmamentCoordinator.release(core);
            return;
        }
        core.setRemoved();
        if (rig.control().cbw$isFireControlTakeover() || access.getArmamentReadout() != null
                || state.cpu() > EPS || state.powerGrid() > EPS) {
            h.fail("core removal left a lease/readout/reservation behind without a tick: takeover="
                    + rig.control().cbw$isFireControlTakeover() + " readout="
                    + access.getArmamentReadout() + " cpu=" + state.cpu() + " pg=" + state.powerGrid());
            return;
        }
        // A repeated invalidation must be harmless, and saving the mount after
        // release must never carry a takeover marker.
        core.invalidate();
        if (level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount
                && mount.saveWithFullMetadata(level.registryAccess()).contains("CombatWalkersFireControl")) {
            h.fail("released mount still wrote a persistent takeover marker");
            return;
        }
        h.succeed();
    }

    @Nullable
    private static StationReadout readout(CombatWalkerAccess access, String stationKey) {
        ArmamentReadout armament = access.getArmamentReadout();
        if (armament == null) {
            return null;
        }
        for (StationReadout readout : armament.stations()) {
            if (stationKey.equals(readout.stationKey())) {
                return readout;
            }
        }
        return null;
    }

    private static ResourceLocation cbc(String path) {
        return ResourceLocation.fromNamespaceAndPath("createbigcannons", path);
    }

    /**
     * Compares the station's read-only muzzle prediction against the actual
     * projectile position CBC creates in {@code fireShot}. The comparison is an
     * independent acceptance check of the bytecode-matched cursor/relative loop.
     */
    @GameTest(template = "chair_test", batch = "cbc_mount_turret", timeoutTicks = 100)
    public static void muzzlePoseMatchesRealCbcProjectileSpawn(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos mountPos = h.absolutePos(new BlockPos(2, 1, 2));
        Rig rig = placeAssembledAutocannon(h, mountPos);
        if (rig == null) {
            h.fail("real autocannon rig missing for muzzle-pose calibration");
            return;
        }
        ItemStack round = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath("createbigcannons", "machine_gun_round")), 1);
        ItemStack remainder = rig.auto().insertItemIntoCannon(round, false);
        if (!remainder.isEmpty()) {
            h.fail("could not load real autocannon round for muzzle calibration: " + remainder);
            return;
        }
        var entity = rig.mount().getContraption();
        var muzzle = rig.control().cbw$muzzleWorldPose();
        if (entity == null || muzzle == null) {
            h.fail("contraption or muzzle pose missing before native shot");
            return;
        }
        AABB search = AABB.ofSize(entity.position(), 64.0D, 64.0D, 64.0D);
        List<AbstractAutocannonProjectile> before = level.getEntitiesOfClass(
                AbstractAutocannonProjectile.class, search);
        rig.auto().onRedstoneUpdate(level, entity, true, CbcCannonMountStation.MAX_AUTOCANNON_POWER, rig.mount());
        rig.auto().fireShot(level, entity);
        List<AbstractAutocannonProjectile> after = level.getEntitiesOfClass(
                AbstractAutocannonProjectile.class, search);
        AbstractAutocannonProjectile spawned = null;
        for (AbstractAutocannonProjectile projectile : after) {
            if (!before.contains(projectile)) {
                spawned = projectile;
                break;
            }
        }
        if (spawned == null) {
            h.fail("native CBC fireShot did not spawn a projectile for muzzle calibration");
            return;
        }
        Vec3 expected = muzzle.spawnPoint();
        double error = spawned.position().distanceTo(expected);
        if (error > 1.0E-3D) {
            h.fail("station muzzle spawn differs from CBC's real projectile spawn: actual="
                    + spawned.position() + " predicted=" + expected + " error=" + error
                    + " pose=" + muzzle + " startPos=" + rig.auto().getStartPos()
                    + " orientation=" + rig.auto().initialOrientation());
            spawned.discard();
            return;
        }
        CbcMuzzlePose pose = muzzle;
        if (spawned.getDeltaMovement().dot(pose.axis()) <= 0.0D) {
            h.fail("native projectile velocity is not directed along predicted axis: velocity="
                    + spawned.getDeltaMovement() + " axis=" + pose.axis());
            spawned.discard();
            return;
        }
        spawned.discard();
        h.succeed();
    }

    private static void tickTurret(GameTestHelper h, ArmamentCoordinator.Runtime runtime,
                                   CannonMountBlockEntity mount, TestWalkerCore core,
                                   CombatWalkerAccess access, WalkerWeaponState weapon,
                                   Vec3 target, boolean holdPrimary, String phase) {
        long now = h.getLevel().getGameTime();
        access.setAimTarget(target, now);
        access.setFireHeld(holdPrimary, false, now);
        runtime.tick(h.getLevel(), core, access, weapon, access.getCombatWalkerState());
        // Simulate non-zero external kinetic input on both mount axes. While
        // taken over these shaft speeds must be ignored, not compete with aim.
        mount.getYawInterface().setSpeed(32.0F);
        mount.getPitchInterface().setSpeed(32.0F);
        if (mount.getYawInterface().getSpeed() == 0.0F || mount.getPitchInterface().getSpeed() == 0.0F) {
            h.fail("external shaft speed probe was not retained during " + phase);
        }
        assertContinuouslyControlled(h, mount, access, phase);
    }

    private static void assertContinuouslyControlled(GameTestHelper h, CannonMountBlockEntity mount,
                                                     CombatWalkerAccess access, String phase) {
        if (!(mount instanceof CbcFireControlMount control)) {
            h.fail("CBC mount bridge disappeared during " + phase + " at " + mount.getBlockPos());
            return;
        }
        CombatWalkerState state = access.getCombatWalkerState();
        if (!mount.isRunning() || !control.cbw$isFireControlTakeover() || state == null
                || Math.abs(state.cpu() - EXPECTED_CPU) > EPS
                || Math.abs(state.powerGrid() - EXPECTED_PG) > EPS) {
            h.fail("mounted turret state did not persist during " + phase
                    + ": running=" + mount.isRunning()
                    + " takeover=" + control.cbw$isFireControlTakeover()
                    + " cpu=" + (state == null ? "null" : state.cpu())
                    + " pg=" + (state == null ? "null" : state.powerGrid()));
        }
    }

    private record Rig(CannonMountBlockEntity mount, CbcFireControlMount control,
                       MountedAutocannonContraption auto) {
    }

    @Nullable
    private static Rig placeAssembledAutocannon(GameTestHelper h, BlockPos mountPos) {
        ServerLevel level = h.getLevel();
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
        if (!(level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount)
                || !(mount instanceof CbcFireControlMount control)) {
            return null;
        }
        mount.onRedstoneUpdate(true, false, false, false, 0);
        if (!mount.isRunning() || mount.getContraption() == null
                || !(mount.getContraption().getContraption() instanceof MountedAutocannonContraption auto)) {
            return null;
        }
        return new Rig(mount, control, auto);
    }

    @Nullable
    private static TestWalkerCore combatCore(GameTestHelper h, ServerLevel level) {
        TestWalkerCore core = new TestWalkerCore(h.absolutePos(new BlockPos(1, 1, 1)));
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker() || access.getOrCreateWeaponState() == null
                || access.getCombatWalkerState() == null) {
            return null;
        }
        access.setFireControlArmed(true);
        return core;
    }

    private static ItemStack autocannonCartridges(int count) {
        return new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath("createbigcannons", "autocannon_cartridge")), count);
    }

    private static boolean refillAutocannon(MountedAutocannonContraption auto) {
        auto.insertItemIntoCannon(autocannonCartridges(5), false);
        return ammoCount(auto) == 5;
    }

    private static void armamentTick(ArmamentCoordinator.Runtime runtime, ServerLevel level, TestWalkerCore core,
                                     CombatWalkerAccess access, WalkerWeaponState weapon, Vec3 target, int mask) {
        long now = level.getGameTime();
        access.setAimTarget(target, now);
        access.setPilotTriggerMask(mask, now);
        runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
    }

    /**
     * Dedicated far-away sky lane so the assisted lock's line-of-sight clip
     * cannot hit blocks of neighbouring GameTest templates. The slot is
     * exclusive to this test; Sable tests use slots 88/96/97.
     */
    private static BlockPos prepareAssistedAimArena(ServerLevel level) {
        BlockPos pad = new BlockPos(98 * 96, 100, 0);
        for (int cx = pad.getX() - 32 >> 4; cx <= pad.getX() + 48 >> 4; cx++) {
            for (int cz = pad.getZ() - 32 >> 4; cz <= pad.getZ() + 96 >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
            }
        }
        for (int x = -24; x <= 16; x++) {
            for (int z = -8; z <= 56; z++) {
                level.setBlock(pad.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 3);
                for (int y = 1; y <= 72; y++) {
                    level.setBlock(pad.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        return pad;
    }

    /**
     * Production coordinator + real assembled autocannon: a moving assisted
     * lock is routed to the station, the turret converges (<= 2 degrees) on the
     * predicted lead point while aiming at the lock point alone would not pass,
     * and turning assist off returns to the direct crosshair target. No client
     * code is involved.
     */
    @GameTest(template = "chair_test", batch = "cbc_mount_runtime", timeoutTicks = 320)
    public static void assistedAimLeadsMovingAutocannonTargetAndDirectAimRestoresCrosshair(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos mountPos = prepareAssistedAimArena(level).offset(8, 1, 8);
        Rig rig = placeAssembledAutocannon(h, mountPos);
        if (rig == null) {
            h.fail("could not assemble real autocannon rig for assisted lead test");
            return;
        }
        // The fixture starts empty; load the native queue so "all ammunition kept" is actually observable.
        if (!refillAutocannon(rig.auto())) {
            h.fail("could not load real autocannon breech for assisted lead test: count=" + ammoCount(rig.auto()));
            return;
        }
        TestWalkerCore core = combatCore(h, level);
        if (core == null) {
            h.fail("could not prepare combat walker core for assisted lead test");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        WalkerWeaponState weapon = access.getWeaponState();
        if (weapon == null) {
            h.fail("weapon state missing for assisted lead test");
            return;
        }
        if (!WalkerEquipmentTestSupport.install(level, core, access,
                WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER)) {
            h.fail("could not install auxiliary lock controller for assisted lead test");
            return;
        }
        CbcCannonHeadClassifier.Head head = CbcCannonHeadClassifier.classify(rig.auto());
        if (head == null || head.family() != CbcCannonHeadClassifier.Family.AUTOCANNON
                || !(head.autocannonLeadSpeed() > 1.0D)) {
            h.fail("assisted lead test needs a classified autocannon with a resolved muzzle speed: " + head);
            return;
        }
        access.setAssistAimEnabled(true);
        CbcCannonMountStationFactory factory = new CbcCannonMountStationFactory();
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(ignored -> 1L,
                context -> factory.createStations(level, List.of(mountPos), weapon));
        Vec3 pivot = rig.mount().getContraption().position();
        Vec3 startCenter = pivot.add(-14.0D, 4.0D, 0.0D);
        Vec3 pilotEye = startCenter.add(0.0D, 55.0D, 0.0D);
        Pillager target = EntityType.PILLAGER.create(level);
        if (target == null) {
            h.fail("could not create moving assist target");
            return;
        }
        target.setNoAi(true);
        target.setNoGravity(true);
        target.setSilent(true);
        target.setPos(startCenter.x, startCenter.y - target.getBbHeight() / 2.0D, startCenter.z);
        if (!level.addFreshEntity(target)) {
            h.fail("could not spawn moving assist target");
            return;
        }
        double travelPerTick = 0.6D;
        int leadTicks = 50;
        int directTicks = 55;
        Vec3 directDistraction = pivot.add(24.0D, 8.0D, -24.0D);
        Vec3 directTarget = pivot.add(-8.0D, 3.0D, 4.0D);
        int[] step = {0};
        var sequence = h.startSequence();
        sequence.thenExecuteFor(leadTicks, () -> {
            long now = level.getGameTime();
            Vec3 center = startCenter.add(0.0D, 0.0D, travelPerTick * step[0]++);
            target.setPos(center.x, center.y - target.getBbHeight() / 2.0D, center.z);
            Vec3 visibleCenter = target.getBoundingBox().getCenter();
            Vec3 look = visibleCenter.subtract(pilotEye).normalize();
            access.setPilotAimInput(pilotEye, look, null, now);
            // The direct crosshair points elsewhere on purpose: only the lock may steer the turret.
            access.setAimTarget(directDistraction, now);
            runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
        }).thenExecute(() -> {
            long now = level.getGameTime();
            AssistAimState assist = access.getAssistAimState(now);
            if (assist == null) {
                h.fail("moving target was not locked by the production assist tracker");
                return;
            }
            Vec3 lockPoint = assist.aimPoint();
            Vec3 predicted = assist.aimPointFor(head.autocannonLeadSpeed());
            Vec3 cowCenter = target.getBoundingBox().getCenter();
            double leadOffset = predicted.distanceTo(lockPoint);
            float errorPredicted = rig.control().cbw$controlledAimErrorDegrees(predicted);
            float errorLockPoint = rig.control().cbw$controlledAimErrorDegrees(lockPoint);
            float errorDirect = rig.control().cbw$controlledAimErrorDegrees(directDistraction);
            if (assist.velocityPerTick().length() < 0.3D || leadOffset < 1.0D
                    || lockPoint.distanceTo(cowCenter) > 1.0E-3D) {
                h.fail("assist lock did not produce a moving, led target: velocity=" + assist.velocityPerTick()
                        + " leadOffset=" + leadOffset + " lockError=" + lockPoint.distanceTo(cowCenter));
                return;
            }
            if (errorPredicted > 2.0F) {
                h.fail("assisted autocannon did not converge to the predicted aim point: error=" + errorPredicted
                        + " lockError=" + errorLockPoint + " predicted=" + predicted + " lock=" + lockPoint);
                return;
            }
            if (errorLockPoint <= 2.0F || errorDirect <= 2.0F) {
                h.fail("assisted lead/routing was not observable: errorLockPoint=" + errorLockPoint
                        + " errorDirect=" + errorDirect + " leadOffset=" + leadOffset);
                return;
            }
            if (!rig.mount().isRunning() || !rig.control().cbw$isFireControlTakeover()
                    || ammoCount(rig.auto()) != 5) {
                h.fail("assisted aiming without a trigger must keep takeover and all ammunition: ammo="
                        + ammoCount(rig.auto()));
                return;
            }
            // Direct fallback: assist off clears the assisted state and aims at the crosshair point again.
            access.setAssistAimEnabled(false);
            target.discard();
        }).thenExecuteFor(directTicks, () -> {
            long now = level.getGameTime();
            access.setAimTarget(directTarget, now);
            runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
        }).thenExecute(() -> {
            long now = level.getGameTime();
            float errorDirect = rig.control().cbw$controlledAimErrorDegrees(directTarget);
            if (access.getAssistAimState(now) != null) {
                h.fail("disabling assist aim did not clear the assisted lock state");
                return;
            }
            if (errorDirect > 2.0F) {
                h.fail("direct aim after assist-off did not converge back to the crosshair point: error="
                        + errorDirect);
                return;
            }
            if (!rig.mount().isRunning() || !rig.control().cbw$isFireControlTakeover()
                    || ammoCount(rig.auto()) != 5) {
                h.fail("direct aim after assisted tracking broke the live mount or consumed ammunition");
                return;
            }
            runtime.detachAll(core);
            h.succeed();
        });
    }

    /**
     * Production-style runtime driven with a real assembled autocannon and the
     * state-aware station factory. A cannonConfigRevision change alone must
     * refresh discovery; binding changes rebuild the station and clear toggle
     * latches, while a filter-only change refreshes the candidates yet keeps
     * the cached station instance and its active autonomous latch.
     */
    @GameTest(template = "chair_test", batch = "cbc_mount_runtime", timeoutTicks = 520)
    public static void cannonConfigRevisionRebuildsStationsAndKeepsLatchesOnFilterOnlyChange(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos mountPos = h.absolutePos(new BlockPos(2, 1, 2));
        Rig rig = placeAssembledAutocannon(h, mountPos);
        if (rig == null) {
            h.fail("could not assemble real autocannon rig for config revision test");
            return;
        }
        if (!refillAutocannon(rig.auto())) {
            h.fail("could not load real autocannon breech: count=" + ammoCount(rig.auto()));
            return;
        }
        TestWalkerCore core = combatCore(h, level);
        if (core == null) {
            h.fail("could not prepare combat walker core for config revision test");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        WalkerWeaponState weapon = access.getWeaponState();
        if (weapon == null) {
            h.fail("weapon state missing for config revision test");
            return;
        }
        CbcCannonMountStationFactory factory = new CbcCannonMountStationFactory();
        int[] resolutions = {0};
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(ignored -> 1L, context -> {
            resolutions[0]++;
            return factory.createStations(level, List.of(mountPos), weapon);
        });
        Vec3 pivot = rig.mount().getContraption().position();
        Vec3 target = pivot.add(-8.0D, 3.0D, 4.0D);
        String stationKey = "cbc_mount:" + mountPos.asLong();
        String nameKey = "hud.letitwalk_combat_walkers.cannon.autocannon.cast_iron";
        StationReadout followReadout = new StationReadout(stationKey, nameKey, List.of("4"),
                TriggerGroup.PRIMARY, ActivationMode.HOLD, true);
        StationReadout autoReadout = new StationReadout(stationKey, nameKey, List.of("4"),
                TriggerGroup.AUTONOMOUS_3, ActivationMode.TOGGLE, false);
        StationReadout auto2Readout = new StationReadout(stationKey, nameKey, List.of("4"),
                TriggerGroup.AUTONOMOUS_2, ActivationMode.TOGGLE, false);
        int autoBit = TriggerGroup.AUTONOMOUS_3.bit();
        var sequence = h.startSequence();
        // Phase 0: initial discovery (both revisions are seen for the first time in one refresh).
        sequence.thenExecute(() -> {
            armamentTick(runtime, level, core, access, weapon, target, 0);
            ArmamentReadout readout = access.getArmamentReadout();
            if (resolutions[0] != 1 || readout == null || readout.stations().size() != 1
                    || !followReadout.equals(readout.stations().get(0))
                    || readout.followers(TriggerGroup.PRIMARY).size() != 1
                    || !readout.followers(TriggerGroup.SECONDARY).isEmpty()
                    || weapon.cannonConfigRevision() != 0L
                    || !rig.mount().isRunning() || !rig.control().cbw$isFireControlTakeover()) {
                h.fail("initial discovery must expose the default FOLLOW_LEFT/PRIMARY/HOLD follower readout: "
                        + readout + " resolutions=" + resolutions[0]);
            }
        });
        // Unchanged revisions: no further refresh and no shots without a trigger while aligning.
        sequence.thenExecuteFor(40, () -> armamentTick(runtime, level, core, access, weapon, target, 0))
                .thenExecute(() -> {
                    if (resolutions[0] != 1 || ammoCount(rig.auto()) != 5) {
                        h.fail("unchanged revisions must not refresh mounted stations or consume ammo: resolutions="
                                + resolutions[0] + " ammo=" + ammoCount(rig.auto()));
                    }
                });
        // Phase 1: explicit legal binding AUTONOMOUS_3 rebuilds the station; TOGGLE fires while held.
        sequence.thenExecute(() -> {
                    if (!weapon.setCannonAssignment(mountPos, FireAssignment.AUTONOMOUS_3)
                            || weapon.cannonConfigRevision() != 1L) {
                        h.fail("saving AUTONOMOUS_3 must bump cannonConfigRevision to 1");
                    }
                })
                .thenExecuteFor(20, () -> armamentTick(runtime, level, core, access, weapon, target, autoBit))
                .thenExecute(() -> {
                    ArmamentReadout readout = access.getArmamentReadout();
                    if (resolutions[0] != 2 || ammoCount(rig.auto()) >= 5
                            || readout == null || readout.stations().size() != 1
                            || !autoReadout.equals(readout.stations().get(0))
                            || !readout.followers(TriggerGroup.PRIMARY).isEmpty()
                            || weapon.cannonAssignment(mountPos) != FireAssignment.AUTONOMOUS_3) {
                        h.fail("config revision must rebuild the station and let the held AUTONOMOUS_3 key fire: "
                                + readout + " resolutions=" + resolutions[0] + " ammo=" + ammoCount(rig.auto()));
                    }
                });
        // Phase 2: rebind to AUTONOMOUS_2 while only the AUTONOMOUS_3 key stays held: latches clear,
        // the freshly bound TOGGLE station must not fire.
        sequence.thenExecute(() -> {
                    if (!refillAutocannon(rig.auto())
                            || !weapon.setCannonAssignment(mountPos, FireAssignment.AUTONOMOUS_2)
                            || weapon.cannonConfigRevision() != 2L) {
                        h.fail("could not refill/reassign to AUTONOMOUS_2: ammo=" + ammoCount(rig.auto()));
                    }
                })
                .thenExecuteFor(20, () -> armamentTick(runtime, level, core, access, weapon, target, autoBit))
                .thenExecute(() -> {
                    ArmamentReadout readout = access.getArmamentReadout();
                    if (resolutions[0] != 3 || ammoCount(rig.auto()) != 5 || readout == null
                            || readout.stations().size() != 1 || !auto2Readout.equals(readout.stations().get(0))) {
                        h.fail("AUTONOMOUS_2 station must not fire while only AUTONOMOUS_3 is held: " + readout
                                + " resolutions=" + resolutions[0] + " ammo=" + ammoCount(rig.auto()));
                    }
                });
        // Phase 3: rebind back to AUTONOMOUS_3 while the key is still held: the cleared latch must not
        // be refabricated by the still-held key.
        sequence.thenExecute(() -> {
                    if (!weapon.setCannonAssignment(mountPos, FireAssignment.AUTONOMOUS_3)
                            || weapon.cannonConfigRevision() != 3L) {
                        h.fail("rebinding AUTONOMOUS_3 must bump cannonConfigRevision to 3");
                    }
                })
                .thenExecuteFor(20, () -> armamentTick(runtime, level, core, access, weapon, target, autoBit))
                .thenExecute(() -> {
                    ArmamentReadout readout = access.getArmamentReadout();
                    if (resolutions[0] != 4 || ammoCount(rig.auto()) != 5 || readout == null
                            || !autoReadout.equals(readout.stations().get(0))) {
                        h.fail("a still-held key must not toggle a freshly rebound AUTONOMOUS_3 station on: "
                                + readout + " resolutions=" + resolutions[0] + " ammo=" + ammoCount(rig.auto()));
                    }
                });
        // Phase 4: releasing the key and pressing it again toggles the autonomous station on.
        sequence.thenExecuteFor(2, () -> armamentTick(runtime, level, core, access, weapon, target, 0))
                .thenExecute(() -> {
                    if (!refillAutocannon(rig.auto())) {
                        h.fail("could not refill autocannon before the fresh-press phase");
                    }
                })
                .thenExecuteFor(20, () -> armamentTick(runtime, level, core, access, weapon, target, autoBit))
                .thenExecute(() -> {
                    if (resolutions[0] != 4 || ammoCount(rig.auto()) >= 5) {
                        h.fail("release + fresh AUTONOMOUS_3 press must toggle fire on: resolutions="
                                + resolutions[0] + " ammo=" + ammoCount(rig.auto()));
                    }
                });
        // Phase 5: a filter-only revision change refreshes the candidate list but keeps the cached
        // instance and its active latch: with the key released the latched station keeps firing.
        sequence.thenExecute(() -> {
                    if (!refillAutocannon(rig.auto())
                            || !weapon.setCannonAmmoFilter(mountPos, autocannonCartridges(1))
                            || weapon.cannonConfigRevision() != 4L
                            || weapon.cannonAmmoFilter(mountPos).getCount() != 1) {
                        h.fail("saving the cannon filter must bump cannonConfigRevision to 4");
                    }
                })
                .thenExecuteFor(20, () -> armamentTick(runtime, level, core, access, weapon, target, 0))
                .thenExecute(() -> {
                    ArmamentReadout readout = access.getArmamentReadout();
                    if (resolutions[0] != 5 || ammoCount(rig.auto()) >= 5 || readout == null
                            || readout.stations().size() != 1 || !autoReadout.equals(readout.stations().get(0))
                            || weapon.cannonAssignment(mountPos) != FireAssignment.AUTONOMOUS_3
                            || !weapon.cannonAmmoFilter(mountPos).is(autocannonCartridges(1).getItem())) {
                        h.fail("filter-only revision must refresh (resolutions=5) while keeping the cached station,"
                                + " its active latch and its binding: ammo=" + ammoCount(rig.auto())
                                + " resolutions=" + resolutions[0] + " readout=" + readout);
                        return;
                    }
                    runtime.detachAll(core);
                    h.succeed();
                });
    }

    /**
     * Proxy authority test on a real CBC autocannon mount:
     * unbound → no station, native redstone firing works;
     * bound → walker lease, aiming, exclusive control of redstone;
     * unbind → mount parks to its default pose while takeover persists and
     * native firing stays suppressed, then takeover clears and native control
     * (shaft input and redstone firing) resumes.
     */
    @GameTest(template = "chair_test", batch = "cbc_mount_turret", timeoutTicks = 500)
    public static void mountProxyGatesWalkerControlAndParksBeforeNativeReturns(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos mountPos = h.absolutePos(new BlockPos(2, 1, 2));
        Rig rig = placeAssembledAutocannon(h, mountPos);
        if (rig == null) {
            h.fail("real CBC autocannon rig failed to assemble for proxy test");
            return;
        }
        TestWalkerCore core = combatCore(h, level);
        if (core == null) {
            h.fail("combat walker core setup failed for proxy test");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        WalkerWeaponState weapon = access.getOrCreateWeaponState();
        BlockPos proxyPos = mountPos.above();
        level.setBlock(proxyPos, ModRegistry.CBC_MOUNT_PROXY.get().defaultBlockState(), 3);
        if (!(level.getBlockEntity(proxyPos) instanceof CbcMountProxyBlockEntity proxy)) {
            h.fail("CBC mount proxy block entity missing at " + proxyPos);
            return;
        }
        CbcCannonMountStationFactory factory = new CbcCannonMountStationFactory();
        // 1. Unbound proxy/mount: no station, no takeover, CBC's native redstone firing works.
        if (!factory.createBoundStations(level, List.of(proxyPos), weapon).isEmpty()
                || rig.control().cbw$isFireControlTakeover()) {
            h.fail("unbound mount must not produce a station or takeover");
            return;
        }
        ItemStack ammo = autocannonCartridges(5);
        ItemStack remainder = rig.auto().insertItemIntoCannon(ammo, false);
        if (!remainder.isEmpty() || ammoCount(rig.auto()) != 5) {
            h.fail("could not load real autocannon breech for proxy test: remainder=" + remainder
                    + " count=" + ammoCount(rig.auto()));
            return;
        }
        nativeRedstoneProbe(rig);
        int afterNativeShot = ammoCount(rig.auto());
        if (afterNativeShot >= 5) {
            h.fail("unbound mount did not keep native redstone firing: ammo=" + afterNativeShot);
            return;
        }
        // 2. Auto-bind beside a single free mount; a second adjacent proxy cannot steal it.
        if (!proxy.autoBindOnPlacement() || !proxy.isBoundTo(mountPos)) {
            h.fail("proxy did not auto-bind to the single adjacent free mount");
            return;
        }
        BlockPos otherPos = mountPos.relative(Direction.EAST);
        level.setBlock(otherPos, ModRegistry.CBC_MOUNT_PROXY.get().defaultBlockState(), 3);
        if (level.getBlockEntity(otherPos) instanceof CbcMountProxyBlockEntity other) {
            if (other.autoBindOnPlacement() || other.bindTo(mountPos) || other.isBoundTo(mountPos)) {
                h.fail("second proxy bound to a mount already owned by another proxy");
                return;
            }
        }
        // 3. Bound: station acquires the proxy lease, takes over and follows the aim target.
        long[] revision = {1L};
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(ignored -> revision[0],
                context -> factory.createBoundStations(level, List.of(proxyPos), weapon));
        if (factory.createBoundStations(level, List.of(proxyPos), weapon).size() != 1) {
            h.fail("bound proxy did not produce exactly one station");
            return;
        }
        Vec3 pivot = rig.mount().getContraption().position();
        Vec3 target = pivot.add(-8.0D, 3.0D, 4.0D);
        for (int i = 0; i < 40; i++) {
            armamentTick(runtime, level, core, access, weapon, target, 0);
            rig.mount().tick();
        }
        if (!rig.control().cbw$isFireControlTakeover() || !proxy.isLeaseActive()
                || rig.control().cbw$controlledAimErrorDegrees(target) > 2.0F) {
            h.fail("bound mount did not enter walker control and track the target: takeover="
                    + rig.control().cbw$isFireControlTakeover() + " leased=" + proxy.isLeaseActive()
                    + " error=" + rig.control().cbw$controlledAimErrorDegrees(target));
            return;
        }
        // 4. While leased, external redstone cannot fire or disassemble the mount.
        nativeRedstoneProbe(rig);
        if (!rig.mount().isRunning() || !rig.control().cbw$isFireControlTakeover()
                || ammoCount(rig.auto()) != afterNativeShot) {
            h.fail("external redstone escaped proxy control: running=" + rig.mount().isRunning()
                    + " takeover=" + rig.control().cbw$isFireControlTakeover()
                    + " ammo=" + ammoCount(rig.auto()));
            return;
        }
        // 5. Unbind: binding and lease drop at once, but takeover persists while the barrel parks.
        if (!proxy.unbind() || proxy.boundMountPos() != null || proxy.isLeaseActive()) {
            h.fail("unbind did not clear the binding and lease");
            return;
        }
        revision[0]++;
        if (!factory.createBoundStations(level, List.of(proxyPos), weapon).isEmpty()) {
            h.fail("unbound proxy still produced a station");
            return;
        }
        if (!rig.control().cbw$isFireControlTakeover()) {
            h.fail("unbind cleared takeover immediately instead of returning to the default pose first");
            return;
        }
        armamentTick(runtime, level, core, access, weapon, target, 0);
        rig.mount().tick();
        if (!rig.control().cbw$isFireControlTakeover()) {
            h.fail("parking finished in a single tick from a non-default pose");
            return;
        }
        nativeRedstoneProbe(rig);
        if (ammoCount(rig.auto()) != afterNativeShot) {
            h.fail("native firing escaped while the mount was still parking");
            return;
        }
        int parkTicks = 0;
        while (rig.control().cbw$isFireControlTakeover() && parkTicks < 160) {
            armamentTick(runtime, level, core, access, weapon, target, 0);
            rig.mount().tick();
            parkTicks++;
        }
        if (rig.control().cbw$isFireControlTakeover() || !rig.control().cbw$isAtDefaultPose()) {
            h.fail("park release did not finish at the default pose: takeover="
                    + rig.control().cbw$isFireControlTakeover() + " atDefault="
                    + rig.control().cbw$isAtDefaultPose() + " ticks=" + parkTicks);
            return;
        }
        // 6. Native control is fully back: shaft input is visible and redstone fires again.
        rig.mount().getYawInterface().setSpeed(32.0F);
        if (rig.mount().getYawInterface().getSpeed() == 0.0F) {
            h.fail("native shaft input stayed suppressed after park release");
            return;
        }
        rig.mount().getPitchInterface().setSpeed(0.0F);
        nativeRedstoneProbe(rig);
        if (ammoCount(rig.auto()) >= afterNativeShot) {
            h.fail("native redstone firing did not resume after park release: ammo=" + ammoCount(rig.auto()));
            return;
        }
        h.succeed();
    }

    private static int ammoCount(MountedAutocannonContraption auto) {
        return auto.presentBlockEntities.get(auto.getStartPos()) instanceof AbstractAutocannonBreechBlockEntity breech
                ? breech.getInputBuffer().size() : -1;
    }

    /**
     * Native redstone firing probe: power the firing input while keeping the
     * assembly input unchanged, then tick the mount and its contraption entity
     * so CBC's own autocannon tick fires. Never powers the assembly input off,
     * which would disassemble the rig instead.
     */
    private static void nativeRedstoneProbe(Rig rig) {
        rig.mount().onRedstoneUpdate(true, true, true, false, 15);
        for (int i = 0; i < 8; i++) {
            rig.mount().tick();
            if (rig.mount().getContraption() != null && rig.mount().getContraption().isAlive()) {
                rig.mount().getContraption().tick();
            }
        }
    }
}
