package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.ExecutionStatus;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.TrainingAutocannonItem;
import com.combatwalkers.content.TrainingAutocannonProjectile;
import com.combatwalkers.content.TrainingSmgItem;
import com.combatwalkers.content.WalkerFirearm;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import com.combatwalkers.content.WeaponDispersion;
import com.combatwalkers.content.WeaponDispersionState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WeaponDispersionGameTests {
    private static final double EPS = 1.0E-6D;

    private WeaponDispersionGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    @GameTest(template = "chair_test", batch = "weapon_dispersion")
    public static void trainingFirearmsExposeConfiguredDispersionProfiles(GameTestHelper h) {
        ItemStack smg = new ItemStack(ModRegistry.TRAINING_SMG.get());
        ItemStack cannon = new ItemStack(ModRegistry.TRAINING_AUTOCANNON.get());
        if (!(smg.getItem() instanceof WalkerFirearm smgFirearm)
                || !(cannon.getItem() instanceof WalkerFirearm cannonFirearm)) {
            h.fail("training weapons must implement WalkerFirearm");
            return;
        }
        WeaponDispersion smgProfile = smgFirearm.dispersion(smg);
        WeaponDispersion cannonProfile = cannonFirearm.dispersion(cannon);
        if (!smgProfile.equals(TrainingSmgItem.DISPERSION)
                || !cannonProfile.equals(TrainingAutocannonItem.DISPERSION)) {
            h.fail("training firearm items did not expose their configured dispersion profile");
            return;
        }
        if (smgProfile.spreadScale() != 1.0D || cannonProfile.spreadScale() != 1.0D) {
            h.fail("training firearm spread coefficients should be normalized to 1.0: smg="
                    + smgProfile.spreadScale() + " cannon=" + cannonProfile.spreadScale());
            return;
        }
        if (Math.abs(smgProfile.stableSpreadDegrees() - 1.00D) > EPS
                || Math.abs(smgProfile.maxSpreadDegrees() - 3.25D) > EPS) {
            h.fail("SMG spread values mismatch: stable=" + smgProfile.stableSpreadDegrees()
                    + " max=" + smgProfile.maxSpreadDegrees());
            return;
        }
        if (Math.abs(cannonProfile.stableSpreadDegrees() - 0.34D) > EPS
                || Math.abs(cannonProfile.maxSpreadDegrees() - 1.615D) > EPS) {
            h.fail("autocannon spread values mismatch: stable=" + cannonProfile.stableSpreadDegrees()
                    + " max=" + cannonProfile.maxSpreadDegrees());
            return;
        }
        if (WeaponDispersion.NONE.hasDispersion()) {
            h.fail("default empty dispersion profile unexpectedly has dispersion");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "weapon_dispersion")
    public static void dispersionStateBloomsRecoversAndScalesByCoefficient(GameTestHelper h) {
        WeaponDispersion smg = TrainingSmgItem.DISPERSION;
        WeaponDispersionState state = new WeaponDispersionState();
        state.advance(100L, smg);
        if (Math.abs(state.effectiveSpreadDegrees(smg) - 1.00D) > EPS
                || state.recoilDegrees() != 0.0D || state.bloomDegrees() != 0.0D) {
            h.fail("fresh SMG state should expose only the stable 1.00-degree spread");
            return;
        }

        long lastShot = 100L;
        for (int shot = 0; shot < 30; shot++) {
            lastShot = 100L + shot * 3L;
            state.recordShot(lastShot, smg);
        }
        if (Math.abs(state.recoilDegrees() - 3.00D) > EPS
                || Math.abs(state.bloomDegrees() - 2.25D) > EPS
                || Math.abs(state.effectiveSpreadDegrees(smg) - 3.25D) > EPS) {
            h.fail("sustained SMG fire did not reach capped recoil/bloom: recoil="
                    + state.recoilDegrees() + " bloom=" + state.bloomDegrees()
                    + " spread=" + state.effectiveSpreadDegrees(smg));
            return;
        }
        state.advance(lastShot + smg.recoveryDelayTicks(), smg);
        if (Math.abs(state.recoilDegrees() - 3.00D) > EPS) {
            h.fail("recoil recovered before the full idle delay elapsed");
            return;
        }
        state.advance(lastShot + smg.recoveryDelayTicks() + 1L, smg);
        if (Math.abs(state.recoilDegrees() - 2.80D) > EPS
                || Math.abs(state.bloomDegrees() - 2.05D) > EPS) {
            h.fail("first recovery tick should remove 0.20 degrees: recoil="
                    + state.recoilDegrees() + " bloom=" + state.bloomDegrees());
            return;
        }
        state.advance(2000L, smg);
        if (state.recoilDegrees() != 0.0D || state.bloomDegrees() != 0.0D) {
            h.fail("long idle period did not fully recover recoil and bloom");
            return;
        }

        WeaponDispersion scaled = new WeaponDispersion(1.0D, 2.0D, 0.5D, 1.5D, 0.0D, 0.0D, 0, 0.0D);
        WeaponDispersionState scaledState = new WeaponDispersionState();
        scaledState.recordShot(1L, scaled);
        if (Math.abs(scaledState.effectiveSpreadDegrees(scaled) - 3.0D) > EPS) {
            h.fail("spread coefficient did not scale the bloomed cone: "
                    + scaledState.effectiveSpreadDegrees(scaled));
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "weapon_dispersion")
    public static void autocannonProjectilesUseBoundedSpreadThenClimbWithRecoil(GameTestHelper h) {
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
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (state == null) {
            h.fail("weapon state missing");
            return;
        }
        state.setWeapon(handPos, new ItemStack(ModRegistry.TRAINING_AUTOCANNON.get()));
        WalkerWeaponState.HandEntry entry = state.handEntry(handPos);
        if (entry == null) {
            h.fail("autocannon hand entry missing");
            return;
        }
        entry.setMagazine(10);
        AABB search = new AABB(handPos).inflate(8.0D);
        for (TrainingAutocannonProjectile old : level.getEntitiesOfClass(TrainingAutocannonProjectile.class, search)) {
            old.discard();
        }
        Vec3 nominal = new Vec3(0.0D, 0.0D, 1.0D);
        WeaponDispersion profile = TrainingAutocannonItem.DISPERSION;

        access.setFireHeld(true, false, 200L);
        ExecutionResult first = ArmamentCoordinator.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 200L);
        if (first.status() != ExecutionStatus.FIRED || first.reason() != ExecutionReason.NONE) {
            h.fail("first autocannon shot did not fire: " + first);
            return;
        }
        TrainingAutocannonProjectile firstProjectile = onlyLiveProjectile(level, search);
        if (firstProjectile == null) {
            h.fail("first autocannon projectile missing or ambiguous");
            return;
        }
        double firstAngle = angleDegrees(nominal, firstProjectile.getDeltaMovement().normalize());
        if (firstAngle > profile.stableSpreadDegrees() + 1.0E-3D) {
            h.fail("first autocannon shot exceeded stable spread: angle=" + firstAngle
                    + " limit=" + profile.stableSpreadDegrees());
            return;
        }
        if (Math.abs(entry.dispersionState().recoilDegrees() - 0.65D) > EPS
                || Math.abs(entry.dispersionState().bloomDegrees() - 0.187D) > EPS) {
            h.fail("first accepted shot did not record recoil/bloom: recoil="
                    + entry.dispersionState().recoilDegrees() + " bloom="
                    + entry.dispersionState().bloomDegrees());
            return;
        }
        firstProjectile.discard();
        entry.setFireCooldown(0);
        access.setFireHeld(true, false, 201L);
        ExecutionResult second = ArmamentCoordinator.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 201L);
        if (second.status() != ExecutionStatus.FIRED || entry.magazine() != 8) {
            h.fail("second autocannon shot did not fire: " + second + " mag=" + entry.magazine());
            return;
        }
        TrainingAutocannonProjectile secondProjectile = onlyLiveProjectile(level, search);
        if (secondProjectile == null) {
            h.fail("second autocannon projectile missing or ambiguous");
            return;
        }
        Vec3 secondDirection = secondProjectile.getDeltaMovement().normalize();
        double secondAngle = angleDegrees(nominal, secondDirection);
        double secondSpread = entry.dispersionState().effectiveSpreadDegrees(profile);
        double maxSecondAngle = entry.dispersionState().recoilDegrees() + secondSpread;
        if (secondAngle > maxSecondAngle + 1.0E-3D) {
            h.fail("second autocannon shot exceeded recoil+spread bound: angle=" + secondAngle
                    + " limit=" + maxSecondAngle);
            return;
        }
        if (secondDirection.y <= 0.001D) {
            h.fail("second autocannon shot was not lifted by recoil: " + secondDirection);
            return;
        }
        if (Math.abs(entry.dispersionState().recoilDegrees() - 1.30D) > EPS) {
            h.fail("second accepted shot recoil mismatch: " + entry.dispersionState().recoilDegrees());
            return;
        }
        h.succeed();
    }

    private static TrainingAutocannonProjectile onlyLiveProjectile(ServerLevel level, AABB search) {
        List<TrainingAutocannonProjectile> live = level.getEntitiesOfClass(
                        TrainingAutocannonProjectile.class, search).stream()
                .filter(projectile -> !projectile.isRemoved())
                .toList();
        return live.size() == 1 ? live.get(0) : null;
    }

    private static double angleDegrees(Vec3 a, Vec3 b) {
        double dot = Math.max(-1.0D, Math.min(1.0D, a.dot(b)));
        return Math.toDegrees(Math.acos(dot));
    }
}
