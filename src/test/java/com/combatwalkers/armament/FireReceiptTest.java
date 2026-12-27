package com.combatwalkers.armament;

import com.combatwalkers.armament.contract.FireOutcome;
import com.combatwalkers.armament.contract.FireReason;
import com.combatwalkers.armament.contract.FireReceipt;
import com.combatwalkers.armament.contract.FireReceiptSink;
import com.combatwalkers.armament.compat.createbigcannons.CbcNativeFireAttempt;
import com.combatwalkers.armament.runtime.FireReceiptCollector;
import com.combatwalkers.network.FireReceiptReassembler;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FireReceiptTest {
    @Test
    void collectorSeparatesObservedDischargesFromUnconfirmedAttempts() {
        FireReceiptCollector collector = new FireReceiptCollector();
        FireReceiptSink sink = collector.sinkFor("cbc_mount:7", 120);
        sink.confirmed(1);
        sink.submittedUnconfirmed();
        sink.notDischarged(FireReason.NATIVE_REJECTED);
        sink.confirmed(2);

        List<FireReceipt> events = collector.drain();
        assertEquals(4, events.size());
        assertEquals(List.of(1L, 2L, 3L, 4L),
                events.stream().map(FireReceipt::sequence).toList());
        assertEquals(List.of(FireOutcome.CONFIRMED, FireOutcome.SUBMITTED_UNCONFIRMED,
                        FireOutcome.NOT_DISCHARGED, FireOutcome.CONFIRMED),
                events.stream().map(FireReceipt::outcome).toList());
        assertEquals(List.of(1, 0, 0, 2), events.stream().map(FireReceipt::count).toList());
        assertEquals(List.of(1L, 1L, 1L, 3L),
                events.stream().map(FireReceipt::confirmedTotal).toList());
        assertEquals(List.of(FireReason.NONE, FireReason.NONE, FireReason.NATIVE_REJECTED, FireReason.NONE),
                events.stream().map(FireReceipt::reason).toList());
        assertTrue(events.stream().allMatch(event -> event.generation() == collector.generation()));
        assertTrue(collector.drain().isEmpty());
    }

    @Test
    void clearedCollectorStartsANewStreamGeneration() {
        FireReceiptCollector collector = new FireReceiptCollector();
        long firstGeneration = collector.generation();
        collector.sinkFor("hand_left", 1).confirmed(1);
        assertEquals(1, collector.drain().size());

        collector.clear();
        assertNotEquals(firstGeneration, collector.generation());
        collector.sinkFor("hand_left", 2).confirmed(1);
        FireReceipt next = collector.drain().get(0);
        assertEquals(1L, next.sequence());
        assertEquals(1L, next.confirmedTotal());
        assertEquals(collector.generation(), next.generation());
    }

    @Test
    void invalidCountsAndReasonsCannotBeReceivedAsConfirmedShots() {
        FireReceiptCollector collector = new FireReceiptCollector();
        FireReceiptSink sink = collector.sinkFor("hand_left", 1);
        assertThrows(IllegalArgumentException.class, () -> sink.confirmed(0));
        assertThrows(IllegalArgumentException.class, () -> sink.notDischarged(FireReason.NONE));
        assertTrue(collector.drain().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new FireReceipt(
                "hand_left", 1L, 1L, 1L, FireOutcome.CONFIRMED, FireReason.NONE, 0, 0L));
        assertThrows(IllegalArgumentException.class, () -> new FireReceipt(
                "hand_left", 1L, 1L, 1L, FireOutcome.SUBMITTED_UNCONFIRMED, FireReason.NONE, 1, 1L));
    }

    @Test
    void reassemblerDeduplicatesAndUsesAuthoritativeCumulativeTotal() {
        FireReceiptCollector collector = new FireReceiptCollector();
        FireReceiptSink sink = collector.sinkFor("cbc_mount:7", 10);
        sink.confirmed(1);
        sink.submittedUnconfirmed();
        sink.confirmed(3);
        List<FireReceipt> batch = collector.drain();

        FireReceiptReassembler re = new FireReceiptReassembler();
        FireReceiptReassembler.ApplyResult applied = re.apply(41L, batch);
        assertEquals(3, applied.applied());
        assertEquals(0, applied.duplicatesOrStale());
        assertFalse(applied.gap());
        assertEquals(4L, re.confirmedTotal("cbc_mount:7"));
        assertEquals(3L, re.lastSequence("cbc_mount:7"));

        // Duplicate and older events are ignored, never added again.
        FireReceiptReassembler.ApplyResult duplicate = re.apply(41L, batch);
        assertEquals(0, duplicate.applied());
        assertEquals(3, duplicate.duplicatesOrStale());
        assertEquals(4L, re.confirmedTotal("cbc_mount:7"));

        // Packet loss: cumulative count jumps from 4 to 6. The count is
        // reconciled from the server total, while the gap is still reported.
        FireReceipt later = new FireReceipt("cbc_mount:7", collector.generation(), 5L, 20L,
                FireOutcome.CONFIRMED, FireReason.NONE, 1, 6L);
        FireReceiptReassembler.ApplyResult gap = re.apply(41L, List.of(later));
        assertEquals(1, gap.applied());
        assertTrue(gap.gap());
        assertTrue(re.requiresResync());
        assertEquals(6L, re.confirmedTotal("cbc_mount:7"));
        assertEquals(5L, re.lastSequence("cbc_mount:7"));
    }

    @Test
    void newSessionEpochResetsCursorAndOldEpochIsIgnored() {
        FireReceiptReassembler re = new FireReceiptReassembler();
        FireReceipt first = new FireReceipt("hand_right", 9L, 1L, 5L,
                FireOutcome.CONFIRMED, FireReason.NONE, 1, 1L);
        assertEquals(1, re.apply(12L, List.of(first)).applied());
        assertEquals(0, re.apply(11L, List.of(first)).applied());
        assertEquals(12L, re.epoch());

        FireReceipt restarted = new FireReceipt("hand_right", 10L, 1L, 1L,
                FireOutcome.CONFIRMED, FireReason.NONE, 1, 1L);
        assertFalse(re.apply(13L, List.of(restarted)).gap());
        assertEquals(13L, re.epoch());
        assertEquals(1L, re.confirmedTotal("hand_right"));
    }

    @Test
    void nativeEvidenceCountsOnlyAcceptedProjectilesNotCasingsOrRejectedAdds() {
        long before = CbcNativeFireAttempt.acceptedProjectileAdds();
        CbcNativeFireAttempt.observeEntityAdd(false, true); // spent shell / ordinary entity
        CbcNativeFireAttempt.observeEntityAdd(true, false); // rejected projectile
        assertEquals(0L, CbcNativeFireAttempt.acceptedProjectileAdds() - before);
        CbcNativeFireAttempt.observeEntityAdd(true, true);
        assertEquals(1L, CbcNativeFireAttempt.acceptedProjectileAdds() - before);
    }

}
