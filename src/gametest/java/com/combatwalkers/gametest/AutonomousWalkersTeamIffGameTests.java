package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.policy.ActiveCombatWalkerPilotResolver;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.mojang.authlib.GameProfile;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Autonomous IFF for crewed combat walkers: a walker whose actual seated
 * control-chair pilot shares the firing pilot's scoreboard team is excluded.
 * With combat-walker locking explicitly enabled, crewless walkers, unteamed
 * pilots, other-team pilots and unrelated walker pilots stay engageable.
 * Crosshair aim assist does not apply the autonomous-only team rule.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AutonomousWalkersTeamIffGameTests {
    private AutonomousWalkersTeamIffGameTests() {
    }

    private static final class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    @Nullable
    private static ControlChairBlockEntity placeLinkedChair(ServerLevel level, BlockPos pos, UUID walkerId) {
        level.setBlockAndUpdate(pos, ModRegistry.CONTROL_CHAIR.get().defaultBlockState());
        if (level.getBlockEntity(pos) instanceof ControlChairBlockEntity chair) {
            chair.linkedWalker = walkerId;
            chair.setChanged();
            return chair;
        }
        return null;
    }

    @Nullable
    private static ControlChairSeatEntity placeSeat(ServerLevel level, BlockPos chairPos) {
        ControlChairSeatEntity seat = new ControlChairSeatEntity(ModRegistry.CONTROL_CHAIR_SEAT.get(), level);
        seat.setChairPos(chairPos);
        Vec3 center = Vec3.atCenterOf(chairPos);
        seat.setPos(center.x, center.y + ControlChairSeatEntity.SEAT_Y_OFFSET, center.z);
        return level.addFreshEntity(seat) ? seat : null;
    }

    @GameTest(template = "chair_test", batch = "autonomous_walker_team_iff")
    public static void autonomousExcludesOnlyWalkersWhoseActualSeatedPilotIsTeammate(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos targetChairPos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos otherChairPos = h.absolutePos(new BlockPos(3, 1, 1));
        UUID selfWalkerId = UUID.randomUUID();
        UUID targetWalkerId = UUID.randomUUID();
        UUID otherWalkerId = UUID.randomUUID();
        ControlChairBlockEntity targetChair = placeLinkedChair(level, targetChairPos, targetWalkerId);
        ControlChairBlockEntity otherChair = placeLinkedChair(level, otherChairPos, otherWalkerId);
        ControlChairSeatEntity targetSeat = placeSeat(level, targetChairPos);
        ControlChairSeatEntity otherSeat = placeSeat(level, otherChairPos);
        if (targetChair == null || otherChair == null || targetSeat == null || otherSeat == null) {
            h.fail("could not prepare two real control chairs and seats for autonomous team IFF");
            return;
        }
        TestWalkerCore self = new TestWalkerCore(h.absolutePos(new BlockPos(4, 1, 4)));
        self.setLevel(level);

        SeatedTestPlayer ownPilot = new SeatedTestPlayer(level,
                new GameProfile(UUID.randomUUID(), "iff-own-pilot"));
        SeatedTestPlayer targetPilot = new SeatedTestPlayer(level,
                new GameProfile(UUID.randomUUID(), "iff-target-pilot"));
        SeatedTestPlayer otherPilot = new SeatedTestPlayer(level,
                new GameProfile(UUID.randomUUID(), "iff-other-pilot"));
        otherPilot.setReportedVehicle(otherSeat);
        targetPilot.setReportedVehicle(targetSeat);

        Scoreboard board = level.getScoreboard();
        PlayerTeam red = board.addPlayerTeam("cbw_iff_red");
        PlayerTeam blue = board.addPlayerTeam("cbw_iff_blue");
        String redName = red.getName();
        String blueName = blue.getName();
        board.addPlayerToTeam(ownPilot.getScoreboardName(), red);
        board.addPlayerToTeam(targetPilot.getScoreboardName(), red);
        board.addPlayerToTeam(otherPilot.getScoreboardName(), red);

        EngagementPolicy policy = new EngagementPolicy(false, true, false, true);
        AssistTargetKey targetKey = new AssistTargetKey(AssistTargetKind.COMBAT_WALKER, targetWalkerId);
        List<Player> candidates = List.of(ownPilot, targetPilot, otherPilot);

        // No fire-control packet or authenticated-pilot binding is needed: a
        // teammate merely sitting in the target's linked chair is sufficient.
        if (ActiveCombatWalkerPilotResolver.findActivePilot(level, targetWalkerId, candidates) != targetPilot
                || policy.isEngageableForAutonomousAmong(level, self, null, redName, targetKey, candidates)) {
            h.fail("autonomous fire must exclude a target walker whose actual seated pilot is on the own team");
            return;
        }
        // Only autonomous allocation applies this extra rule; crosshair assist
        // keeps the original combat-walker whitelist for the same target.
        if (!policy.isEngageable(level, self, null, redName, targetKey)) {
            h.fail("combat-walker crosshair policy must remain unchanged by the autonomous-only team rule");
            return;
        }

        board.removePlayerFromTeam(targetPilot.getScoreboardName());
        board.addPlayerToTeam(targetPilot.getScoreboardName(), blue);
        if (ActiveCombatWalkerPilotResolver.findActivePilot(level, targetWalkerId, candidates) != targetPilot
                || !policy.isEngageableForAutonomousAmong(level, self, null, redName, targetKey, candidates)) {
            h.fail("a target walker piloted by another team must stay engageable");
            return;
        }

        board.removePlayerFromTeam(targetPilot.getScoreboardName());
        if (!policy.isEngageableForAutonomousAmong(level, self, null, redName, targetKey, candidates)) {
            h.fail("a target walker whose seated pilot has no scoreboard team must stay engageable");
            return;
        }

        board.addPlayerToTeam(targetPilot.getScoreboardName(), red);
        if (!policy.isEngageableForAutonomousAmong(level, self, null, null, targetKey, candidates)) {
            h.fail("team exclusion must not trigger when the firing walker has no active pilot team");
            return;
        }

        // A teammate seated in a different walker's chair must not shield this
        // target: the chair-to-walker link has to match the target's walker id.
        targetPilot.setReportedVehicle(null);
        if (ActiveCombatWalkerPilotResolver.findActivePilot(level, targetWalkerId, candidates) != null
                || !policy.isEngageableForAutonomousAmong(level, self, null, redName, targetKey, candidates)) {
            h.fail("unrelated seated teammate must not suppress an uncrewed target walker: resolved="
                    + ActiveCombatWalkerPilotResolver.findActivePilot(level, targetWalkerId, candidates));
            return;
        }
        // The same player sitting in another walker's linked chair must not be
        // attributed to the target walker.
        targetPilot.setReportedVehicle(otherSeat);
        if (ActiveCombatWalkerPilotResolver.findActivePilot(level, targetWalkerId, candidates) != null
                || !policy.isEngageableForAutonomousAmong(level, self, null, redName, targetKey, candidates)) {
            h.fail("another walker's seated pilot must not be attributed to the target");
            return;
        }

        targetPilot.setReportedVehicle(null);
        otherPilot.setReportedVehicle(null);
        targetSeat.discard();
        otherSeat.discard();
        h.succeed();
    }
}
