package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Client -> server: the combat walker controller GUI changed the construction
 * mode and/or the gait optimization switch. {@code gaitOptimization == true}
 * selects the mod's optimized gait; false selects stock Let it Walk gait.
 */
public record CombatWalkerControllerConfigPayload(BlockPos controllerPos, boolean constructionMode,
                                                  boolean gaitOptimization) implements CustomPacketPayload {
    public static final Type<CombatWalkerControllerConfigPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_controller_config"));

    public static final StreamCodec<ByteBuf, CombatWalkerControllerConfigPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, CombatWalkerControllerConfigPayload::controllerPos,
                    ByteBufCodecs.BOOL, CombatWalkerControllerConfigPayload::constructionMode,
                    ByteBufCodecs.BOOL, CombatWalkerControllerConfigPayload::gaitOptimization,
                    CombatWalkerControllerConfigPayload::new);

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, CombatWalkerControllerConfigPayload::handle);
    }

    public static void handle(CombatWalkerControllerConfigPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                PilotAuthority.applyControllerConfig(player, payload.controllerPos(),
                        payload.constructionMode(), payload.gaitOptimization());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
