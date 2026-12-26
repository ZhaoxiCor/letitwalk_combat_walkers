package com.combatwalkers.content;

/**
 * Immutable dispersion and recoil tuning for a firearm.
 *
 * <p>Angles are half-angles in degrees around the intended muzzle direction.
 * The spread coefficient scales the random cone only; recoil is a separate
 * upward muzzle offset. Zero values describe a weapon without dispersion.</p>
 */
public record WeaponDispersion(
        double baseSpreadDegrees,
        double spreadScale,
        double bloomPerShotDegrees,
        double maxBloomDegrees,
        double recoilPerShotDegrees,
        double maxRecoilDegrees,
        int recoveryDelayTicks,
        double recoveryDegreesPerTick) {

    public static final WeaponDispersion NONE =
            new WeaponDispersion(0.0D, 1.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0, 0.0D);

    public WeaponDispersion {
        baseSpreadDegrees = nonNegativeFinite(baseSpreadDegrees);
        spreadScale = nonNegativeFinite(spreadScale);
        bloomPerShotDegrees = nonNegativeFinite(bloomPerShotDegrees);
        maxBloomDegrees = nonNegativeFinite(maxBloomDegrees);
        recoilPerShotDegrees = nonNegativeFinite(recoilPerShotDegrees);
        maxRecoilDegrees = nonNegativeFinite(maxRecoilDegrees);
        recoveryDelayTicks = Math.max(0, recoveryDelayTicks);
        recoveryDegreesPerTick = nonNegativeFinite(recoveryDegreesPerTick);
    }

    /**
     * Cone half-angle for a fresh shot before sustained-fire bloom.
     */
    public double stableSpreadDegrees() {
        return baseSpreadDegrees * spreadScale;
    }

    /**
     * Largest cone half-angle after bloom reaches its cap.
     */
    public double maxSpreadDegrees() {
        return (baseSpreadDegrees + maxBloomDegrees) * spreadScale;
    }

    public boolean hasDispersion() {
        return baseSpreadDegrees > 0.0D || bloomPerShotDegrees > 0.0D
                || recoilPerShotDegrees > 0.0D;
    }

    private static double nonNegativeFinite(double value) {
        return Double.isFinite(value) ? Math.max(0.0D, value) : 0.0D;
    }
}
