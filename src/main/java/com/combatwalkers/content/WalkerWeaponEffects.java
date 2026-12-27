package com.combatwalkers.content;

import com.combatwalkers.entity.ControlChairSeatEntity;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.index.CBCSoundEvents;
import rbasamoyai.createbigcannons.utils.CBCUtils;

/**
 * Shared weapon impact/reload effects. Particles use the forced per-player
 * packet overload so explosions remain visible at long walker engagement
 * ranges instead of being culled by vanilla's 32-block particle broadcast.
 */
public final class WalkerWeaponEffects {
    public static final double PARTICLE_VIEW_RANGE = 256.0D;

    private WalkerWeaponEffects() {
    }

    /**
     * Area damage for a training autocannon round. Only entities accepted by
     * the shared friendly-fire policy are hurt, and the damage source carries
     * the authenticated pilot as its causing entity.
     */
    public static void explode(ServerLevel server, Vec3 impact, float radius, float damage,
                               @Nullable Entity directTarget, @Nullable Entity directSource,
                               @Nullable Player pilot) {
        AABB search = new AABB(impact, impact).inflate(radius + 1.0D);
        DamageSource source = server.damageSources().explosion(directSource, pilot);
        for (Entity entity : server.getEntities((Entity) null, search,
                e -> e != directTarget && e.isAlive() && !e.isSpectator()
                        && e.isPickable() && !(e instanceof ControlChairSeatEntity)
                        && !(e.getVehicle() instanceof ControlChairSeatEntity)
                        && WalkerWeaponDamage.canHarm(server, pilot, e))) {
            if (entity.getBoundingBox().distanceToSqr(impact) <= radius * radius) {
                entity.hurt(source, damage);
            }
        }
        sendExplosionParticles(server, impact, radius);
        CBCUtils.playBlastLikeSoundOnServer(server, impact.x, impact.y, impact.z,
                CBCSoundEvents.FLAK_ROUND_EXPLOSION.getMainEvent(), SoundSource.PLAYERS,
                10.0F, 1.0F, 3.0F);
    }

    public static void sendExplosionParticles(ServerLevel server, Vec3 impact, float radius) {
        double rangeSq = PARTICLE_VIEW_RANGE * PARTICLE_VIEW_RANGE;
        for (ServerPlayer player : server.players()) {
            if (player.distanceToSqr(impact.x, impact.y, impact.z) > rangeSq) {
                continue;
            }
            server.sendParticles(player, ParticleTypes.EXPLOSION_EMITTER, true,
                    impact.x, impact.y, impact.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            server.sendParticles(player, ParticleTypes.EXPLOSION, true,
                    impact.x, impact.y, impact.z, 4,
                    radius * 0.35D, radius * 0.35D, radius * 0.35D, 0.0D);
            server.sendParticles(player, ParticleTypes.LARGE_SMOKE, true,
                    impact.x, impact.y, impact.z, 18,
                    radius * 0.45D, radius * 0.45D, radius * 0.45D, 0.03D);
            server.sendParticles(player, ParticleTypes.FLAME, true,
                    impact.x, impact.y, impact.z, 10,
                    radius * 0.3D, radius * 0.3D, radius * 0.3D, 0.02D);
        }
    }

    /**
     * Plays a sound at an explicit audible gain (0..1) to players within
     * {@code hearRange}. Vanilla's SoundEngine clamps gain to [0,1], so CBC's
     * blast helper cannot make a sound louder than 1; its volume argument
     * mostly controls broadcast distance. Audible loudness must therefore stay
     * within 0..1 here, and louder-than-max effects are layered separately.
     */
    public static void playAudibleSound(ServerLevel server, Vec3 pos, SoundEvent sound,
                                        SoundSource source, float volume, float pitch, double hearRange) {
        float gain = Math.max(0.0F, Math.min(1.0F, volume));
        if (gain <= 0.0F) {
            return;
        }
        Holder<SoundEvent> holder = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound);
        long seed = server.random.nextLong();
        ClientboundSoundPacket packet = new ClientboundSoundPacket(holder, source,
                pos.x, pos.y, pos.z, gain, pitch, seed);
        double rangeSq = hearRange * hearRange;
        for (ServerPlayer player : server.players()) {
            if (player.distanceToSqr(pos.x, pos.y, pos.z) <= rangeSq) {
                player.connection.send(packet);
            }
        }
    }

    public static void playReloadSound(ServerLevel server, Vec3 pos, boolean start, boolean heavy) {
        SoundEvent sound = start
                ? SoundEvents.CROSSBOW_LOADING_START.value()
                : SoundEvents.CROSSBOW_LOADING_END.value();
        float pitch = heavy
                ? (start ? 0.72F : 0.82F)
                : (start ? 1.0F : 1.12F);
        // Single-instance gain is capped at 1.0, so layer four full-gain
        // instances for another doubling over the previous two-layer sound.
        for (int layer = 0; layer < 4; layer++) {
            playAudibleSound(server, pos, sound, SoundSource.PLAYERS, 1.0F, pitch, 128.0D);
        }
    }
}
