package com.combatwalkers.network;

import com.combatwalkers.armament.contract.FireReceipt;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure client-side reducer for fire receipts. It never drives ammunition,
 * cooldowns or authorization. Counts are reconciled against the server's
 * cumulative {@code confirmedTotal}, so a duplicate or a skipped immediate
 * packet can never inflate the displayed total.
 */
public final class FireReceiptReassembler {
    private static final class StreamState {
        long generation;
        long lastSequence;
        long confirmedTotal;
    }

    /** Result of applying one server batch. */
    public record ApplyResult(int applied, int duplicatesOrStale, boolean gap) {
    }

    private long epoch;
    private boolean resyncRequired;
    private final Map<String, StreamState> streams = new LinkedHashMap<>();

    public synchronized ApplyResult apply(long payloadEpoch, List<FireReceipt> receipts) {
        if (payloadEpoch <= 0L || receipts == null || receipts.isEmpty() || payloadEpoch < epoch) {
            return new ApplyResult(0, receipts == null ? 0 : receipts.size(), false);
        }
        if (payloadEpoch > epoch) {
            epoch = payloadEpoch;
            resyncRequired = false;
            streams.clear();
        }
        int applied = 0;
        int ignored = 0;
        boolean gap = false;
        for (FireReceipt receipt : receipts) {
            if (receipt == null) {
                throw new IllegalArgumentException("null receipt");
            }
            StreamState state = streams.get(receipt.stationKey());
            if (state == null || state.generation != receipt.generation()) {
                gap |= receipt.sequence() != 1L;
                state = new StreamState();
                state.generation = receipt.generation();
                streams.put(receipt.stationKey(), state);
            } else if (receipt.sequence() <= state.lastSequence) {
                // Retransmission, duplicate or a late packet older than our cursor.
                ignored++;
                continue;
            } else {
                gap |= receipt.sequence() != state.lastSequence + 1L;
            }
            state.lastSequence = receipt.sequence();
            state.confirmedTotal = Math.max(state.confirmedTotal, receipt.confirmedTotal());
            applied++;
        }
        resyncRequired |= gap;
        return new ApplyResult(applied, ignored, gap);
    }

    public synchronized long epoch() {
        return epoch;
    }

    public synchronized boolean requiresResync() {
        return resyncRequired;
    }

    public synchronized long confirmedTotal(String stationKey) {
        StreamState state = streams.get(stationKey);
        return state == null ? 0L : state.confirmedTotal;
    }

    public synchronized long lastSequence(String stationKey) {
        StreamState state = streams.get(stationKey);
        return state == null ? 0L : state.lastSequence;
    }
}
