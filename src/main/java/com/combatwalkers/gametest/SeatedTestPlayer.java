package com.combatwalkers.gametest;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Test-only ServerPlayer double whose reported vehicle is a real chair seat
 * entity. Production never constructs this class; it lets packet-authority
 * tests exercise the exact server-side checks without a client connection.
 */
public final class SeatedTestPlayer extends FakePlayer {
    @Nullable
    private Entity reportedVehicle;

    public SeatedTestPlayer(ServerLevel level, GameProfile profile) {
        super(level, profile);
    }

    public void setReportedVehicle(@Nullable Entity vehicle) {
        this.reportedVehicle = vehicle;
    }

    @Nullable
    @Override
    public Entity getVehicle() {
        return reportedVehicle;
    }
}
