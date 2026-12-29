package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerControllerMenu;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Server -> client: pushes the live combat walker state to an open Combat
 * Walker Controller screen whenever armor, shield, flags or mode change.
 * {@code gaitOptimization == true} means the mod's optimized gait is enabled;
 * false means stock Let it Walk gait.
 */
public record CombatWalkerControllerSyncPayload(BlockPos controllerPos, boolean constructionMode,
                                                 boolean gaitOptimization, boolean rememberWalkKeys, boolean destroyed,
                                                 double armor, double maxArmor,
                                                 double shield, double maxShield,
                                                 double capacitance, double maxCapacitance,
                                                 double cpu, double maxCpu,
                                                 double powerGrid, double maxPowerGrid,
                                                 double heat, double maxHeat,
                                                 int maxSpeedGear) implements CustomPacketPayload {
    public static final Type<CombatWalkerControllerSyncPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_controller_sync"));

    public static final StreamCodec<ByteBuf, CombatWalkerControllerSyncPayload> STREAM_CODEC =
            StreamCodec.of(CombatWalkerControllerSyncPayload::encode, CombatWalkerControllerSyncPayload::decode);

    private static void encode(ByteBuf buf, CombatWalkerControllerSyncPayload payload) {
        BlockPos.STREAM_CODEC.encode(buf, payload.controllerPos());
        buf.writeBoolean(payload.constructionMode());
        buf.writeBoolean(payload.gaitOptimization());
        buf.writeBoolean(payload.rememberWalkKeys());
        buf.writeBoolean(payload.destroyed());
        buf.writeDouble(payload.armor());
        buf.writeDouble(payload.maxArmor());
        buf.writeDouble(payload.shield());
        buf.writeDouble(payload.maxShield());
        buf.writeDouble(payload.capacitance());
        buf.writeDouble(payload.maxCapacitance());
        buf.writeDouble(payload.cpu());
        buf.writeDouble(payload.maxCpu());
        buf.writeDouble(payload.powerGrid());
        buf.writeDouble(payload.maxPowerGrid());
        buf.writeDouble(payload.heat());
        buf.writeDouble(payload.maxHeat());
        buf.writeInt(payload.maxSpeedGear());
    }

    private static CombatWalkerControllerSyncPayload decode(ByteBuf buf) {
        return new CombatWalkerControllerSyncPayload(
                BlockPos.STREAM_CODEC.decode(buf),
                buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readInt());
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(TYPE, STREAM_CODEC, CombatWalkerControllerSyncPayload::handle);
    }

    public static void handle(CombatWalkerControllerSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().containerMenu instanceof CombatWalkerControllerMenu menu
                    && menu.controllerPos().equals(payload.controllerPos())) {
                menu.applySyncedState(payload.constructionMode(), payload.gaitOptimization(), payload.rememberWalkKeys(),
                        payload.destroyed(), payload.armor(), payload.maxArmor(),
                        payload.shield(), payload.maxShield(), payload.capacitance(), payload.maxCapacitance(),
                        payload.cpu(), payload.maxCpu(), payload.powerGrid(), payload.maxPowerGrid(),
                        payload.heat(), payload.maxHeat(), payload.maxSpeedGear());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
