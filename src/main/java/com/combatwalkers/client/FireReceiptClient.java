package com.combatwalkers.client;

import com.combatwalkers.network.CombatWalkerFireReceiptPayload;
import com.combatwalkers.network.FireReceiptReassembler;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * Client-only receipt state. Presentation code may consume the reassembled
 * counters for immediate feedback, but this state is never written back to
 * weapon ammo, cooldowns, trigger latches or authorization.
 */
@OnlyIn(Dist.CLIENT)
public final class FireReceiptClient {
    private static final FireReceiptReassembler RECEIPTS = new FireReceiptReassembler();

    private FireReceiptClient() {
    }

    public static void handle(CombatWalkerFireReceiptPayload payload) {
        RECEIPTS.apply(payload.sessionEpoch(), payload.receipts());
    }

    public static long confirmedTotal(String stationKey) {
        return RECEIPTS.confirmedTotal(stationKey);
    }

    public static long epoch() {
        return RECEIPTS.epoch();
    }
}
