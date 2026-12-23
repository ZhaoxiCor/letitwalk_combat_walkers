package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerWeaponProxyMenu;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> client: the live hand layout (mech-left, mech-right) and mounted
 * weapon list shown by an open weapon proxy menu. Sent when the layout changes.
 */
public record WeaponProxyLayoutPayload(BlockPos proxyPos, @Nullable BlockPos leftHand,
                                       @Nullable BlockPos rightHand, List<BlockPos> mountedWeapons)
        implements CustomPacketPayload {
    public static final Type<WeaponProxyLayoutPayload> TYPE =
            new Type<>(ModRegistry.id("weapon_proxy_layout"));

    public static final StreamCodec<ByteBuf, WeaponProxyLayoutPayload> STREAM_CODEC =
            StreamCodec.of(WeaponProxyLayoutPayload::encode, WeaponProxyLayoutPayload::decode);

    private static void encode(ByteBuf buf, WeaponProxyLayoutPayload payload) {
        buf.writeLong(payload.proxyPos().asLong());
        writePos(buf, payload.leftHand());
        writePos(buf, payload.rightHand());
        buf.writeInt(payload.mountedWeapons().size());
        for (BlockPos pos : payload.mountedWeapons()) {
            buf.writeLong(pos.asLong());
        }
    }

    private static WeaponProxyLayoutPayload decode(ByteBuf buf) {
        BlockPos proxyPos = BlockPos.of(buf.readLong());
        BlockPos leftHand = readPos(buf);
        BlockPos rightHand = readPos(buf);
        int count = buf.readInt();
        List<BlockPos> mounted = new ArrayList<>(Math.max(0, count));
        for (int i = 0; i < count; i++) {
            mounted.add(BlockPos.of(buf.readLong()));
        }
        return new WeaponProxyLayoutPayload(proxyPos, leftHand, rightHand, List.copyOf(mounted));
    }

    public static void writePos(ByteBuf buf, @Nullable BlockPos pos) {
        if (pos == null) {
            buf.writeBoolean(false);
        } else {
            buf.writeBoolean(true);
            buf.writeLong(pos.asLong());
        }
    }

    @Nullable
    public static BlockPos readPos(ByteBuf buf) {
        return buf.readBoolean() ? BlockPos.of(buf.readLong()) : null;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(TYPE, STREAM_CODEC, WeaponProxyLayoutPayload::handle);
    }

    private static void handle(WeaponProxyLayoutPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() != null
                    && context.player().containerMenu instanceof CombatWalkerWeaponProxyMenu menu
                    && menu.proxyPos().equals(payload.proxyPos())) {
                menu.applyLayout(payload.leftHand(), payload.rightHand(), payload.mountedWeapons());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
