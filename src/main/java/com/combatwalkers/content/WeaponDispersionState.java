package com.combatwalkers.content;

/**
 * Transient per-weapon recoil and sustained-fire bloom state.
 *
 * <p>Bloom widens the random cone, while recoil lifts the muzzle upward.
 * Both accumulate after each accepted shot and recover only after the weapon
 * has gone without firing for the profile's recovery delay.</p>
 */
public final class WeaponDispersionState {
    private double recoilDegrees;
    private double bloomDegrees;
    private long lastShotTick = Long.MIN_VALUE;
    private long lastUpdateTick = Long.MIN_VALUE;

    public double recoilDegrees() {
        return recoilDegrees;
    }

    public double bloomDegrees() {
        return bloomDegrees;
    }

    public double effectiveSpreadDegrees(WeaponDispersion dispersion) {
        return (dispersion.baseSpreadDegrees() + bloomDegrees) * dispersion.spreadScale();
    }

    /**
     * Advances idle recovery up to {@code gameTime}. Safe to call every tick,
     * including ticks where the trigger is idle, blocked, cooling down or
     * reloading.
     */
    public void advance(long gameTime, WeaponDispersion dispersion) {
        if (lastUpdateTick == Long.MIN_VALUE) {
            lastUpdateTick = gameTime;
            return;
        }
        if (gameTime <= lastUpdateTick) {
            return;
        }
        long previousUpdate = lastUpdateTick;
        lastUpdateTick = gameTime;
        if (lastShotTick == Long.MIN_VALUE) {
            return;
        }
        long recoveryStart = lastShotTick + dispersion.recoveryDelayTicks();
        long recoveryFrom = Math.max(previousUpdate, recoveryStart);
        if (gameTime <= recoveryFrom) {
            return;
        }
        double recovery = (gameTime - recoveryFrom) * dispersion.recoveryDegreesPerTick();
        if (!(recovery > 0.0D)) {
            return;
        }
        recoilDegrees = Math.max(0.0D, recoilDegrees - recovery);
        bloomDegrees = Math.max(0.0D, bloomDegrees - recovery);
    }

    /**
     * Records one accepted shot after its launch direction has been sampled.
     * The first shot therefore uses the stable profile before bloom/recoil.
     */
    public void recordShot(long gameTime, WeaponDispersion dispersion) {
        advance(gameTime, dispersion);
        lastShotTick = gameTime;
        recoilDegrees = Math.min(dispersion.maxRecoilDegrees(),
                recoilDegrees + dispersion.recoilPerShotDegrees());
        bloomDegrees = Math.min(dispersion.maxBloomDegrees(),
                bloomDegrees + dispersion.bloomPerShotDegrees());
    }

    public void reset() {
        recoilDegrees = 0.0D;
        bloomDegrees = 0.0D;
        lastShotTick = Long.MIN_VALUE;
        lastUpdateTick = Long.MIN_VALUE;
    }
}
