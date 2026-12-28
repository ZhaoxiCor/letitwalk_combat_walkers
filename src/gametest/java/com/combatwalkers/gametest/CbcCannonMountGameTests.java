package com.combatwalkers.gametest;

import com.combatwalkers.armament.compat.createbigcannons.CbcCannonHeadClassifier;
import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStation;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStationFactory;
import com.combatwalkers.armament.contract.AimIntent;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.FireReason;
import com.combatwalkers.armament.contract.FireReceiptSink;
import com.combatwalkers.armament.contract.LoadRequirement;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.StationDescriptor;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationTickContext;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.runtime.LoadAdmission;
import com.combatwalkers.armament.contract.FireOutcome;
import com.combatwalkers.armament.contract.FireReceipt;
import com.combatwalkers.network.CombatWalkerFireReceiptPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.FireAssignment;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedBigCannonContraption;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBarrelBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.AutocannonBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AutocannonBreechBlock;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AbstractAutocannonBreechBlockEntity;
import rbasamoyai.createbigcannons.cannons.big_cannons.BigCannonBlock;
import rbasamoyai.createbigcannons.cannons.big_cannons.breeches.screw_breech.ScrewBreechBlock;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlock;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;

import static com.combatwalkers.ModRegistry.MOD_ID;
import java.util.List;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CbcCannonMountGameTests {
    private CbcCannonMountGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    @GameTest(template = "chair_test", batch = "cbc_mount_turret")
    public static void loadPolicyChargesByNativeCannonFamilyAndBarrelLength(GameTestHelper h) {
        var big0 = CbcCannonHeadClassifier.bigCannonLoad(0);
        var big4 = CbcCannonHeadClassifier.bigCannonLoad(4);
        var big8 = CbcCannonHeadClassifier.bigCannonLoad(8);
        var auto4 = CbcCannonHeadClassifier.autocannonLoad(4);
        if (Math.abs(big4.cpu() - 3.0D) > 1.0E-9D || Math.abs(big4.powerGrid() - 4.0D) > 1.0E-9D
                || Math.abs(big8.cpu() - 4.0D) > 1.0E-9D || !(big8.powerGrid() > big4.powerGrid())
                || Math.abs(auto4.cpu() - 1.4D) > 1.0E-9D || Math.abs(auto4.powerGrid() - 1.8D) > 1.0E-9D
                || big0.cpu() <= 0.0D || big0.powerGrid() <= 0.0D) {
            h.fail("CBC turret reservation must grow with installed barrel length and differ by cannon family");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "cbc_mount_turret")
    public static void combatLoadReservationsAreIdempotentClampedAndPersisted(GameTestHelper h) {
        CombatWalkerState state = new CombatWalkerState();
        if (!state.setLoadReservations(4.25D, 6.5D) || state.setLoadReservations(4.25D, 6.5D)
                || Math.abs(state.cpu() - 4.25D) > 1.0E-9D
                || Math.abs(state.powerGrid() - 6.5D) > 1.0E-9D) {
            h.fail("load reservation replacement must be exact and idempotent");
            return;
        }
        CombatWalkerState loaded = CombatWalkerState.load(state.save(new CompoundTag()));
        if (Math.abs(loaded.cpu() - 4.25D) > 1.0E-9D || Math.abs(loaded.powerGrid() - 6.5D) > 1.0E-9D) {
            h.fail("admitted CPU/PG reservations must survive reload");
            return;
        }
        state.setLoadReservations(1.0D, 1.0D);
        state.setLoadReservations(999.0D, -5.0D);
        if (Math.abs(state.cpu() - state.maxCpu()) > 1.0E-9D || state.powerGrid() != 0.0D) {
            h.fail("reservation input must clamp into available load capacity");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "cbc_mount_turret")
    public static void capacityAllocatorDeniesUnfitStationWithoutChargingIt(GameTestHelper h) {
        WeaponStation first = fakeStation("first", 6.0D, 4.0D);
        WeaponStation overCpu = fakeStation("over_cpu", 5.0D, 1.0D);
        WeaponStation afterDenial = fakeStation("after_denial", 2.0D, 2.0D);
        WeaponStation overPg = fakeStation("over_pg", 1.0D, 5.0D);
        var result = LoadAdmission.evaluate(List.of(first, overCpu, afterDenial, overPg), 10.0D, 10.0D);
        if (!result.isAdmitted(new StationId("first")) || result.isAdmitted(new StationId("over_cpu"))
                || !result.isAdmitted(new StationId("after_denial")) || result.isAdmitted(new StationId("over_pg"))
                || Math.abs(result.cpu() - 8.0D) > 1.0E-9D || Math.abs(result.powerGrid() - 6.0D) > 1.0E-9D) {
            h.fail("CPU/PG admission leaked capacity to a denied station: " + result);
            return;
        }
        CombatWalkerState state = new CombatWalkerState();
        state.setLoadReservations(result.cpu(), result.powerGrid());
        if (Math.abs(state.cpu() - 8.0D) > 1.0E-9D || Math.abs(state.powerGrid() - 6.0D) > 1.0E-9D) {
            h.fail("only admitted reservations may be written into walker load state");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "cbc_mount_turret")
    public static void nativeCannonMountTakeoverIsRuntimeOnlyAndIgnoresLegacySavedMarker(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 2, 2));
        BlockState state = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("createbigcannons", "cannon_mount")).defaultBlockState();
        h.getLevel().setBlockAndUpdate(pos, state);
        BlockEntity be = h.getLevel().getBlockEntity(pos);
        if (!(be instanceof CannonMountBlockEntity mount) || !(mount instanceof CbcFireControlMount control)) {
            h.fail("CBC cannon mount did not receive the fire-control takeover bridge");
            return;
        }
        if (control.cbw$isFireControlTakeover()) {
            h.fail("a new native mount must not be taken over implicitly");
            return;
        }
        control.cbw$setFireControlTakeover(true);
        if (!control.cbw$isFireControlTakeover() || control.cbw$fireAuthorizedShot()) {
            h.fail("takeover must latch without an assembled cannon and never claim a shot was possible");
            return;
        }
        // A controlled, unassembled mount must ignore redstone assembly input.
        mount.onRedstoneUpdate(true, false, true, false, 15);
        if (mount.isRunning()) {
            h.fail("redstone must not assemble a taken-over mount");
            return;
        }
        CompoundTag saved = mount.saveWithFullMetadata(h.getLevel().registryAccess());
        if (saved.contains("CombatWalkersFireControl")) {
            h.fail("takeover is a runtime lease and must never be written to saved block-entity data");
            return;
        }
        // Old builds wrote this boolean. Loading such a save with no station
        // tick must leave the mount free for native control.
        CompoundTag legacy = saved.copy();
        legacy.putBoolean("CombatWalkersFireControl", true);
        mount.loadWithComponents(legacy, h.getLevel().registryAccess());
        if (control.cbw$isFireControlTakeover() || control.cbw$fireAuthorizedShot()) {
            h.fail("legacy saved takeover marker must be ignored on load");
            return;
        }
        control.cbw$setFireControlTakeover(true);
        control.cbw$setFireControlTakeover(false);
        if (control.cbw$isFireControlTakeover()
                || mount.saveWithFullMetadata(h.getLevel().registryAccess()).getBoolean("CombatWalkersFireControl")) {
            h.fail("detaching the station must release takeover");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "cbc_mount_turret")
    public static void nativeAutocannonAssemblesAndClassifiesFromRealContraption(GameTestHelper h) {
        var level = h.getLevel();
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
        // Muzzle -> breech, all pointing along the firing axis.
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
        if (!(level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount)) {
            h.fail("mount block entity missing");
            return;
        }
        mount.onRedstoneUpdate(true, false, false, false, 0);
        if (!mount.isRunning() || mount.getContraption() == null
                || !(mount.getContraption().getContraption() instanceof MountedAutocannonContraption auto)) {
            h.fail("native autocannon assembly failed: "
                    + mount.getLastAssemblyException().component.getString());
            return;
        }
        var head = CbcCannonHeadClassifier.classify(auto);
        if (head == null || head.family() != CbcCannonHeadClassifier.Family.AUTOCANNON
                || head.barrelLength() != 2 || head.displayLength() != 4
                || head.autocannonBarrelTravelled() != 3
                || Math.abs(head.load().cpu() - 1.3D) > 1.0E-9D
                || Math.abs(head.load().powerGrid() - 1.6D) > 1.0E-9D
                || head.mode() != ActivationMode.HOLD || head.barrelCount() != 2
                || !ResourceLocation.fromNamespaceAndPath("createbigcannons", "cast_iron").equals(head.materialId())
                || head.chamberCount() != 0 || head.muzzleCount() != 0 || head.breechCount() != 1
                || head.recoilSpringCount() != 1
                || head.breechKind() != CannonMountInfo.BreechKind.AUTOCANNON || head.autoLoadable()
                || Math.abs(head.autocannonLeadSpeed() - 9.0D) > 1.0E-4D) {
            h.fail("assembled autocannon classification mismatch: " + head);
            return;
        }
        var resolved = new CbcCannonMountStationFactory().createStations(level, List.of(mountPos));
        if (resolved.size() != 1 || !(resolved.get(0) instanceof CbcCannonMountStation mountedStation)
                || mountedStation.descriptor().triggerGroup() != TriggerGroup.PRIMARY
                || mountedStation.descriptor().activationMode() != ActivationMode.HOLD
                || !mountedStation.descriptor().supportsAimAssist()
                || !mountedStation.descriptor().usesAmmunition()
                || mountedStation.assignment() != FireAssignment.FOLLOW_LEFT
                || Math.abs(mountedStation.loadRequirement().cpu() - 1.3D) > 1.0E-9D
                || Math.abs(mountedStation.loadRequirement().powerGrid() - 1.6D) > 1.0E-9D) {
            h.fail("CBC mount factory did not publish the real contraption as one reserving HOLD station");
            return;
        }
        StationReadout expectedReadout = new StationReadout("cbc_mount:" + mountPos.asLong(),
                "hud.letitwalk_combat_walkers.cannon.autocannon.cast_iron", List.of("4"),
                TriggerGroup.PRIMARY, ActivationMode.HOLD, true);
        if (!expectedReadout.equals(mountedStation.readout())
                || !expectedReadout.equals(mountedStation.readout())) {
            h.fail("autocannon station readout must be a stable cast-iron name key: "
                    + mountedStation.readout());
            return;
        }
        ItemStack ammo = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath("createbigcannons", "machine_gun_round")), 5);
        ItemStack remainder = auto.insertItemIntoCannon(ammo, false);
        IItemHandler storage = auto.getItemStorage();
        if (storage == null || !remainder.isEmpty() || ammoCount(auto) != 5) {
            h.fail("could not load real autocannon breech: remainder=" + remainder + " count="
                    + ammoCount(auto));
            return;
        }
        TestWalkerCore core = new TestWalkerCore(h.absolutePos(new BlockPos(1, 1, 1)));
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker()) {
            h.fail("could not convert mounted turret test walker");
            return;
        }
        CbcCannonMountStation station = new CbcCannonMountStation(new StationId("test_cbc_mount"),
                TriggerGroup.PRIMARY, mount, head);
        if (station.assignment() != FireAssignment.FOLLOW_LEFT
                || station.descriptor().triggerGroup() != TriggerGroup.PRIMARY
                || station.descriptor().activationMode() != ActivationMode.HOLD
                || !station.descriptor().supportsAimAssist()) {
            h.fail("legacy station constructor must resolve a legal follow-left binding with aim assist: "
                    + station.descriptor());
            return;
        }
        CbcFireControlMount control = (CbcFireControlMount) mount;
        // Off-axis and elevated relative to the initial west-facing barrel,
        // so success requires real powered yaw and pitch rather than firing
        // along the assembly's starting direction.
        Vec3 target = mount.getContraption().position().add(-8.0D, 3.0D, 4.0D);
        RecordingReceipts receipts = new RecordingReceipts();
        StationTickContext context = new StationTickContext(level, core, access, level.getGameTime(),
                new AimIntent.Direct(target), null, receipts);
        TriggerIntent denied = new TriggerIntent(TriggerGroup.PRIMARY, true, true, false, true, false);
        TriggerIntent authorized = new TriggerIntent(TriggerGroup.PRIMARY, true, true, false, true, true);
        h.startSequence().thenExecuteFor(6, () -> station.tick(context, denied)).thenExecute(() -> {
            if (!control.cbw$isFireControlTakeover() || ammoCount(auto) != 5) {
                h.fail("unauthorized mounted turret fired or failed to take exclusive control");
                return;
            }
        }).thenExecuteFor(35, () -> station.tick(context, authorized)).thenExecute(() -> {
            int remaining = ammoCount(auto);
            float error = control.cbw$controlledAimErrorDegrees(target);
            if (!control.cbw$isFireControlTakeover() || !mount.isRunning() || remaining >= 5 || error > 2.0F) {
                h.fail("powered autocannon did not aim and consume native ammunition: remaining=" + remaining
                        + " error=" + error + " running=" + mount.isRunning());
                return;
            }
            if (receipts.confirmed != 5 - remaining || receipts.confirmed <= 0
                    || receipts.rejected != 0) {
                h.fail("native autocannon receipts must confirm exactly the actually spawned rounds: consumed="
                        + (5 - remaining) + " confirmed=" + receipts.confirmed
                        + " unconfirmed=" + receipts.submittedUnconfirmed + " rejected=" + receipts.rejected);
                return;
            }
            List<FireReceipt> wire = List.of(
                    new FireReceipt("cbc_mount:1", 55L, 1L, 100L,
                            FireOutcome.CONFIRMED, FireReason.NONE, 2, 2L),
                    new FireReceipt("cbc_mount:1", 55L, 2L, 104L,
                            FireOutcome.SUBMITTED_UNCONFIRMED, FireReason.NONE, 0, 2L),
                    new FireReceipt("hand_left", 56L, 1L, 105L,
                            FireOutcome.NOT_DISCHARGED, FireReason.PROJECTILE_NOT_SPAWNED, 0, 0L));
            CombatWalkerFireReceiptPayload original = new CombatWalkerFireReceiptPayload(77L, wire);
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            CombatWalkerFireReceiptPayload.STREAM_CODEC.encode(buffer, original);
            CombatWalkerFireReceiptPayload decoded = CombatWalkerFireReceiptPayload.STREAM_CODEC.decode(buffer);
            if (!original.equals(decoded) || buffer.readableBytes() != 0) {
                h.fail("fire-receipt wire codec did not preserve outcomes: original=" + original
                        + " decoded=" + decoded);
                return;
            }
            // Controlled redstone cannot disassemble the live gun or drive firing.
            mount.onRedstoneUpdate(false, true, true, false, 15);
            if (!mount.isRunning() || !control.cbw$isFireControlTakeover()) {
                h.fail("redstone interfered with a controlled assembled cannon");
                return;
            }
            station.onDetached(core);
            if (control.cbw$isFireControlTakeover()) {
                h.fail("detaching live turret did not release takeover");
                return;
            }
            h.succeed();
        });
    }

    /**
     * CBC's fireShot counts every IAutocannonBlockEntity after the breech as a
     * barrelTravelled section, so a recoil spring next to the breech is one of
     * the sections used by the muzzle-speed formula. A bronze autocannon with
     * two barrel blocks and one recoil spring therefore fires at
     * 3.0 + 3 * 1.5 = 7.5 blocks/tick, not at the 6.0 a plain barrel count
     * would produce. Display names keep the plain barrel-block count; CPU/PG
     * load is charged per CBC section like the muzzle speed: 1.0 + 0.1 * 3 =
     * 1.3 CPU and 1.0 + 0.2 * 3 = 1.6 PG.
     */
    @GameTest(template = "chair_test", batch = "cbc_cannon_headers")
    public static void autocannonMuzzleSpeedCountsRecoilSpringAsCbcBarrelSection(GameTestHelper h) {
        CannonMountBlockEntity mount = placeAutocannonRig(h, "bronze", 3, true);
        if (mount == null) {
            h.fail("bronze autocannon mount block entity missing");
            return;
        }
        mount.onRedstoneUpdate(true, false, false, false, 0);
        if (!mount.isRunning() || mount.getContraption() == null
                || !(mount.getContraption().getContraption() instanceof MountedAutocannonContraption auto)) {
            h.fail("bronze autocannon assembly failed: "
                    + (mount.getLastAssemblyException() == null ? "no exception"
                    : mount.getLastAssemblyException().component.getString()));
            return;
        }
        var head = CbcCannonHeadClassifier.classify(auto);
        if (head == null || head.family() != CbcCannonHeadClassifier.Family.AUTOCANNON
                || !cbc("bronze").equals(head.materialId())
                || head.barrelLength() != 2 || head.barrelCount() != 2
                || head.recoilSpringCount() != 1 || head.breechCount() != 1 || head.displayLength() != 4
                || head.autocannonBarrelTravelled() != 3
                || Math.abs(head.autocannonLeadSpeed() - 7.5D) > 1.0E-4D
                || Math.abs(head.load().cpu() - 1.3D) > 1.0E-9D
                || Math.abs(head.load().powerGrid() - 1.6D) > 1.0E-9D) {
            h.fail("bronze autocannon with recoil spring must count three CBC barrel sections: " + head);
            return;
        }
        if (Math.abs(CbcCannonHeadClassifier.autocannonLeadSpeed(head.autocannonBarrelTravelled(),
                3.0F, 1.5F, 3) - 7.5D) > 1.0E-9D) {
            h.fail("CBC lead speed formula disagrees with the counted recoil-spring section");
            return;
        }
        h.succeed();
    }

    /**
     * Control for the spring-counting case: without a recoil spring only the
     * two actual barrel blocks are traversed, so bronze stays at 3.0 + 2 * 1.5
     * = 6.0 blocks/tick, the factual counts/display length shrink by one and
     * the load stays at 2 sections: CPU 1.2 / PG 1.4.
     */
    @GameTest(template = "chair_test", batch = "cbc_cannon_headers")
    public static void autocannonMuzzleSpeedWithoutRecoilSpringCountsOnlyBarrels(GameTestHelper h) {
        CannonMountBlockEntity mount = placeAutocannonRig(h, "bronze", 2, false);
        if (mount == null) {
            h.fail("bronze autocannon mount block entity missing");
            return;
        }
        mount.onRedstoneUpdate(true, false, false, false, 0);
        if (!mount.isRunning() || mount.getContraption() == null
                || !(mount.getContraption().getContraption() instanceof MountedAutocannonContraption auto)) {
            h.fail("bronze autocannon without recoil spring failed to assemble: "
                    + (mount.getLastAssemblyException() == null ? "no exception"
                    : mount.getLastAssemblyException().component.getString()));
            return;
        }
        var head = CbcCannonHeadClassifier.classify(auto);
        if (head == null || head.family() != CbcCannonHeadClassifier.Family.AUTOCANNON
                || !cbc("bronze").equals(head.materialId())
                || head.barrelLength() != 2 || head.barrelCount() != 2
                || head.recoilSpringCount() != 0 || head.breechCount() != 1 || head.displayLength() != 3
                || head.autocannonBarrelTravelled() != 2
                || Math.abs(head.autocannonLeadSpeed() - 6.0D) > 1.0E-4D
                || Math.abs(head.load().cpu() - 1.2D) > 1.0E-9D
                || Math.abs(head.load().powerGrid() - 1.4D) > 1.0E-9D) {
            h.fail("bronze autocannon without recoil spring must count two CBC barrel sections: " + head);
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "cbc_cannon_headers")
    public static void realQuickfiringBigCannonClassifiesAsAutoLoadable(GameTestHelper h) {
        verifyBigCannon(h, "cast_iron", "cast_iron_quickfiring_breech",
                CannonMountInfo.BreechKind.QUICKFIRING, true);
    }

    @GameTest(template = "chair_test", batch = "cbc_cannon_headers")
    public static void realSlidingBreechBigCannonIsClassifiedAsSlidingAndNotAutoLoadable(GameTestHelper h) {
        verifyBigCannon(h, "cast_iron", "cast_iron_sliding_breech",
                CannonMountInfo.BreechKind.SLIDING, false);
    }

    @GameTest(template = "chair_test", batch = "cbc_cannon_headers")
    public static void realScrewBreechBigCannonIsClassifiedAsScrewAndNotAutoLoadable(GameTestHelper h) {
        verifyBigCannon(h, "steel", "steel_screw_breech",
                CannonMountInfo.BreechKind.SCREW, false);
    }

    private static ResourceLocation cbc(String path) {
        return ResourceLocation.fromNamespaceAndPath("createbigcannons", path);
    }

    private static final class RecordingReceipts implements FireReceiptSink {
        int confirmed;
        int submittedUnconfirmed;
        int rejected;

        @Override
        public void confirmed(int shots) {
            confirmed += shots;
        }

        @Override
        public void submittedUnconfirmed() {
            submittedUnconfirmed++;
        }

        @Override
        public void notDischarged(FireReason reason) {
            rejected++;
        }
    }

    /**
     * Builds a standard mounted big cannon in the same footprint as the real
     * autocannon rig: two barrels and one chamber opening towards the muzzle
     * (-X) with the breech on the +X side of the anchor chamber. CBC only
     * assembles a mounted big cannon whose open tube side ends in air and
     * whose opposite side ends in a CLOSED breech, so no cannon-end block is
     * part of this live rig (muzzle count is therefore zero).
     */
    private static CannonMountBlockEntity placeBigCannonRig(GameTestHelper h, String material, String breechPath) {
        var level = h.getLevel();
        BlockPos mountPos = h.absolutePos(new BlockPos(2, 1, 2));
        Direction facing = Direction.WEST;
        var barrel = BuiltInRegistries.BLOCK.get(cbc(material + "_cannon_barrel"));
        var chamber = BuiltInRegistries.BLOCK.get(cbc(material + "_cannon_chamber"));
        var breech = BuiltInRegistries.BLOCK.get(cbc(breechPath));
        var mountBlock = BuiltInRegistries.BLOCK.get(cbc("cannon_mount"));
        level.setBlock(mountPos.offset(-2, 2, 0), barrel.defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing), 3);
        level.setBlock(mountPos.offset(-1, 2, 0), barrel.defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing), 3);
        level.setBlock(mountPos.offset(0, 2, 0), chamber.defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing), 3);
        // A screw breech's cannon-facing side is the opposite of its property
        // facing, so its state faces away from the chamber while open ends face the muzzle.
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
        return level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount ? mount : null;
    }

    /**
     * Builds a mounted autocannon with exactly {@code sectionsAfterBreech}
     * cannon sections between the breech (+1, facing WEST) and the muzzle:
     * the first section is a recoil spring when {@code withSpring} is set and
     * every remaining section is a barrel block.
     */
    private static CannonMountBlockEntity placeAutocannonRig(GameTestHelper h, String material,
                                                              int sectionsAfterBreech, boolean withSpring) {
        ServerLevel level = h.getLevel();
        BlockPos mountPos = h.absolutePos(new BlockPos(2, 1, 2));
        Direction facing = Direction.WEST;
        var barrel = BuiltInRegistries.BLOCK.get(cbc(material + "_autocannon_barrel"));
        var spring = BuiltInRegistries.BLOCK.get(cbc(material + "_autocannon_recoil_spring"));
        var breech = BuiltInRegistries.BLOCK.get(cbc(material + "_autocannon_breech"));
        var mountBlock = BuiltInRegistries.BLOCK.get(cbc("cannon_mount"));
        if (sectionsAfterBreech < 1) {
            return null;
        }
        for (int i = 0; i < sectionsAfterBreech; i++) {
            BlockPos pos = mountPos.offset(-i, 2, 0);
            boolean recoilSpring = withSpring && i == 0;
            level.setBlock(pos, (recoilSpring ? spring : barrel).defaultBlockState()
                    .setValue(BlockStateProperties.FACING, facing), 3);
        }
        level.setBlock(mountPos.offset(1, 2, 0), breech.defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing)
                .setValue(AutocannonBreechBlock.HANDLE, false), 3);
        for (int dx = -(sectionsAfterBreech - 1); dx <= 1; dx++) {
            AutocannonBlock.onPlace(level, mountPos.offset(dx, 2, 0));
        }
        level.setBlock(mountPos, mountBlock.defaultBlockState()
                .setValue(CannonMountBlock.HORIZONTAL_FACING, facing)
                .setValue(CannonMountBlock.VERTICAL_DIRECTION, Direction.DOWN), 3);
        return level.getBlockEntity(mountPos) instanceof CannonMountBlockEntity mount ? mount : null;
    }

    private static void verifyBigCannon(GameTestHelper h, String material, String breechPath,
                                        CannonMountInfo.BreechKind expectedBreechKind,
                                        boolean expectedAutoLoadable) {
        ServerLevel level = h.getLevel();
        CannonMountBlockEntity mount = placeBigCannonRig(h, material, breechPath);
        if (mount == null) {
            h.fail("big cannon mount block entity missing for " + material + "/" + breechPath);
            return;
        }
        mount.onRedstoneUpdate(true, false, false, false, 0);
        if (!mount.isRunning() || mount.getContraption() == null
                || !(mount.getContraption().getContraption() instanceof MountedBigCannonContraption big)) {
            h.fail("native big cannon assembly failed for " + material + "/" + breechPath + ": "
                    + (mount.getLastAssemblyException() == null ? "no exception"
                    : mount.getLastAssemblyException().component.getString()));
            return;
        }
        var head = CbcCannonHeadClassifier.classify(big);
        if (head == null || head.family() != CbcCannonHeadClassifier.Family.BIG_CANNON
                || head.barrelLength() != 2 || head.barrelCount() != 2 || head.displayLength() != 4
                || head.autocannonBarrelTravelled() != 0
                || !cbc(material).equals(head.materialId())
                || head.chamberCount() != 1 || head.muzzleCount() != 0 || head.breechCount() != 1
                || head.recoilSpringCount() != 0 || head.breechKind() != expectedBreechKind
                || head.autoLoadable() != expectedAutoLoadable || head.mode() != ActivationMode.PRESS
                || head.autocannonLeadSpeed() != 0.0D
                || Math.abs(head.load().cpu() - 2.5D) > 1.0E-9D
                || Math.abs(head.load().powerGrid() - 3.0D) > 1.0E-9D) {
            h.fail("assembled big cannon classification mismatch for " + material + "/" + breechPath
                    + ": " + head);
            return;
        }
        var resolved = new CbcCannonMountStationFactory().createStations(level, List.of(mount.getBlockPos()));
        if (resolved.size() != 1 || !(resolved.get(0) instanceof CbcCannonMountStation station)
                || station.assignment() != FireAssignment.FOLLOW_LEFT
                || station.descriptor().triggerGroup() != TriggerGroup.PRIMARY
                || station.descriptor().activationMode() != ActivationMode.HOLD
                || !station.descriptor().supportsAimAssist()
                || !new StationReadout("cbc_mount:" + mount.getBlockPos().asLong(),
                        "hud.letitwalk_combat_walkers.cannon.cannon." + material, List.of("4"),
                        TriggerGroup.PRIMARY, ActivationMode.HOLD, true).equals(station.readout())) {
            h.fail("big cannon station/readout mismatch for " + material + "/" + breechPath + ": "
                    + (resolved.isEmpty() ? "no station" : ((CbcCannonMountStation) resolved.get(0)).readout()));
            return;
        }
        h.succeed();
    }

    private static int ammoCount(MountedAutocannonContraption auto) {
        return auto.presentBlockEntities.get(auto.getStartPos()) instanceof AbstractAutocannonBreechBlockEntity breech
                ? breech.getInputBuffer().size() : -1;
    }

    private static WeaponStation fakeStation(String id, double cpu, double powerGrid) {
        StationId stationId = new StationId(id);
        StationDescriptor descriptor = new StationDescriptor(stationId, ResourceLocation.parse("test:" + id),
                TriggerGroup.PRIMARY, ActivationMode.HOLD, true, false);
        return new WeaponStation() {
            @Override
            public StationDescriptor descriptor() {
                return descriptor;
            }

            @Override
            public LoadRequirement loadRequirement() {
                return new LoadRequirement(cpu, powerGrid);
            }

            @Override
            public ExecutionResult tick(StationTickContext context, TriggerIntent trigger) {
                return ExecutionResult.idle(com.combatwalkers.armament.contract.ExecutionReason.NONE);
            }
        };
    }
}
