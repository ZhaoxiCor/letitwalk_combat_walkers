package com.combatwalkers.autonomy;

import com.combatwalkers.content.RedstoneChannelPair;
import com.simibubi.create.Create;
import com.simibubi.create.content.redstone.link.IRedstoneLinkable;
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency;
import dev.ryanhcode.sable.Sable;
import net.createmod.catnip.data.Couple;
import net.minecraft.server.level.ServerLevel;
import java.util.Set;
import java.util.UUID;

/** A normal Create receiver only exposes aggregate power. Inspect sources before combining. */
final class LocalWireless {
    private LocalWireless() {}

    static boolean powered(ServerLevel level, Set<UUID> members, RedstoneChannelPair channel) {
        var key = Couple.create(Frequency.of(channel.first()), Frequency.of(channel.second()));
        var links = Create.REDSTONE_LINK_NETWORK_HANDLER.networksIn(level).get(key);
        if (links == null) return false;
        for (IRedstoneLinkable source : links) {
            if (!source.isAlive() || source.isListening() || source.getTransmittedStrength() <= 0) continue;
            var part = Sable.HELPER.getContaining(level, source.getLocation());
            if (part != null && !part.isRemoved() && members.contains(part.getUniqueId())) return true;
        }
        return false;
    }
}
