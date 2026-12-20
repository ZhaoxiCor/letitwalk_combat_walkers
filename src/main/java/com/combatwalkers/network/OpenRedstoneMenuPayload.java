package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.ControlChairBlockEntity;
import dev.letitwalk.ModContent;
import dev.letitwalk.content.PilotControlsMenu;
import dev.letitwalk.content.PilotControlsBlockEntity;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Client -> server: open let_it_walk's stock PilotControlsMenu for this chair
 * so redstone link frequencies can still be configured.
 */
public record OpenRedstoneMenuPayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<OpenRedstoneMenuPayload> TYPE =
            new Type<>(ModRegistry.id("open_redstone_menu"));

    public static final StreamCodec<ByteBuf, OpenRedstoneMenuPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> BlockPos.STREAM_CODEC.encode(buf, payload.pos()),
            buf -> new OpenRedstoneMenuPayload(BlockPos.STREAM_CODEC.decode(buf)));

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(TYPE, STREAM_CODEC, OpenRedstoneMenuPayload::handle);
    }

    public static void handle(OpenRedstoneMenuPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player
                    && player.level().getBlockEntity(payload.pos()) instanceof ControlChairBlockEntity chair
                    && chair.canPlayerUse(player)) {
                player.openMenu(new SimpleMenuProvider(
                        (id, inv, p) -> new PilotControlsMenu((MenuType<?>) ModContent.PILOT_CONTROLS_MENU.get(),
                                id, inv, (PilotControlsBlockEntity) chair),
                        chair.getDisplayName()),
                        buf -> buf.writeBlockPos(payload.pos()));
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
