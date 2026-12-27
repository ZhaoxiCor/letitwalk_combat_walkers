package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.FireOutcome;
import com.combatwalkers.armament.contract.FireReason;
import com.combatwalkers.armament.contract.FireReceipt;
import com.combatwalkers.client.FireReceiptClient;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server -&gt; pilot: a per-tick batch of authoritative fire outcomes, kept
 * separate from the low-frequency HUD display snapshot. Packets are small,
 * bounded and transient. The server never trusts a client receipt counter.
 */
public record CombatWalkerFireReceiptPayload(long sessionEpoch, List<FireReceipt> receipts)
        implements CustomPacketPayload {
    public static final int MAX_RECEIPTS_PER_PACKET = 64;
    private static final int MAX_PENDING_PER_PLAYER = 256;

    public static final Type<CombatWalkerFireReceiptPayload> TYPE =
            new Type<>(ModRegistry.id("combat_walker_fire_receipt"));

    public static final StreamCodec<FriendlyByteBuf, CombatWalkerFireReceiptPayload> STREAM_CODEC =
            StreamCodec.of(CombatWalkerFireReceiptPayload::encode, CombatWalkerFireReceiptPayload::decode);

    private static final Map<UUID, List<FireReceipt>> OUTBOUND = new HashMap<>();

    public CombatWalkerFireReceiptPayload {
        if (sessionEpoch <= 0L) {
            throw new IllegalArgumentException("sessionEpoch must be positive");
        }
        if (receipts == null || receipts.isEmpty() || receipts.size() > MAX_RECEIPTS_PER_PACKET) {
            throw new IllegalArgumentException("receipt batch must contain 1.." + MAX_RECEIPTS_PER_PACKET + " entries");
        }
        receipts = List.copyOf(receipts);
    }

    /** Queues a receipt for the pilot that owned the station tick. */
    public static void enqueue(UUID pilotId, FireReceipt receipt) {
        if (pilotId == null || receipt == null) {
            return;
        }
        List<FireReceipt> queue = OUTBOUND.computeIfAbsent(pilotId, ignored -> new ArrayList<>());
        if (queue.size() >= MAX_PENDING_PER_PLAYER) {
            // Bound memory for a stalled client. The next accepted receipt's
            // cumulative total reconciles counts; the gap is visible as resync.
            queue.remove(0);
        }
        queue.add(receipt);
    }

    private static void encode(FriendlyByteBuf buf, CombatWalkerFireReceiptPayload payload) {
        buf.writeLong(payload.sessionEpoch());
        buf.writeVarInt(payload.receipts().size());
        for (FireReceipt receipt : payload.receipts()) {
            writeReceipt(buf, receipt);
        }
    }

    private static CombatWalkerFireReceiptPayload decode(FriendlyByteBuf buf) {
        long epoch = buf.readLong();
        int count = buf.readVarInt();
        if (epoch <= 0L || count <= 0 || count > MAX_RECEIPTS_PER_PACKET) {
            throw new DecoderException("Invalid fire-receipt batch header");
        }
        List<FireReceipt> receipts = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            receipts.add(readReceipt(buf));
        }
        try {
            return new CombatWalkerFireReceiptPayload(epoch, receipts);
        } catch (RuntimeException ex) {
            throw new DecoderException("Invalid fire-receipt batch: " + ex.getMessage(), ex);
        }
    }

    private static void writeReceipt(FriendlyByteBuf buf, FireReceipt receipt) {
        buf.writeUtf(receipt.stationKey(), FireReceipt.MAX_STATION_KEY_LENGTH);
        buf.writeLong(receipt.generation());
        buf.writeLong(receipt.sequence());
        buf.writeLong(receipt.gameTime());
        buf.writeVarInt(receipt.outcome().ordinal());
        buf.writeVarInt(receipt.reason().ordinal());
        buf.writeVarInt(receipt.count());
        buf.writeLong(receipt.confirmedTotal());
    }

    private static FireReceipt readReceipt(FriendlyByteBuf buf) {
        String stationKey = buf.readUtf(FireReceipt.MAX_STATION_KEY_LENGTH);
        long generation = buf.readLong();
        long sequence = buf.readLong();
        long gameTime = buf.readLong();
        FireOutcome[] outcomes = FireOutcome.values();
        int outcomeOrdinal = buf.readVarInt();
        FireReason[] reasons = FireReason.values();
        int reasonOrdinal = buf.readVarInt();
        int shots = buf.readVarInt();
        long confirmedTotal = buf.readLong();
        if (outcomeOrdinal < 0 || outcomeOrdinal >= outcomes.length
                || reasonOrdinal < 0 || reasonOrdinal >= reasons.length) {
            throw new DecoderException("Unknown fire-receipt outcome enum");
        }
        try {
            return new FireReceipt(stationKey, generation, sequence, gameTime,
                    outcomes[outcomeOrdinal], reasons[reasonOrdinal], shots, confirmedTotal);
        } catch (IllegalArgumentException ex) {
            throw new DecoderException("Invalid fire receipt: " + ex.getMessage(), ex);
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(TYPE, STREAM_CODEC, CombatWalkerFireReceiptPayload::handle);
    }

    private static void handle(CombatWalkerFireReceiptPayload payload, IPayloadContext context) {
        if (!FMLEnvironment.dist.isClient()) {
            return;
        }
        context.enqueueWork(() -> FireReceiptClient.handle(payload));
    }

    /** Flushes at most one ordinary small batch per seated pilot per tick. */
    public static void tick(ServerTickEvent.Post event) {
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            UUID playerId = player.getUUID();
            List<FireReceipt> pending = OUTBOUND.get(playerId);
            if (pending == null || pending.isEmpty()) {
                continue;
            }
            long epoch = PilotHudSession.activeEpoch(player);
            if (epoch == 0L) {
                OUTBOUND.remove(playerId);
                continue;
            }
            OUTBOUND.remove(playerId);
            for (int from = 0; from < pending.size(); from += MAX_RECEIPTS_PER_PACKET) {
                int to = Math.min(pending.size(), from + MAX_RECEIPTS_PER_PACKET);
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                        new CombatWalkerFireReceiptPayload(epoch, pending.subList(from, to)));
            }
        }
    }

    public static void clearPlayer(UUID playerId) {
        OUTBOUND.remove(playerId);
    }

    public static void clearAll() {
        OUTBOUND.clear();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
