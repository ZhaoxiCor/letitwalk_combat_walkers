package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.armament.contract.WeaponStation.MissileReadiness;
import com.combatwalkers.firecontrol.ballistics.BallisticSolver;
import com.combatwalkers.missile.MissileGuidance;
import com.combatwalkers.missile.MissileTarget;
import com.combatwalkers.missile.MissileTargets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedBigCannonContraption;
import rbasamoyai.createbigcannons.cannons.autocannon.breech.AbstractAutocannonBreechBlockEntity;

import java.util.Set;
import java.util.UUID;

import static com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStation.*;

/** One computer-controlled proxy. The computer owns selection, lock time and fire permission. */
public final class AutonomousMount {
    private final BlockPos proxyPos;
    private final BlockPos computerPos;
    private final UUID assembly;
    private final CbcCannonHeadClassifier.Head head;
    private ItemStack ammoFilter = ItemStack.EMPTY;
    private ItemStack propellantFilter = ItemStack.EMPTY;
    @Nullable private UUID walkerId;
    private int alignedTicks;
    private double fireCredit;
    private boolean fired;
    private long nextSupply;

    private AutonomousMount(BlockPos proxyPos, BlockPos computerPos, UUID assembly, CbcCannonHeadClassifier.Head head) {
        this.proxyPos = proxyPos.immutable();
        this.computerPos = computerPos.immutable();
        this.assembly = assembly;
        this.head = head;
    }

    @Nullable
    public static AutonomousMount create(ServerLevel level, BlockPos proxyPos, BlockPos computerPos) {
        if (!level.isLoaded(proxyPos) || !(level.getBlockEntity(proxyPos) instanceof CbcMountProxyBlockEntity proxy)
                || proxy.isRemoved() || proxy.hasComputerLease()) return null;
        CbcFireControlMount mount = proxy.boundMount();
        if (mount == null || mount.getContraption() == null) return null;
        var head = CbcCannonMountStationFactory.mountedHead(mount);
        return head == null ? null : new AutonomousMount(proxyPos, computerPos, mount.getContraption().getUUID(), head);
    }

    @Nullable
    private CbcMountProxyBlockEntity proxy(ServerLevel level) {
        return level.isLoaded(proxyPos) && level.getBlockEntity(proxyPos) instanceof CbcMountProxyBlockEntity proxy
                && !proxy.isRemoved() && proxy.availableTo(this) ? proxy : null;
    }

    @Nullable
    private CbcFireControlMount mount(ServerLevel level) {
        return mount(level, proxy(level));
    }

    @Nullable
    private CbcFireControlMount mount(ServerLevel level, @Nullable CbcMountProxyBlockEntity proxy) {
        var mount = proxy == null ? null : proxy.boundMount();
        if (mount == null || !level.isLoaded(computerPos) || mount.cbw$liveCannon() == null
                || !assembly.equals(mount.getContraption().getUUID())) return null;
        return mount;
    }

    public boolean valid(ServerLevel level) {
        return mount(level) != null;
    }

    public boolean missile() {
        return head.family() == CbcCannonHeadClassifier.Family.BIG_CANNON;
    }

    public void walker(@Nullable UUID walkerId) {
        this.walkerId = walkerId;
    }

    /** Supply only. Changing a ghost slot never alters ammunition already inside the cannon. */
    public void filters(ItemStack ammo, ItemStack propellant) {
        ammoFilter = ammo.copyWithCount(1);
        propellantFilter = propellant.copyWithCount(1);
    }

    public boolean fired() {
        return fired;
    }

    public boolean loaded(ServerLevel level) {
        var mount = mount(level);
        if (mount == null) return false;
        if (mount.cbw$liveCannon() instanceof MountedBigCannonContraption big) {
            return CbcOrdnanceSupply.missileReadiness(big, ammoFilter) == MissileReadiness.GUIDED;
        }
        var breech = breech(mount);
        return breech != null && breech.hasRound();
    }

    @Nullable
    public Vec3 origin(ServerLevel level) {
        var mount = mount(level);
        var pose = mount == null ? null : mount.cbw$muzzleWorldPose();
        return pose == null ? null : pose.referencePoint();
    }

    /** Eliminate infeasible candidates before a persistent lock can starve a second target. */
    public boolean canAimAt(ServerLevel level, Vec3 point) {
        var mount = mount(level);
        var pose = mount == null ? null : mount.cbw$muzzleWorldPose();
        if (pose == null || mount.getContraption() == null) return false;
        Vec3 delta = point.subtract(pose.referencePoint());
        double distance = delta.length();
        if (distance < MIN_ENGAGEMENT_RANGE) return false;
        if (!missile()) {
            var motion = autocannonMotion(head);
            if (motion == null || distance > autonomousEngagementRange(motion.speed(), motion.lifetime())) return false;
        }
        if (mount.cbw$isFixed()) {
            return missile() || pose.axis().dot(delta.normalize()) >= Math.cos(Math.toRadians(FIRE_ALIGNMENT_DEGREES));
        }
        var body = dev.ryanhcode.sable.Sable.HELPER.getContaining(level, proxyPos);
        if (body != null) delta = body.logicalPose().transformNormalInverse(delta);
        double elevation = Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
        return elevation <= mount.getContraption().maximumElevation() + 0.01
                && elevation >= -mount.getContraption().maximumDepression() - 0.01;
    }

    public void tick(ServerLevel level, Set<UUID> ownSubLevels, @Nullable MissileTarget target,
                     Vec3 targetVelocity, boolean fire) {
        fired = false;
        var proxy = proxy(level);
        var mount = mount(level, proxy);
        if (mount == null || proxy == null || !proxy.acquireLease(this)) return;
        var cannon = mount.cbw$liveCannon();
        var entity = mount.getContraption();
        if (cannon == null || entity == null) return;
        if (!missile()) cannon.onRedstoneUpdate(level, entity, true, 0, mount);
        var pose = mount.cbw$muzzleWorldPose();
        if (pose == null || target == null || !target.isValid() || !target.isIn(level)
                || (target.entity() != null && MissileTargets.blacklisted(target.entity()))) {
            alignedTicks = 0;
            fireCredit = 0;
            mount.cbw$holdCurrentAim();
            return;
        }
        Vec3 center = target.center();
        double distance = pose.referencePoint().distanceTo(center);
        if (cannon instanceof MountedBigCannonContraption big) {
            mount.cbw$aimControlledCannon(center, MAX_YAW_DEGREES_PER_TICK, MAX_PITCH_DEGREES_PER_TICK);
            if (!CbcOrdnanceSupply.bigCannonRoundLoaded(big)) {
                if (level.getGameTime() >= nextSupply) {
                    CbcOrdnanceSupply.supplyAutonomous(level, proxyPos, cannon, entity, ammoFilter, propellantFilter);
                    nextSupply = level.getGameTime() + 2;
                }
                return;
            }
            if (!fire || distance < MIN_ENGAGEMENT_RANGE || !CbcOrdnanceSupply.hasGuidedShell(big)
                    || (!mount.cbw$isFixed() && mount.cbw$controlledAimErrorDegrees(center) > FIRE_ALIGNMENT_DEGREES)
                    || CbcSelfOcclusion.straightRayHitsBody(level, ownSubLevels, pose, pose.axis(), distance)
                    || !lineClear(level, pose, target, center)) return;
            fired = MissileGuidance.withTarget(target, computerPos, () -> dispatchAuthorizedShot(mount, null, walkerId))
                    .spawnedProjectiles() > 0;
            if (fired) CbcOrdnanceSupply.recoverSpentBigCartridge(level, proxyPos, big, entity);
            return;
        }

        // Bank at most one shot while tracking. A rising edge can use it immediately.
        fireCredit = Math.min(AUTONOMOUS_CREDIT_CAP,
                fireCredit + NATIVE_ROUNDS_PER_TICK * BASE_AUTONOMOUS_FIRE_RATE_FACTOR);
        var motion = autocannonMotion(head);
        var breech = breech(mount);
        if (motion == null || breech == null || !breech.hasRound()) {
            alignedTicks = 0;
            mount.cbw$aimControlledCannon(center, MAX_YAW_DEGREES_PER_TICK, MAX_PITCH_DEGREES_PER_TICK);
            if (motion != null && breech != null && level.getGameTime() >= nextSupply) {
                CbcOrdnanceSupply.supplyAutonomous(level, proxyPos, cannon, entity, ammoFilter, propellantFilter);
                nextSupply = level.getGameTime() + 2;
            }
            return;
        }
        var profile = CbcBallisticsCache.get(level, breech.roundSample());
        AABB bounds = target.entity() == null ? AABB.ofSize(center, 1, 1, 1) : target.entity().getBoundingBox();
        var solution = BallisticSolver.solve(new BallisticSolver.Request(pose.spawnPoint(), pose.axis(),
                motion.speed(), center, targetVelocity, bounds, motion.lifetime()), breech.roundId(), profile);
        Vec3 aim = solution.aimPoint();
        mount.cbw$aimControlledCannon(aim, MAX_YAW_DEGREES_PER_TICK, MAX_PITCH_DEGREES_PER_TICK);
        boolean aligned = mount.cbw$isFixed()
                ? pose.axis().dot(aim.subtract(pose.spawnPoint()).normalize()) >= Math.cos(Math.toRadians(FIRE_ALIGNMENT_DEGREES))
                : mount.cbw$controlledAimErrorDegrees(aim) <= FIRE_ALIGNMENT_DEGREES;
        if (!aligned || !solution.allowsFire() || distance < MIN_ENGAGEMENT_RANGE
                || distance > autonomousEngagementRange(motion.speed(), motion.lifetime())) {
            alignedTicks = 0;
            return;
        }
        if (++alignedTicks < ALIGNMENT_STABLE_TICKS || !fire || fireCredit < AUTONOMOUS_CREDIT_CAP
                || !lineClear(level, pose, target, aim)
                || CbcSelfOcclusion.curvedTrajectoryHitsBody(level, ownSubLevels, pose, pose.axis(),
                        motion.speed(), profile, Math.min(motion.lifetime(), (int) Math.ceil(solution.flightTicks()) + 1),
                        Double.POSITIVE_INFINITY)) return;

        cannon.onRedstoneUpdate(level, entity, true, MAX_AUTOCANNON_POWER, mount);
        try {
            var ready = breech(mount);
            if (ready != null && ready.canFire()) {
                fired = dispatchAuthorizedShot(mount, null, walkerId).spawnedProjectiles() > 0;
                if (fired) fireCredit = 0;
            }
        } finally {
            cannon.onRedstoneUpdate(level, entity, true, 0, mount);
        }
    }

    /** The computer already checked visibility to the first hit on the target structure. */
    private static boolean lineClear(ServerLevel level, CbcMuzzlePose pose, MissileTarget target, Vec3 aim) {
        return target.entity() == null || muzzleLineClear(level, pose.referencePoint().add(pose.axis()),
                aim, target.entity().getBoundingBox());
    }

    /** Fixed CBC mounts have no actuator-side breech snapshot. Read their input without consuming a round. */
    @Nullable
    private static CbcBreechState breech(CbcFireControlMount mount) {
        if (!mount.cbw$isFixed()) return mount.cbw$breechState();
        if (!(mount.cbw$liveCannon() instanceof MountedAutocannonContraption auto)
                || !(auto.presentBlockEntities.get(auto.getStartPos()) instanceof AbstractAutocannonBreechBlockEntity breech)) {
            return null;
        }
        var queue = breech.getInputBuffer();
        ItemStack round = queue.stream().filter(item -> !item.isEmpty()).findFirst().orElse(ItemStack.EMPTY);
        boolean magazine = round.isEmpty();
        if (magazine) round = CbcRoundBallistics.currentRound(breech.getMagazine());
        return new CbcBreechState(breech.canFire(), breech.getFireRate(), breech.getActualFireRate(),
                magazine ? 0 : queue.size(), magazine && !round.isEmpty(),
                round.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(round.getItem()), round);
    }

    public void release(ServerLevel level) {
        var proxy = proxy(level);
        if (proxy != null) proxy.releaseComputerLease(this);
        alignedTicks = 0;
        fireCredit = 0;
        fired = false;
    }
}
