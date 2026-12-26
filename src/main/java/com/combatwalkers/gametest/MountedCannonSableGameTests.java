package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.WalkerWeaponSystem;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.demo.DemoWalkers;
import dev.letitwalk.walker.WalkerAssembler;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlock;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBarrelBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AutocannonBreechBlock;

import java.util.Locale;

/**
 * Uses a real assembled Sable walker hull and a real native CBC mount to check
 * world-to-plot crosshair conversion plus lifecycle-hook-only resource updates.
 * The aim loop steps the mount synchronously so Let It Walk's deferred hull
 * rescan cannot relocate the freshly test-installed rig between ticks; ordinary
 * multi-tick persistence is covered separately by MountedStationRuntimeGameTests.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MountedCannonSableGameTests {
    private static final double EPS = 1.0E-6D;
    private static final double EXPECTED_CPU = 1.2D;
    private static final double EXPECTED_PG = 1.4D;

    private MountedCannonSableGameTests() {
    }

    @GameTest(template = "walker_arena", timeoutTicks = 400, batch = "cbc_sable_walker")
    public static void sableHullTracksWorldCrosshairAndSettlesLoadOnLifecycleEvents(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 96);
        BlockPos placedCore = DemoWalkers.place(level, pad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        Component assembled = WalkerAssembler.assemble(level, placedCore);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for CBC mounted turret test failed: " + assembled);
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel hull = findWalker(h, pad);
            WalkerCoreBlockEntity core = hull == null ? null : coreAt(level, hull);
            if (hull == null || core == null || !(core instanceof CombatWalkerAccess access)) {
                h.fail("assembled Sable walker/core missing for CBC mounted turret test");
                return;
            }
            BlockPos mountPos = findRigOrigin(level, hull, core.getBlockPos());
            if (mountPos == null) {
                h.fail("no free five-block cannon rig volume in hull plot around " + core.getBlockPos());
                return;
            }
            if (!placeNativeAutocannon(level, mountPos)
                    || !(level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount)
                    || !(mount instanceof CbcFireControlMount control)) {
                h.fail("could not place native CBC rig in Sable hull at " + mountPos);
                return;
            }
            mount.onRedstoneUpdate(true, false, false, false, 0);
            if (!mount.isRunning() || mount.getContraption() == null) {
                h.fail("native CBC assembly failed inside Sable hull: "
                        + (mount.getLastAssemblyException() == null ? "no exception"
                        : mount.getLastAssemblyException().component.getString()));
                return;
            }
            if (CbcCannonMountRegistry.snapshot(level).entries().stream().noneMatch(entry ->
                    entry.mountPos().equals(mountPos) && entry.subLevelId().equals(hull.getUniqueId()))) {
                h.fail("CBC assembly lifecycle did not register the hull-owned mount: "
                        + CbcCannonMountRegistry.snapshot(level));
                return;
            }
            if (!access.isCombatWalker() && !access.convertToCombatWalker()) {
                h.fail("could not convert assembled walker to combat walker");
                return;
            }
            if (access.getOrCreateWeaponState() == null) {
                h.fail("weapon state missing for Sable mounted turret test");
                return;
            }
            access.setFireControlArmed(true);
            if (!WalkerWeaponSystem.walkerSubLevels(core, level).contains(hull)
                    || !Sable.HELPER.getContaining(level, mountPos).equals(hull)
                    || !Sable.HELPER.getContaining(mount.getContraption()).equals(hull)) {
                h.fail("CBC mount/contraption is not owned by the walker hull sub-level");
                return;
            }
            // Production coordinator and registry: no injected discovery or scan.
            Vec3 targetA = stepAim(level, core, access, mount, control, new Vec3(20.0D, 6.0D, 6.0D), 80);
            float errorA = control.cbw$controlledAimErrorDegrees(targetA);
            if (errorA > 2.0F) {
                h.fail("Sable-mounted CBC turret did not follow world-space pilot crosshair A: error="
                        + errorA + " hullOrientation=" + hull.logicalPose().orientation());
                return;
            }
            Vec3 targetB = stepAim(level, core, access, mount, control, new Vec3(6.0D, 9.0D, 20.0D), 60);
            float errorB = control.cbw$controlledAimErrorDegrees(targetB);
            if (errorB > 2.0F) {
                h.fail("Sable-mounted CBC turret did not retarget to world-space crosshair B: error="
                        + errorB + " hullOrientation=" + hull.logicalPose().orientation());
                return;
            }
            assertTakenOverAndLoaded(h, mount, access, "world-space tracking");
            access.setFireControlArmed(false);
            access.clearAimTarget();
            long before = CbcCannonMountRegistry.revision(level);
            mount.disassemble();
            if (mount.isRunning() || CbcCannonMountRegistry.revision(level) == before
                    || CbcCannonMountRegistry.snapshot(level).entries().stream()
                    .anyMatch(entry -> entry.subLevelId().equals(hull.getUniqueId()))) {
                h.fail("native disassembly lifecycle did not remove the active registry entry");
                return;
            }
            ArmamentCoordinator.tick(core);
            CombatWalkerState state = access.getCombatWalkerState();
            if (control.cbw$isFireControlTakeover() || state == null
                    || state.cpu() > EPS || state.powerGrid() > EPS) {
                h.fail("disassembly event did not settle CPU/PG and takeover to zero: takeover="
                        + control.cbw$isFireControlTakeover() + " cpu="
                        + (state == null ? "null" : state.cpu()) + " pg="
                        + (state == null ? "null" : state.powerGrid()));
                return;
            }
            // Reassembly is another lifecycle event; no periodic scanner is
            // involved in restoring this station and its reservation.
            mount.onRedstoneUpdate(true, false, false, false, 0);
            if (!mount.isRunning()) {
                h.fail("native cannon rig did not reassemble after disassembly event");
                return;
            }
            ArmamentCoordinator.tick(core);
            assertTakenOverAndLoaded(h, mount, access, "reassembly event");
            // Breaking the mount runs native remove() -> disassemble().
            if (!level.removeBlock(mount.getBlockPos(), false)) {
                h.fail("could not remove native mount block for lifecycle test");
                return;
            }
            ArmamentCoordinator.tick(core);
            if (state.cpu() > EPS || state.powerGrid() > EPS) {
                h.fail("mount removal event did not release CPU/PG reservation: cpu="
                        + state.cpu() + " pg=" + state.powerGrid());
                return;
            }
            h.succeed();
        });
    }

    private static Vec3 stepAim(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                                CannonMountBlockEntity mount, CbcFireControlMount control,
                                Vec3 worldDirection, int ticks) {
        Vec3 target = mountWorldPivot(mount).add(worldDirection);
        for (int i = 0; i < ticks; i++) {
            target = mountWorldPivot(mount).add(worldDirection);
            access.setAimTarget(target, level.getGameTime());
            ArmamentCoordinator.tick(core);
            if (!control.cbw$isFireControlTakeover() || !mount.isRunning()) {
                throw new IllegalStateException("lost Sable-mounted turret takeover while aiming");
            }
            mount.tick();
        }
        return target;
    }

    private static void assertTakenOverAndLoaded(GameTestHelper h, CannonMountBlockEntity mount,
                                                 CombatWalkerAccess access, String phase) {
        if (!(mount instanceof CbcFireControlMount control)) {
            h.fail("CBC mount bridge missing during " + phase);
            return;
        }
        CombatWalkerState state = access.getCombatWalkerState();
        if (!mount.isRunning() || !control.cbw$isFireControlTakeover() || state == null
                || Math.abs(state.cpu() - EXPECTED_CPU) > EPS
                || Math.abs(state.powerGrid() - EXPECTED_PG) > EPS) {
            h.fail("event-driven turret registration/load mismatch during " + phase
                    + ": running=" + mount.isRunning() + " takeover=" + control.cbw$isFireControlTakeover()
                    + " cpu=" + (state == null ? "null" : state.cpu())
                    + " pg=" + (state == null ? "null" : state.powerGrid())
                    + " registry=" + CbcCannonMountRegistry.snapshot(h.getLevel()));
        }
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
        forceChunks(level, pad, true);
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

    private static void forceChunks(ServerLevel level, BlockPos pad, boolean force) {
        for (int cx = pad.getX() - 40 >> 4; cx <= pad.getX() + 40 >> 4; cx++) {
            for (int cz = pad.getZ() - 40 >> 4; cz <= pad.getZ() + 130 >> 4; cz++) {
                level.setChunkForced(cx, cz, force);
            }
        }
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
