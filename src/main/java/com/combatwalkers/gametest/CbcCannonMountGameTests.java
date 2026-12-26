package com.combatwalkers.gametest;

import com.combatwalkers.armament.compat.createbigcannons.CbcCannonHeadClassifier;
import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import com.combatwalkers.content.CombatWalkerState;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;

import static com.combatwalkers.ModRegistry.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CbcCannonMountGameTests {
    private CbcCannonMountGameTests() {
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
    public static void nativeCannonMountAcceptsExclusiveTakeoverAndPersistsMarker(GameTestHelper h) {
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
        if (!saved.getBoolean("CombatWalkersFireControl")) {
            h.fail("takeover marker must be saved for reload continuity");
            return;
        }
        control.cbw$setFireControlTakeover(false);
        if (control.cbw$isFireControlTakeover()
                || mount.saveWithFullMetadata(h.getLevel().registryAccess()).getBoolean("CombatWalkersFireControl")) {
            h.fail("detaching the station must release takeover");
            return;
        }
        h.succeed();
    }
}
