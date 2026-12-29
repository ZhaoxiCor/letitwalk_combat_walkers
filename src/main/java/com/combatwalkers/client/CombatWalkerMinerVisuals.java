package com.combatwalkers.client;

import com.combatwalkers.network.CombatWalkerMinerLaserPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Client-only transient beam state for working miners. Beams are refreshed by
 * server packets while mining and expire quickly when updates stop, so a
 * disconnected, unloaded or powered-off miner never leaves a stale line.
 */
@OnlyIn(Dist.CLIENT)
public final class CombatWalkerMinerVisuals {
    private static final int EXPIRE_TICKS = 5;

    public record Beam(Vec3 origin, boolean blue, List<BlockPos> targets, long lastUpdate) {
    }

    private static final Map<BlockPos, Beam> BEAMS = new HashMap<>();
    private static long clientTick;
    @Nullable
    private static ClientLevel trackedLevel;

    private CombatWalkerMinerVisuals() {
    }

    public static void accept(CombatWalkerMinerLaserPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        if (trackedLevel != minecraft.level) {
            BEAMS.clear();
            trackedLevel = minecraft.level;
            clientTick = 0;
        }
        if (payload.targets().isEmpty()) {
            BEAMS.remove(payload.minerPos());
            return;
        }
        Vec3 origin = new Vec3(payload.originX(), payload.originY(), payload.originZ());
        if (!Double.isFinite(origin.x) || !Double.isFinite(origin.y) || !Double.isFinite(origin.z)) {
            BEAMS.remove(payload.minerPos());
            return;
        }
        BEAMS.put(payload.minerPos(), new Beam(origin, payload.blue(),
                List.copyOf(payload.targets()), clientTick));
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.level != trackedLevel) {
            BEAMS.clear();
            trackedLevel = minecraft.level;
            clientTick = 0;
            return;
        }
        clientTick++;
        BEAMS.values().removeIf(beam -> clientTick - beam.lastUpdate() > EXPIRE_TICKS);
    }

    public static List<Beam> activeBeams() {
        return BEAMS.isEmpty() ? List.of() : new ArrayList<>(BEAMS.values());
    }

    public static void clearAll() {
        BEAMS.clear();
        trackedLevel = null;
        clientTick = 0;
    }
}
