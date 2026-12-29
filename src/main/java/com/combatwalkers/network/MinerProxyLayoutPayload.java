package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerWeaponProxyMenu;
import com.combatwalkers.content.MinerProxyInfo;
import com.combatwalkers.content.WalkerEquipmentSlot;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Server -> client: installed miner rows and their ghost filter stacks for an
 * open weapon proxy. Appended to the weapon-proxy open buffer after the cannon
 * directory. Older open buffers without this tail remain decodable (empty list).
 */
public record MinerProxyLayoutPayload(BlockPos proxyPos, List<MinerProxyInfo> miners)
        implements CustomPacketPayload {
    public static final int MAX_MINERS = 2;
    public static final Type<MinerProxyLayoutPayload> TYPE =
            new Type<>(ModRegistry.id("miner_proxy_layout"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MinerProxyLayoutPayload> STREAM_CODEC =
            StreamCodec.of(MinerProxyLayoutPayload::encode, MinerProxyLayoutPayload::decode);

    public MinerProxyLayoutPayload {
        Objects.requireNonNull(proxyPos, "proxyPos");
        Objects.requireNonNull(miners, "miners");
        proxyPos = proxyPos.immutable();
        List<MinerProxyInfo> copy = new ArrayList<>();
        for (MinerProxyInfo info : miners) {
            if (info != null && copy.size() < MAX_MINERS) {
                copy.add(info);
            }
        }
        miners = List.copyOf(copy);
    }

    private static void encode(RegistryFriendlyByteBuf buf, MinerProxyLayoutPayload payload) {
        BlockPos.STREAM_CODEC.encode(buf, payload.proxyPos());
        writeMiners(buf, payload.miners());
    }

    private static MinerProxyLayoutPayload decode(RegistryFriendlyByteBuf buf) {
        BlockPos pos = BlockPos.STREAM_CODEC.decode(buf);
        return new MinerProxyLayoutPayload(pos, readMiners(buf));
    }

    /** Writes the count followed by each miner's slot name and fixed filter stacks. */
    public static void writeMiners(RegistryFriendlyByteBuf buf, List<MinerProxyInfo> miners) {
        int count = Math.min(miners.size(), MAX_MINERS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            MinerProxyInfo info = miners.get(i);
            buf.writeUtf(info.slot().serializedName(), 64);
            buf.writeVarInt(info.filters().size());
            for (ItemStack filter : info.filters()) {
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, filter);
            }
        }
    }

    public static List<MinerProxyInfo> readMiners(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_MINERS) {
            throw new DecoderException("Too many proxy miners: " + count);
        }
        List<MinerProxyInfo> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String name = buf.readUtf(64);
            WalkerEquipmentSlot slot = WalkerEquipmentSlot.byName(name);
            if (slot == null || !slot.isMiner()) {
                throw new DecoderException("Unknown miner slot: " + name);
            }
            int filterCount = buf.readVarInt();
            if (filterCount != slot.filterSlotCount()) {
                throw new DecoderException("Miner " + slot + " filter count " + filterCount
                        + " does not match " + slot.filterSlotCount());
            }
            List<ItemStack> filters = new ArrayList<>(filterCount);
            for (int j = 0; j < filterCount; j++) {
                filters.add(MinerProxyInfo.normalize(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf)));
            }
            try {
                result.add(new MinerProxyInfo(slot, filters));
            } catch (IllegalArgumentException ex) {
                throw new DecoderException("Invalid miner entry: " + ex.getMessage(), ex);
            }
        }
        return List.copyOf(result);
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(TYPE, STREAM_CODEC, MinerProxyLayoutPayload::handle);
    }

    private static void handle(MinerProxyLayoutPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> CombatWalkerWeaponProxyMenu.acceptMinerLayout(
                context.player(), payload.proxyPos(), payload.miners()));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
