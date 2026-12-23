package com.combatwalkers.client;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.TrainingMachineGunProjectile;
import com.combatwalkers.network.CombatWalkerTracerPayload;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * Client-only handler for visual SMG tracers. Kept separate from the payload
 * class so dedicated servers never resolve client-only Minecraft types.
 */
@OnlyIn(Dist.CLIENT)
public final class CombatWalkerTracerClient {
    private CombatWalkerTracerClient() {
    }

    public static void handle(Player player, CombatWalkerTracerPayload payload) {
        if (!(player.level() instanceof ClientLevel clientLevel)) {
            return;
        }
        TrainingMachineGunProjectile tracer = ModRegistry.TRAINING_MACHINE_GUN_PROJECTILE.get()
                .create(clientLevel);
        if (tracer == null) {
            return;
        }
        Vec3 direction = new Vec3(payload.dx(), payload.dy(), payload.dz());
        if (direction.lengthSqr() < 1.0E-8D || payload.distance() <= 0.0F) {
            return;
        }
        tracer.configureVisualTracer(new Vec3(payload.x(), payload.y(), payload.z()),
                direction.normalize(), payload.speed(), payload.distance());
        clientLevel.addEntity(tracer);
    }
}
