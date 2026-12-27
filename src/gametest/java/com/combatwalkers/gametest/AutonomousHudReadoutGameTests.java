package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.ArmamentReadout;
import com.combatwalkers.armament.contract.BallisticDiagnostic;
import com.combatwalkers.armament.contract.BallisticResolution;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionStatus;
import com.combatwalkers.armament.contract.StationFireControlReadout;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import com.combatwalkers.network.CombatWalkerArmamentHudPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Read-only HUD fire-control readout tests (§14.9): pure wire round-trip and
 * bounds, enum-to-translation-key mapping (no localized server text), and the
 * station-field projection. Client OpenGL layout is intentionally not tested
 * here.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AutonomousHudReadoutGameTests {
    private static final String HUD = CombatWalkerArmamentHudPayload.HUD_PREFIX;

    private AutonomousHudReadoutGameTests() {
    }

    @GameTest(template = "chair_test", batch = "autonomous_hud")
    public static void fireControlReadoutRoundTripsAndMapsServerEnumsToKeys(GameTestHelper h) {
        BlockPos chairPos = new BlockPos(4, 5, 6);
        StationReadout autoStation = new StationReadout("cbc_mount:20", HUD + "cannon.autocannon.cast_iron",
                List.of("2"), TriggerGroup.AUTONOMOUS_1, ActivationMode.TOGGLE, false);
        StationReadout followStation = new StationReadout("cbc_mount:10", HUD + "cannon.cannon.bronze",
                List.of("5"), TriggerGroup.SECONDARY, ActivationMode.HOLD, true);
        StationFireControlReadout blocked = new StationFireControlReadout("cbc_mount:20",
                HUD + "cannon.autocannon.cast_iron", List.of("2"), AimSource.AUTONOMOUS,
                TriggerGroup.AUTONOMOUS_1, ActivationMode.TOGGLE, true, ExecutionStatus.BLOCKED,
                ExecutionReason.LINE_OF_SIGHT_BLOCKED, AssistTargetKind.LIVING, "entity.minecraft.cow",
                SharedTrackTable.State.OBSERVED);
        StationFireControlReadout active = new StationFireControlReadout("cbc_mount:10",
                HUD + "cannon.cannon.bronze", List.of("5"), AimSource.FOLLOW_MOUSE,
                TriggerGroup.SECONDARY, ActivationMode.HOLD, true, ExecutionStatus.ACTIVE,
                ExecutionReason.NONE, null, "", null);
        ArmamentReadout readout = new ArmamentReadout(List.of(autoStation, followStation),
                List.of(blocked, active));

        if (!blocked.hasTarget() || active.hasTarget()
                || !blocked.equals(readout.fireControlFor("cbc_mount:20"))
                || readout.fireControlFor("missing") != null) {
            h.fail("fire-control readout must carry target fields independently of legacy followers: " + readout);
            return;
        }
        CombatWalkerArmamentHudPayload payload = CombatWalkerArmamentHudPayload.snapshot(
                chairPos, null, null, null, readout);
        if (!payload.active() || !payload.fireControl().equals(List.of(blocked, active))
                || !payload.followRight().equals(List.of(followStation))
                || !payload.followLeft().isEmpty()) {
            h.fail("HUD snapshot must publish the server fire-control readouts and keep follower filtering: "
                    + payload);
            return;
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerArmamentHudPayload.STREAM_CODEC.encode(buf, payload);
        CombatWalkerArmamentHudPayload decoded = CombatWalkerArmamentHudPayload.STREAM_CODEC.decode(buf);
        if (buf.readableBytes() != 0 || !decoded.equals(payload)
                || !decoded.fireControl().get(0).equals(blocked)) {
            h.fail("fire-control HUD payload did not survive the wire round-trip: " + decoded);
            return;
        }

        // Enum -> translation key mapping only; the server never sends localized text.
        if (!CombatWalkerArmamentHudPayload.fireControlStatusKey(blocked)
                .equals(HUD + "fire_reason.line_of_sight_blocked")
                || !CombatWalkerArmamentHudPayload.fireControlStatusKey(active)
                .equals(HUD + "fire_status.active")
                || !CombatWalkerArmamentHudPayload.fireControlAimLabelKey(AimSource.AUTONOMOUS)
                .equals(HUD + "aim_source.autonomous")
                || !CombatWalkerArmamentHudPayload.fireControlAimLabelKey(AimSource.FOLLOW_MOUSE)
                .equals(HUD + "aim_source.follow_mouse")
                || !CombatWalkerArmamentHudPayload.fireControlTriggerLabelKey(TriggerGroup.PRIMARY)
                .equals("gui.letitwalk_combat_walkers.weapon_proxy.cannon_mode.follow_left")
                || !CombatWalkerArmamentHudPayload.fireControlTriggerLabelKey(TriggerGroup.FIRE_2)
                .equals("gui.letitwalk_combat_walkers.weapon_proxy.cannon_mode.fire_group_2")
                || !CombatWalkerArmamentHudPayload.fireControlTrackLabelKey(SharedTrackTable.State.OBSERVED)
                .equals(HUD + "track.observed")
                || !CombatWalkerArmamentHudPayload.fireControlTrackLabelKey(SharedTrackTable.State.PREDICTED)
                .equals(HUD + "track.predicted")
                || !CombatWalkerArmamentHudPayload.fireControlTrackLabelKey(null).equals(HUD + "track.none")) {
            h.fail("fire-control server enum did not map to the expected translation keys");
            return;
        }
        for (BallisticResolution resolution : BallisticResolution.values()) {
            if (!CombatWalkerArmamentHudPayload.fireControlBallisticLabelKey(resolution)
                    .equals(HUD + "ballistic." + resolution.name().toLowerCase(Locale.ROOT))) {
                h.fail("ballistic resolution must map to its server-neutral translation key: " + resolution);
                return;
            }
        }
        BallisticDiagnostic blankDiagnostic = new BallisticDiagnostic(BallisticResolution.NO_PROJECTILE,
                "createbigcannons:autocannon_cartridge");
        StationFireControlReadout unresolved = new StationFireControlReadout("cbc_mount:20",
                HUD + "cannon.autocannon.cast_iron", List.of("2"), AimSource.AUTONOMOUS,
                TriggerGroup.AUTONOMOUS_1, ActivationMode.TOGGLE, true, ExecutionStatus.BLOCKED,
                ExecutionReason.BALLISTICS_UNRESOLVED, AssistTargetKind.LIVING, "entity.minecraft.cow",
                SharedTrackTable.State.OBSERVED, blankDiagnostic);
        CombatWalkerArmamentHudPayload diagnosticPayload = CombatWalkerArmamentHudPayload.snapshot(
                chairPos, null, null, null, new ArmamentReadout(List.of(autoStation), List.of(unresolved)));
        FriendlyByteBuf diagnosticBuf = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerArmamentHudPayload.STREAM_CODEC.encode(diagnosticBuf, diagnosticPayload);
        CombatWalkerArmamentHudPayload diagnosticDecoded =
                CombatWalkerArmamentHudPayload.STREAM_CODEC.decode(diagnosticBuf);
        if (diagnosticBuf.readableBytes() != 0 || !diagnosticDecoded.equals(diagnosticPayload)
                || !diagnosticDecoded.fireControl().get(0).equals(unresolved)
                || !CombatWalkerArmamentHudPayload.fireControlStatusKey(unresolved)
                .equals(HUD + "fire_reason.ballistics_unresolved")) {
            h.fail("ballistic diagnostic did not survive the HUD wire round-trip or changed the primary reason: "
                    + diagnosticDecoded);
            return;
        }
        Component detail = CombatWalkerArmamentHudPayload.fireControlBallisticDetail(unresolved);
        StationFireControlReadout noRound = new StationFireControlReadout("cbc_mount:20",
                HUD + "cannon.autocannon.cast_iron", List.of("2"), AimSource.AUTONOMOUS,
                TriggerGroup.AUTONOMOUS_1, ActivationMode.TOGGLE, true, ExecutionStatus.BLOCKED,
                ExecutionReason.BALLISTICS_UNRESOLVED, AssistTargetKind.LIVING, "entity.minecraft.cow",
                SharedTrackTable.State.OBSERVED, new BallisticDiagnostic(BallisticResolution.SOLVER_NOT_CONVERGED));
        Component labelOnly = CombatWalkerArmamentHudPayload.fireControlBallisticDetail(noRound);
        StationFireControlReadout hiddenByAdmission = new StationFireControlReadout("cbc_mount:20",
                HUD + "cannon.autocannon.cast_iron", List.of("2"), AimSource.AUTONOMOUS,
                TriggerGroup.AUTONOMOUS_1, ActivationMode.TOGGLE, false, ExecutionStatus.BLOCKED,
                ExecutionReason.BALLISTICS_UNRESOLVED, null, "", null, blankDiagnostic);
        if (detail == null || !translationKey(detail).equals(HUD + "ballistic.detail")
                || !translationKey(CombatWalkerArmamentHudPayload.fireControlDisplayName(unresolved))
                .equals(HUD + "cannon.autocannon.cast_iron")
                || labelOnly == null
                || !translationKey(labelOnly).equals(HUD + "ballistic.solver_not_converged")
                || CombatWalkerArmamentHudPayload.fireControlBallisticDetail(blocked) != null
                || CombatWalkerArmamentHudPayload.fireControlBallisticDetail(hiddenByAdmission) != null) {
            h.fail("ballistic detail must be a pure localized explanation only for an admitted unresolved reason: "
                    + detail + " / " + labelOnly);
            return;
        }
        StationFireControlReadout notAdmitted = new StationFireControlReadout("cbc_mount:20",
                HUD + "cannon.autocannon.cast_iron", List.of("2"), AimSource.AUTONOMOUS,
                TriggerGroup.AUTONOMOUS_1, ActivationMode.TOGGLE, false, ExecutionStatus.IDLE,
                ExecutionReason.SAFETY_LOCKED, null, "", null);
        if (!CombatWalkerArmamentHudPayload.fireControlStatusKey(notAdmitted)
                .equals(HUD + "fire_reason.admission_denied")) {
            h.fail("a non-admitted station must report the server-side admission reason first");
            return;
        }
        Component targetName = CombatWalkerArmamentHudPayload.fireControlTargetName(blocked);
        Component noTarget = CombatWalkerArmamentHudPayload.fireControlTargetName(active);
        Component stationName = CombatWalkerArmamentHudPayload.fireControlDisplayName(blocked);
        if (!translationKey(targetName).equals("entity.minecraft.cow")
                || !translationKey(noTarget).equals(HUD + "target.none")
                || !translationKey(stationName).equals(HUD + "cannon.autocannon.cast_iron")
                || !CombatWalkerArmamentHudPayload.fireControlTargetKindLabelKey(AssistTargetKind.SABLELIFE)
                .equals(HUD + "target_kind.sablelife")) {
            h.fail("target/station display components must stay pure translation keys: "
                    + translationKey(targetName) + " / " + translationKey(noTarget) + " / "
                    + translationKey(stationName));
            return;
        }

        // INACTIVE clears the new section too.
        CombatWalkerArmamentHudPayload inactive = new CombatWalkerArmamentHudPayload(false, chairPos,
                CombatWalkerArmamentHudPayload.HandAmmo.EMPTY_SLOT,
                CombatWalkerArmamentHudPayload.HandAmmo.EMPTY_SLOT, List.of(), List.of(), List.of(blocked));
        if (!inactive.fireControl().isEmpty() || !inactive.equals(CombatWalkerArmamentHudPayload.INACTIVE)) {
            h.fail("an inactive armament HUD payload must not carry fire-control readouts");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "autonomous_hud")
    public static void fireControlPayloadBoundsStringsAndStationCount(GameTestHelper h) {
        BlockPos chairPos = new BlockPos(1, 2, 3);
        StationFireControlReadout oversized = new StationFireControlReadout("s".repeat(300), "k".repeat(300),
                List.of("4"), AimSource.AUTONOMOUS, TriggerGroup.AUTONOMOUS_4, ActivationMode.TOGGLE, true,
                ExecutionStatus.BLOCKED, ExecutionReason.ELEVATION_OUT_OF_RANGE, AssistTargetKind.COMBAT_WALKER,
                "t".repeat(StationFireControlReadout.MAX_TARGET_NAME_KEY_LENGTH),
                SharedTrackTable.State.PREDICTED,
                new BallisticDiagnostic(BallisticResolution.UNVERIFIED_FLIGHT_MODEL,
                        "r".repeat(StationFireControlReadout.MAX_TARGET_NAME_KEY_LENGTH)));
        List<StationFireControlReadout> many = new ArrayList<>();
        for (int i = 0; i < CombatWalkerArmamentHudPayload.MAX_FIRE_CONTROL_STATIONS + 3; i++) {
            many.add(new StationFireControlReadout("cbc_mount:" + i, HUD + "cannon.autocannon.steel",
                    List.of("3"), AimSource.AUTONOMOUS, TriggerGroup.AUTONOMOUS_1, ActivationMode.TOGGLE,
                    true, ExecutionStatus.ACTIVE, ExecutionReason.NONE, null, "", null));
        }
        CombatWalkerArmamentHudPayload payload = new CombatWalkerArmamentHudPayload(true, chairPos,
                CombatWalkerArmamentHudPayload.HandAmmo.EMPTY_SLOT, CombatWalkerArmamentHudPayload.HandAmmo.EMPTY_SLOT,
                List.of(), List.of(), many);
        if (payload.fireControl().size() != CombatWalkerArmamentHudPayload.MAX_FIRE_CONTROL_STATIONS) {
            h.fail("fire-control payload must cap the station count at "
                    + CombatWalkerArmamentHudPayload.MAX_FIRE_CONTROL_STATIONS + ", got " + payload.fireControl().size());
            return;
        }
        CombatWalkerArmamentHudPayload bounded = new CombatWalkerArmamentHudPayload(true, chairPos,
                CombatWalkerArmamentHudPayload.HandAmmo.EMPTY_SLOT, CombatWalkerArmamentHudPayload.HandAmmo.EMPTY_SLOT,
                List.of(), List.of(), List.of(oversized));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        CombatWalkerArmamentHudPayload.STREAM_CODEC.encode(buf, bounded);
        CombatWalkerArmamentHudPayload decoded = CombatWalkerArmamentHudPayload.STREAM_CODEC.decode(buf);
        StationFireControlReadout station = decoded.fireControl().get(0);
        if (buf.readableBytes() != 0
                || station.stationKey().getBytes(StandardCharsets.UTF_8).length
                > CombatWalkerArmamentHudPayload.MAX_STATION_KEY_BYTES
                || station.nameKey().getBytes(StandardCharsets.UTF_8).length
                > CombatWalkerArmamentHudPayload.MAX_NAME_KEY_BYTES
                || station.targetNameKey().getBytes(StandardCharsets.UTF_8).length
                > CombatWalkerArmamentHudPayload.MAX_NAME_KEY_BYTES
                || station.aimSource() != AimSource.AUTONOMOUS
                || station.triggerGroup() != TriggerGroup.AUTONOMOUS_4
                || station.status() != ExecutionStatus.BLOCKED
                || station.reason() != ExecutionReason.ELEVATION_OUT_OF_RANGE
                || station.targetKind() != AssistTargetKind.COMBAT_WALKER
                || station.trackState() != SharedTrackTable.State.PREDICTED
                || station.ballisticDiagnostic() == null
                || station.ballisticDiagnostic().resolution() != BallisticResolution.UNVERIFIED_FLIGHT_MODEL
                || station.ballisticDiagnostic().roundId().getBytes(StandardCharsets.UTF_8).length
                > CombatWalkerArmamentHudPayload.MAX_BALLISTIC_ROUND_ID_BYTES) {
            h.fail("fire-control string/station bounds or enum round-trip failed: " + station);
            return;
        }
        h.succeed();
    }

    private static String translationKey(Component component) {
        return component.getContents() instanceof TranslatableContents translatable
                ? translatable.getKey() : "<literal:" + component.getString() + ">";
    }
}
