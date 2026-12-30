package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Server-only invisible damage receiver for a live combat walker.
 *
 * <p>Makes the walker discoverable by attacks that look for a {@code LivingEntity}
 * (mob melee, spells, area effects, modded guns). It holds no health of its own:
 * every {@link #hurt} is forwarded to {@link CombatWalkerDamage} for the bound
 * walker core, so equipment, shield/armor pools, events and per-tick dedup are
 * shared with the block-hit channels.</p>
 *
 * <p>Load discipline: exactly one proxy per walker, never synced to clients
 * ({@link #broadcastToPlayer} returns false, the entity type has a zero client
 * tracking range), never saved, and it does no per-tick AI/physics/potion work.
 * The walker core pushes its bounding box and position directly; an unchanged
 * box is a no-op.</p>
 */
public class CombatWalkerHitbox extends Mob {
    private static final double MIN_SIZE = 0.5D;
    private static final double MOVE_EPSILON_SQR = 1.0E-6D;
    private static final double SIZE_EPSILON = 1.0E-4D;

    private double boxWidth = 1.0D;
    private double boxHeight = 1.0D;
    private double boxDepth = 1.0D;
    @Nullable
    private UUID walkerId;
    @Nullable
    private WalkerCoreBlockEntity walkerCore;

    public CombatWalkerHitbox(EntityType<? extends CombatWalkerHitbox> type, Level level) {
        super(type, level);
        // Keep noPhysics false: projectile hit predicates (for example Ritchie's
        // ProjectileBurst.canHitEntity) reject entities with noPhysics. The proxy
        // never moves itself (tick() is empty, no AI, no gravity, push is a
        // no-op), so no physics simulation runs on it either way.
        this.noPhysics = false;
        this.setNoGravity(true);
        this.setSilent(true);
        this.setInvulnerable(false);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 1.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.0D)
                .add(Attributes.FOLLOW_RANGE, 0.0D)
                .add(Attributes.ATTACK_DAMAGE, 0.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    public void bind(UUID walkerId, WalkerCoreBlockEntity core) {
        this.walkerId = walkerId;
        this.walkerCore = core;
    }

    @Nullable
    public UUID walkerId() {
        return walkerId;
    }

    @Nullable
    public WalkerCoreBlockEntity boundCore() {
        return walkerCore;
    }

    /**
     * Aligns the hitbox to a world-space box. Returns immediately when neither
     * the position nor the size changed, so a stationary walker costs a few
     * comparisons per tick and nothing else.
     */
    public void setBox(double centerX, double minY, double centerZ,
                       double width, double height, double depth) {
        width = Math.max(MIN_SIZE, width);
        height = Math.max(MIN_SIZE, height);
        depth = Math.max(MIN_SIZE, depth);
        boolean sizeChanged = Math.abs(width - boxWidth) > SIZE_EPSILON
                || Math.abs(height - boxHeight) > SIZE_EPSILON
                || Math.abs(depth - boxDepth) > SIZE_EPSILON;
        double dx = centerX - this.getX();
        double dy = minY - this.getY();
        double dz = centerZ - this.getZ();
        boolean moved = dx * dx + dy * dy + dz * dz > MOVE_EPSILON_SQR;
        if (!sizeChanged && !moved) {
            return;
        }
        boxWidth = width;
        boxHeight = height;
        boxDepth = depth;
        this.setPos(centerX, minY, centerZ);
        if (sizeChanged) {
            // Resize without the size-change position fudge: the proxy is
            // positioned explicitly by the walker core every tick.
            boolean previous = this.noPhysics;
            this.noPhysics = true;
            try {
                this.refreshDimensions();
            } finally {
                this.noPhysics = previous;
            }
        }
    }

    @Override
    protected EntityDimensions getDefaultDimensions(Pose pose) {
        return EntityDimensions.scalable((float) boxWidth, (float) boxHeight);
    }

    @Override
    protected AABB makeBoundingBox() {
        double halfWidth = boxWidth * 0.5D;
        double halfDepth = boxDepth * 0.5D;
        return new AABB(this.getX() - halfWidth, this.getY(), this.getZ() - halfDepth,
                this.getX() + halfWidth, this.getY() + boxHeight, this.getZ() + halfDepth);
    }

    /**
     * Line-of-sight test used for this proxy instead of the vanilla ray to the
     * target position: the ray goes from the viewer's eye to the nearest point
     * on the proxy box, so a mob standing beside the walker is not blocked by
     * the walker's own hull or legs.
     */
    public boolean hasSurfaceSightFrom(LivingEntity viewer) {
        if (this.isRemoved() || viewer.level() != this.level()) {
            return false;
        }
        Vec3 eye = viewer.getEyePosition();
        AABB box = this.getBoundingBox();
        Vec3 closest = new Vec3(
                Mth.clamp(eye.x, box.minX, box.maxX),
                Mth.clamp(eye.y, box.minY, box.maxY),
                Mth.clamp(eye.z, box.minZ, box.maxZ));
        if (closest.distanceToSqr(eye) > 128.0D * 128.0D) {
            return false;
        }
        return viewer.level().clip(new ClipContext(eye, closest,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer)).getType() == HitResult.Type.MISS;
    }

    /** No goal runs on the proxy; it never moves or attacks by itself. */
    @Override
    protected void registerGoals() {
    }

    /**
     * Intentionally empty: no AI, gravity, effects, travel, pushing or portal
     * work. Position and bounding box are driven by the walker core.
     */
    @Override
    public void tick() {
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.isRemoved() || source == null || !Float.isFinite(amount) || amount <= 0.0F) {
            return false;
        }
        if (!(this.level() instanceof ServerLevel server)) {
            return false;
        }
        WalkerCoreBlockEntity core = this.walkerCore;
        if (core == null || core.isRemoved() || core.getLevel() != server) {
            return false;
        }
        CombatWalkerHit inferred = CombatWalkerHit.of(source);
        Vec3 center = this.getBoundingBox().getCenter();
        CombatWalkerHit hit = new CombatWalkerHit(inferred.type(), inferred.sourceEntity(),
                inferred.directEntity(), center, null, null, inferred.attackToken());
        return CombatWalkerDamage.hurt(core, amount, source, hit);
    }

    /** Vanilla damage application is never used; {@link #hurt} settles everything. */
    @Override
    protected void actuallyHurt(DamageSource source, float amount) {
    }

    /** Never tracked by any player connection: no spawn packet, no position packets. */
    @Override
    public boolean broadcastToPlayer(ServerPlayer player) {
        return false;
    }

    /** Never written to chunk saves; managers recreate proxies from loaded walkers. */
    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean isAffectedByPotions() {
        return false;
    }

    @Override
    public boolean canBeAffected(MobEffectInstance effect) {
        return false;
    }

    @Override
    public boolean addEffect(MobEffectInstance effect, @Nullable Entity source) {
        return false;
    }

    @Override
    public void forceAddEffect(MobEffectInstance effect, @Nullable Entity source) {
    }

    @Override
    public void setRemainingFireTicks(int ticks) {
    }

    @Override
    public boolean isOnFire() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public void push(Entity entity) {
    }

    @Override
    public void push(double x, double y, double z) {
    }

    @Override
    public void knockback(double strength, double x, double z) {
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public void checkDespawn() {
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        return InteractionResult.PASS;
    }
}
