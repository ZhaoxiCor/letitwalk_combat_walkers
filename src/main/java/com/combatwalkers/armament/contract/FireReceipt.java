package com.combatwalkers.armament.contract;

import java.util.Objects;

/**
 * Server-authored event describing what happened to a fire attempt. It is
 * transient presentation/diagnostic data, never persistence and never an
 * instruction that may mutate authoritative weapon state on a client.
 *
 * @param stationKey      stable logical station id
 * @param generation      id of this server receipt stream; changes on reattach
 * @param sequence        monotonically increasing event sequence within the stream
 * @param gameTime        server game time at which the outcome was observed
 * @param outcome         confirmed, submitted-unconfirmed or not discharged
 * @param reason          bounded detail for a non-confirmed outcome
 * @param count           confirmed discharges represented by this event (0 otherwise)
 * @param confirmedTotal  cumulative confirmed discharges in this stream
 */
public record FireReceipt(String stationKey, long generation, long sequence, long gameTime,
                          FireOutcome outcome, FireReason reason, int count, long confirmedTotal) {
    public static final int MAX_STATION_KEY_LENGTH = 128;
    public static final int MAX_CONFIRMED_COUNT_PER_RECEIPT = 1024;

    public FireReceipt {
        Objects.requireNonNull(stationKey, "stationKey");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(reason, "reason");
        if (stationKey.isEmpty() || stationKey.length() > MAX_STATION_KEY_LENGTH) {
            throw new IllegalArgumentException("invalid receipt station key length: " + stationKey.length());
        }
        if (generation <= 0L || sequence <= 0L) {
            throw new IllegalArgumentException("receipt generation and sequence must be positive");
        }
        if (gameTime < 0L || confirmedTotal < 0L
                || count < 0 || count > MAX_CONFIRMED_COUNT_PER_RECEIPT) {
            throw new IllegalArgumentException("invalid receipt counters");
        }
        if (count > confirmedTotal) {
            throw new IllegalArgumentException("confirmed count exceeds cumulative total");
        }
        if (outcome == FireOutcome.CONFIRMED) {
            if (count <= 0 || reason != FireReason.NONE) {
                throw new IllegalArgumentException("confirmed receipts need a positive count and no failure reason");
            }
        } else if (count != 0) {
            throw new IllegalArgumentException("non-confirmed receipts cannot claim discharges");
        } else if (outcome == FireOutcome.NOT_DISCHARGED && reason == FireReason.NONE) {
            throw new IllegalArgumentException("not-discharged receipts need a reason");
        }
    }

    public boolean confirmed() {
        return outcome == FireOutcome.CONFIRMED;
    }
}
