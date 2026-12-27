package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.firecontrol.compat.sablelife.SableLifeTargetSource;
import com.combatwalkers.firecontrol.model.AssistAimState;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.model.PilotAimInput;
import com.combatwalkers.firecontrol.track.AssistAimTracker;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.sablelife.SableLife;
import dev.sablelife.heart.HeartBlockEntity;
import dev.sablelife.heart.HeartState;
import dev.sablelife.ownership.BodyOwnership;
import dev.sablelife.ownership.LoadedCoreIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Optional runtime verification for the SableLife bridge. When SableLife is
 * not installed the test succeeds as a no-op; the GameTest development classpath
 * includes it so the live-core path is exercised in this project.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SableLifeAssistGameTests {
    private SableLifeAssistGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    @GameTest(template = "chair_test", batch = "assist_aim")
    public static void sableLifeCoreIsSelectedAsAssistTarget(GameTestHelper h) {
        if (!SableLifeTargetSource.isAvailable()) {
            h.succeed();
            return;
        }
        ServerLevel level = h.getLevel();
        for (int x = 0; x <= 4; x++) {
            for (int y = 1; y <= 4; y++) {
                for (int z = 0; z <= 4; z++) {
                    level.setBlockAndUpdate(h.absolutePos(new BlockPos(x, y, z)),
                            Blocks.AIR.defaultBlockState());
                }
            }
        }
        BlockPos heartPos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlockAndUpdate(heartPos, SableLife.HEART.get().defaultBlockState());
        if (!(level.getBlockEntity(heartPos) instanceof HeartBlockEntity heart)) {
            h.fail("SableLife heart block entity did not place");
            return;
        }
        heart.health().activate();
        LoadedCoreIndex.observe(heart);
        BodyOwnership.get(level).bind(heartPos, heart.creatureId());
        if (heart.health().state() != HeartState.ALIVE) {
            h.fail("SableLife test heart was not activated: " + heart.health().state());
            return;
        }

        Vec3 origin = Vec3.atCenterOf(h.absolutePos(new BlockPos(0, 2, 2)));
        Vec3 look = Vec3.atCenterOf(heartPos).subtract(origin).normalize();
        TestWalkerCore observer = new TestWalkerCore(h.absolutePos(new BlockPos(4, 1, 4)));
        observer.setLevel(level);
        AssistAimTracker tracker = new AssistAimTracker();
        AssistAimState state = tracker.update(level, observer,
                new PilotAimInput(origin, look, null, level.getGameTime()));
        if (state == null || tracker.lockedKey() == null
                || tracker.lockedKey().kind() != AssistTargetKind.SABLELIFE
                || !tracker.lockedKey().id().equals(heart.creatureId())) {
            h.fail("SableLife life core was not selected as an assist target: "
                    + (tracker.lockedKey() == null ? "no lock" : tracker.lockedKey())
                    + " expected=" + heart.creatureId());
            return;
        }
        if (!state.bounds().contains(heart.getBlockPos().getCenter())) {
            h.fail("SableLife target bounds do not contain the life core: " + state.bounds());
            return;
        }
        h.succeed();
    }
}
