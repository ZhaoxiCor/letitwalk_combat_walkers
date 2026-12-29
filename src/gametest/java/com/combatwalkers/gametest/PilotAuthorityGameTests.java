package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.network.PilotAuthority;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PilotAuthorityGameTests {
    private PilotAuthorityGameTests() {
    }

    @GameTest(template = "chair_test", batch = "pilot_authority")
    public static void onlySeatedPilotCanChangeChairAndFloodIsThrottled(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pos = h.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(pos, ModRegistry.CONTROL_CHAIR.get().defaultBlockState());
        if (!(level.getBlockEntity(pos) instanceof ControlChairBlockEntity chair)) {
            h.fail("control chair block entity missing");
            return;
        }
        Vec3 chairCenter = Vec3.atCenterOf(pos);
        SeatedTestPlayer pilot = new SeatedTestPlayer(level, new GameProfile(UUID.randomUUID(), "authority-pilot"));
        SeatedTestPlayer bystander = new SeatedTestPlayer(level, new GameProfile(UUID.randomUUID(), "authority-bystander"));
        pilot.setPos(chairCenter.x, chairCenter.y, chairCenter.z);
        bystander.setPos(chairCenter.x, chairCenter.y, chairCenter.z);
        ControlChairSeatEntity seat = new ControlChairSeatEntity(ModRegistry.CONTROL_CHAIR_SEAT.get(), level);
        seat.setChairPos(pos);
        seat.setPos(chairCenter.x, chairCenter.y + ControlChairSeatEntity.SEAT_Y_OFFSET, chairCenter.z);
        if (!level.addFreshEntity(seat)) {
            h.fail("could not add control chair seat");
            return;
        }
        pilot.setReportedVehicle(seat);
        if (PilotAuthority.requireSeatedChair(level, pilot, pos) != chair
                || PilotAuthority.requireSeatedChair(level, pilot, pos.offset(1, 0, 0)) != null) {
            h.fail("seated-chair check must accept only the exact addressed chair");
            return;
        }
        if (PilotAuthority.requireSeatedChair(level, bystander, pos) != null) {
            h.fail("unseated bystander passed the seated-chair check");
            return;
        }

        // Bystander packets must not flip the persistent chair switches.
        if (PilotAuthority.applyChairConfig(bystander, pos, true) || chair.isFireControlUnlocked()
                || PilotAuthority.applyChairAimMode(bystander, pos, true) || chair.isAimAssistEnabled()
                || PilotAuthority.cycleRadarMode(bystander, pos)) {
            h.fail("bystander changed control-chair configuration");
            return;
        }
        // The same methods accept the actual rider for chair-local switches.
        if (!PilotAuthority.applyChairConfig(pilot, pos, true) || !chair.isFireControlUnlocked()) {
            h.fail("seated pilot could not change control-chair fire control");
            return;
        }
        // Aim assist and radar require their installed walker controllers; an
        // unlinked chair or a walker without the matching controller cannot
        // enable them. Turning aim assist off remains allowed.
        if (PilotAuthority.applyChairAimMode(pilot, pos, true) || chair.isAimAssistEnabled()
                || !PilotAuthority.applyChairAimMode(pilot, pos, false)
                || PilotAuthority.cycleRadarMode(pilot, pos)) {
            h.fail("chair enabled aim assist or cycled radar without the required linked walker controllers");
            return;
        }
        if (PilotAuthority.applyTrigger(bystander, pos, 0x3FF, false)
                || PilotAuthority.applyAim(bystander, pos, false, Vec3.ZERO)
                || PilotAuthority.applyControllerConfig(bystander, pos, true, false, true)
                || PilotAuthority.applyFaceActivation(bystander, pos, java.util.List.of())
                || PilotAuthority.applyRedstoneChannels(bystander, pos, java.util.List.of())) {
            h.fail("unseated bystander was accepted by a pilot/controller request");
            return;
        }

        // Burst budget: the first REQUEST_BURST requests are accepted immediately,
        // the next ones are dropped until the bucket refills.
        PilotAuthority.clearPlayer(pilot.getUUID());
        int accepted = 0;
        int rejected = 0;
        for (int i = 0; i < PilotAuthority.REQUEST_BURST + 20; i++) {
            if (PilotAuthority.applyChairAimMode(pilot, pos, false)) {
                accepted++;
            } else {
                rejected++;
            }
        }
        if (accepted != PilotAuthority.REQUEST_BURST || rejected != 20) {
            h.fail("per-player request budget mismatch: accepted=" + accepted + " rejected=" + rejected
                    + " burst=" + PilotAuthority.REQUEST_BURST);
            seat.discard();
            PilotAuthority.clearPlayer(pilot.getUUID());
            pilot.setReportedVehicle(null);
            return;
        }
        PilotAuthority.clearPlayer(pilot.getUUID());
        seat.discard();
        pilot.setReportedVehicle(null);
        h.succeed();
    }
}
