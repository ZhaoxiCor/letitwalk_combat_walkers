package com.combatwalkers.armament.runtime;

import com.combatwalkers.armament.contract.FireOutcome;
import com.combatwalkers.armament.contract.FireReason;
import com.combatwalkers.armament.contract.FireReceipt;
import com.combatwalkers.armament.contract.FireReceiptSink;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Per-walker-runtime receipt sequencer. Sequence numbers and cumulative counts
 * belong to a generation owned by this server-side runtime only. They are
 * transient: a reconnect or runtime replacement receives a fresh generation.
 */
public final class FireReceiptCollector {
    private static final AtomicLong NEXT_GENERATION = new AtomicLong();

    private final Map<String, Stream> streams = new HashMap<>();
    private final List<FireReceipt> pending = new ArrayList<>();
    private long generation = nextGeneration();

    private static long nextGeneration() {
        long value = NEXT_GENERATION.incrementAndGet();
        if (value <= 0L) {
            NEXT_GENERATION.set(1L);
            value = 1L;
        }
        return value;
    }

    /** Returns a reused sink bound to this tick's server game time. */
    public FireReceiptSink sinkFor(String stationKey, long gameTime) {
        Objects.requireNonNull(stationKey, "stationKey");
        Stream stream = streams.get(stationKey);
        if (stream == null) {
            stream = new Stream(stationKey);
            streams.put(stationKey, stream);
        }
        stream.begin(gameTime);
        return stream;
    }

    /** Returns this tick's events in emission order and clears the pending list. */
    public List<FireReceipt> drain() {
        if (pending.isEmpty()) {
            return List.of();
        }
        List<FireReceipt> result = List.copyOf(pending);
        pending.clear();
        return result;
    }

    /** Drops all stream identities; the next sink receives a fresh generation. */
    public void clear() {
        streams.clear();
        pending.clear();
        generation = nextGeneration();
    }

    public long generation() {
        return generation;
    }

    private final class Stream implements FireReceiptSink {
        private final String stationKey;
        private long sequence;
        private long confirmedTotal;
        private long gameTime;

        private Stream(String stationKey) {
            this.stationKey = stationKey;
        }

        private void begin(long gameTime) {
            this.gameTime = Math.max(0L, gameTime);
        }

        @Override
        public void confirmed(int shots) {
            if (shots <= 0 || shots > FireReceipt.MAX_CONFIRMED_COUNT_PER_RECEIPT) {
                throw new IllegalArgumentException("invalid confirmed shot count: " + shots);
            }
            confirmedTotal += shots;
            emit(FireOutcome.CONFIRMED, FireReason.NONE, shots);
        }

        @Override
        public void submittedUnconfirmed() {
            emit(FireOutcome.SUBMITTED_UNCONFIRMED, FireReason.NONE, 0);
        }

        @Override
        public void notDischarged(FireReason reason) {
            Objects.requireNonNull(reason, "reason");
            if (reason == FireReason.NONE) {
                throw new IllegalArgumentException("not-discharged receipt requires a failure reason");
            }
            emit(FireOutcome.NOT_DISCHARGED, reason, 0);
        }

        private void emit(FireOutcome outcome, FireReason reason, int count) {
            sequence++;
            pending.add(new FireReceipt(stationKey, generation, sequence, gameTime,
                    outcome, reason, count, confirmedTotal));
        }
    }
}
