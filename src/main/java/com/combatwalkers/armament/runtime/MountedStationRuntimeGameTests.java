package com.combatwalkers.armament.runtime;

import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStationFactory;
import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.WalkerWeaponState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlock;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBarrelBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AbstractAutocannonBreechBlockEntity;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AutocannonBreechBlock;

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
    private static final double EXPECTED_CPU = 1.2D;
    private static final double EXPECTED_PG = 1.4D;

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

    private static int ammoCount(MountedAutocannonContraption auto) {
        return auto.presentBlockEntities.get(auto.getStartPos()) instanceof AbstractAutocannonBreechBlockEntity breech
                ? breech.getInputBuffer().size() : -1;
    }
}
