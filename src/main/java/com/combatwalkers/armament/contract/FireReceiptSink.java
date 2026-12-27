package com.combatwalkers.armament.contract;

/**
 * Per-station synchronous callback used by adapters while executing a tick.
 * Implementations stamp server-owned stream identity and sequence numbers.
 * The no-op sink keeps direct adapter calls and legacy tests silent unless a
 * coordinator explicitly subscribed them to receipts.
 */
public interface FireReceiptSink {
    FireReceiptSink NOOP = new FireReceiptSink() {
        @Override
        public void confirmed(int shots) {
        }

        @Override
        public void submittedUnconfirmed() {
        }

        @Override
        public void notDischarged(FireReason reason) {
        }
    };

    /** Reports one or more discharges actually observed in the native path. */
    void confirmed(int shots);

    /** Reports a native call whose actual discharge could not be observed. */
    void submittedUnconfirmed();

    /** Reports a native attempt that returned without discharging a projectile. */
    void notDischarged(FireReason reason);
}
