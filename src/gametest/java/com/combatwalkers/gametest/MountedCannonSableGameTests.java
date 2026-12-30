package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonHeadClassifier;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyBlockEntity;
import com.combatwalkers.armament.contract.ArmamentReadout;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.station.ArmamentStations;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.WalkerWeaponSystem;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.firecontrol.model.AssistAimState;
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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlock;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBarrelBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AutocannonBreechBlock;

import java.util.Locale;
import java.util.List;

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
    private static final double EXPECTED_CPU = 1.3D;
    private static final double EXPECTED_PG = 1.6D;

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
            WalkerWeaponState weapon = access.getOrCreateWeaponState();
            if (weapon == null) {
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
            // Unbound: the mount is invisible to the walker and never taken over.
            ArmamentCoordinator.tick(core);
            if (control.cbw$isFireControlTakeover()
                    || !ArmamentStations.listCannonMounts(level, core, weapon).isEmpty()) {
                h.fail("unbound CBC mount was discovered or taken over by the walker");
                return;
            }
            if (!placeBoundMountProxy(level, mountPos)) {
                h.fail("could not place and bind the CBC mount proxy beside " + mountPos);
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
            ItemStack savedFilter = new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "autocannon_cartridge")));
            if (!weapon.setCannonAssignment(mountPos, FireAssignment.AUTONOMOUS_3)
                    || !weapon.setCannonAmmoFilter(mountPos, savedFilter)
                    || weapon.cannonEntry(mountPos) == null) {
                h.fail("could not configure cannon mount for disassembly clean-up test");
                return;
            }
            long before = CbcCannonMountRegistry.revision(level);
            mount.disassemble();
            CompoundTag afterDisassembleTag = new CompoundTag();
            core.write(afterDisassembleTag, level.registryAccess(), false);
            if (weapon.cannonEntry(mountPos) != null
                    || afterDisassembleTag.getCompound("cbwWeaponState")
                    .getList("Cannons", Tag.TAG_COMPOUND).size() != 0) {
                h.fail("disassembling cannon did not drop its saved mount configuration: entry="
                        + weapon.cannonEntry(mountPos));
                return;
            }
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
            if (!weapon.setCannonAmmoFilter(mountPos, savedFilter)
                    || !weapon.setCannonAssignment(mountPos, FireAssignment.AUTONOMOUS_3)) {
                h.fail("could not configure reassembled cannon for block-removal clean-up test");
                return;
            }
            // Breaking the mount runs native remove() -> disassemble().
            if (!level.removeBlock(mount.getBlockPos(), false)) {
                h.fail("could not remove native mount block for lifecycle test");
                return;
            }
            CompoundTag afterRemovalTag = new CompoundTag();
            core.write(afterRemovalTag, level.registryAccess(), false);
            ListTag remainingCannons = afterRemovalTag.getCompound("cbwWeaponState")
                    .getList("Cannons", Tag.TAG_COMPOUND);
            if (weapon.cannonEntry(mountPos) != null
                    || !remainingCannons.isEmpty()
                    || weapon.cannonAmmoFilter(mountPos).getCount() != 0) {
                h.fail("removing cannon mount block did not drop its saved filters: entry="
                        + weapon.cannonEntry(mountPos) + " cannons=" + remainingCannons);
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

    /**
     * S2: real Sable hull, real CBC autocannon, production coordinator. The
     * catalog lists the hull-owned mount with its real classification and
     * effective configuration, and an assisted lock resolved by the production
     * tracker steers the turret to the world-space locked target even though a
     * different direct crosshair point is present. Turning assist off returns
     * the same turret to the direct crosshair. No client code is involved.
     */
    @GameTest(template = "walker_arena", timeoutTicks = 500, batch = "cbc_sable_walker")
    public static void sableHullAssistedLockSteersTurretToWorldLockPoint(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 97);
        BlockPos placedCore = DemoWalkers.place(level, pad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        Component assembled = WalkerAssembler.assemble(level, placedCore);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly for CBC Sable assist test failed: " + assembled);
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel hull = findWalker(h, pad);
            WalkerCoreBlockEntity core = hull == null ? null : coreAt(level, hull);
            if (hull == null || core == null || !(core instanceof CombatWalkerAccess access)) {
                h.fail("assembled Sable walker/core missing for CBC Sable assist test");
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
            if (!mount.isRunning() || mount.getContraption() == null
                    || !(mount.getContraption().getContraption() instanceof MountedAutocannonContraption auto)) {
                h.fail("native CBC assembly failed inside Sable hull: "
                        + (mount.getLastAssemblyException() == null ? "no exception"
                        : mount.getLastAssemblyException().component.getString()));
                return;
            }
            if (!access.isCombatWalker() && !access.convertToCombatWalker()) {
                h.fail("could not convert assembled walker to combat walker");
                return;
            }
            WalkerWeaponState weapon = access.getOrCreateWeaponState();
            if (weapon == null) {
                h.fail("weapon state missing for Sable assist test");
                return;
            }
            if (!WalkerWeaponSystem.walkerSubLevels(core, level).contains(hull)) {
                h.fail("walker sub-level list does not contain the assembled hull");
                return;
            }
            if (!placeBoundMountProxy(level, mountPos)) {
                h.fail("could not place and bind the CBC mount proxy beside " + mountPos);
                return;
            }
            // Catalog: event-fed registry filtered to the walker's hull, real classification and defaults.
            List<CannonMountInfo> mounts = ArmamentStations.listCannonMounts(level, core, weapon);
            if (mounts.size() != 1) {
                h.fail("cannon catalog must list exactly the hull-owned assembled mount: " + mounts);
                return;
            }
            CannonMountInfo info = mounts.get(0);
            if (!info.mountPos().equals(mountPos) || info.family() != CannonMountInfo.Family.AUTOCANNON
                    || !ResourceLocation.fromNamespaceAndPath("createbigcannons", "cast_iron")
                    .equals(info.materialId())
                    || info.barrelCount() != 2 || info.displayLength() != 4
                    || info.chamberCount() != 0 || info.muzzleCount() != 0
                    || info.breechCount() != 1 || info.recoilSpringCount() != 1
                    || info.breechKind() != CannonMountInfo.BreechKind.AUTOCANNON || info.autoLoadable()
                    || info.effectiveAssignment() != FireAssignment.FOLLOW_LEFT || !info.ammoFilter().isEmpty()) {
                h.fail("catalog projection mismatch for the real hull mount: " + info);
                return;
            }
            // Explicit legal binding and filter are projected; an illegal binding falls back at runtime only.
            ItemStack filter = new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("createbigcannons", "autocannon_cartridge")), 5);
            weapon.setCannonAssignment(mountPos, FireAssignment.AUTONOMOUS_3);
            weapon.setCannonAmmoFilter(mountPos, filter);
            CannonMountInfo configured = ArmamentStations.listCannonMounts(level, core, weapon).get(0);
            if (configured.effectiveAssignment() != FireAssignment.AUTONOMOUS_3
                    || configured.aimSource() != AimSource.FOLLOW_MOUSE
                    || weapon.cannonAimSource(mountPos) != null
                    || !configured.ammoFilter().is(filter.getItem()) || configured.ammoFilter().getCount() != 1) {
                h.fail("catalog must project the legal saved binding and single-item filter: " + configured);
                return;
            }
            // §14.2: held fire groups are legal on autocannons now; a save
            // without AimSource stays explicitly follow-mouse, never autonomous.
            weapon.setCannonAssignment(mountPos, FireAssignment.FIRE_GROUP_2);
            CannonMountInfo fireHeld = ArmamentStations.listCannonMounts(level, core, weapon).get(0);
            if (fireHeld.effectiveAssignment() != FireAssignment.FIRE_GROUP_2
                    || fireHeld.aimSource() != AimSource.FOLLOW_MOUSE) {
                h.fail("FIRE_GROUP_2 must be legal on an autocannon and old saves must default to follow-mouse: "
                        + fireHeld);
                return;
            }
            weapon.setCannonAimSource(mountPos, AimSource.AUTONOMOUS);
            CannonMountInfo autonomous = ArmamentStations.listCannonMounts(level, core, weapon).get(0);
            if (autonomous.aimSource() != AimSource.AUTONOMOUS
                    || autonomous.effectiveAssignment() != FireAssignment.FIRE_GROUP_2) {
                h.fail("autonomous aim source must persist next to the trigger binding: " + autonomous);
                return;
            }
            // Back to pure defaults for the production coordinator assist run.
            weapon.setCannonAssignment(mountPos, null);
            weapon.setCannonAimSource(mountPos, null);
            weapon.setCannonAmmoFilter(mountPos, ItemStack.EMPTY);
            if (!WalkerEquipmentTestSupport.installOnHull(level, hull, core, access,
                    WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER)) {
                h.fail("could not install auxiliary lock controller for Sable assist run");
                return;
            }
            access.setFireControlArmed(true);
            access.setAssistAimEnabled(true);
            CbcCannonHeadClassifier.Head head = CbcCannonHeadClassifier.classify(auto);
            if (head == null || head.family() != CbcCannonHeadClassifier.Family.AUTOCANNON
                    || !(head.autocannonLeadSpeed() > 1.0D)) {
                h.fail("real hull autocannon did not classify with a resolved lead speed: " + head);
                return;
            }
            Vec3 pivot = mountWorldPivot(mount);
            Vec3 targetCenter = pivot.add(-14.0D, 4.0D, 3.0D);
            Vec3 pilotEye = targetCenter.add(0.0D, 20.0D, 0.0D);
            Vec3 directDistraction = pivot.add(20.0D, 8.0D, -20.0D);
            Pillager target = EntityType.PILLAGER.create(level);
            if (target == null) {
                h.fail("could not create Sable assist target");
                return;
            }
            target.setNoAi(true);
            target.setNoGravity(true);
            target.setSilent(true);
            target.setPos(targetCenter.x, targetCenter.y - target.getBbHeight() / 2.0D, targetCenter.z);
            if (!level.addFreshEntity(target)) {
                h.fail("could not spawn Sable assist target");
                return;
            }
            for (int i = 0; i < 80; i++) {
                long now = level.getGameTime();
                Vec3 look = target.getBoundingBox().getCenter().subtract(pilotEye).normalize();
                access.setPilotAimInput(pilotEye, look, null, now);
                // A different direct crosshair point must be ignored while a valid assist lock exists.
                access.setAimTarget(directDistraction, now);
                ArmamentCoordinator.tick(core);
                if (access.getAssistAimState(now) == null) {
                    h.fail("production coordinator did not publish an assist lock on the Sable hull at step " + i);
                    return;
                }
                mount.tick();
            }
            long now = level.getGameTime();
            AssistAimState assist = access.getAssistAimState(now);
            Vec3 lockPoint = assist == null ? null : assist.aimPoint();
            float assistedError = control.cbw$controlledAimErrorDegrees(lockPoint == null ? targetCenter : lockPoint);
            float distractionError = control.cbw$controlledAimErrorDegrees(directDistraction);
            ArmamentReadout readout = access.getArmamentReadout();
            if (assist == null || lockPoint == null
                    || lockPoint.distanceTo(target.getBoundingBox().getCenter()) > 1.0E-3D
                    || assistedError > 2.0F || distractionError <= 2.0F
                    || readout == null || readout.followers(TriggerGroup.PRIMARY).size() != 1
                    || !readout.followers(TriggerGroup.SECONDARY).isEmpty()
                    || !mount.isRunning() || !control.cbw$isFireControlTakeover()) {
                h.fail("Sable-mounted autocannon did not follow the assist lock instead of the direct crosshair: "
                        + "assistedError=" + assistedError + " distractionError=" + distractionError
                        + " lock=" + lockPoint + " assist=" + assist + " readout=" + readout);
                return;
            }
            // Turning assist off must clear the lock and return the same turret to the direct crosshair.
            access.setAssistAimEnabled(false);
            target.discard();
            Vec3 directTarget = pivot.add(-8.0D, 3.0D, 4.0D);
            for (int i = 0; i < 70; i++) {
                long stepNow = level.getGameTime();
                access.setAimTarget(directTarget, stepNow);
                ArmamentCoordinator.tick(core);
                if (access.getAssistAimState(stepNow) != null) {
                    h.fail("assist state was not cleared after switching to direct aim on the Sable hull");
                    return;
                }
                if (!control.cbw$isFireControlTakeover() || !mount.isRunning()) {
                    h.fail("lost Sable-mounted turret takeover while returning to direct aim");
                    return;
                }
                mount.tick();
            }
            float directError = control.cbw$controlledAimErrorDegrees(directTarget);
            if (directError > 2.0F) {
                h.fail("Sable-mounted autocannon did not return to the direct crosshair after assist-off: error="
                        + directError);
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

    /**
     * Places a CBC mount proxy directly above the mount (the rig leaves that
     * cell free) and binds it explicitly, since setBlock skips setPlacedBy.
     */
    private static boolean placeBoundMountProxy(ServerLevel level, BlockPos mountPos) {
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
