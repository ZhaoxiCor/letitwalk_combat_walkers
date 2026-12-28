package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.firecontrol.model.AssistAimState;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.model.PilotAimInput;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.combatwalkers.firecontrol.policy.TargetAffinity;
import com.combatwalkers.firecontrol.policy.TargetClassifier;
import com.combatwalkers.firecontrol.sensor.AssistTargetSensor;
import com.combatwalkers.firecontrol.sensor.TargetObservation;
import com.combatwalkers.firecontrol.track.AssistAimTracker;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ambient.Bat;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TargetingPolicyGameTests {
    private TargetingPolicyGameTests() {
    }

    private static final class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    private static <T extends Mob> T spawn(GameTestHelper h, T mob, Vec3 center) {
        mob.setNoAi(true);
        mob.setNoGravity(true);
        mob.setSilent(true);
        mob.setPos(center.x, center.y - mob.getBbHeight() / 2.0D, center.z);
        h.getLevel().addFreshEntity(mob);
        return mob;
    }

    @GameTest(template = "chair_test", batch = "targeting_policy")
    public static void defaultsIncludeHostilesAndNeutralsButExcludeFriendlyAndPlayers(GameTestHelper h) {
        if (CombatWalkersConfig.SPEC == null || !CombatWalkersConfig.SPEC.isLoaded()
                || CombatWalkersConfig.LOCK_PLAYERS.getDefault()
                || !CombatWalkersConfig.LOCK_NEUTRAL_MOBS.getDefault()
                || CombatWalkersConfig.LOCK_FRIENDLY_MOBS.getDefault()
                || CombatWalkersConfig.LOCK_COMBAT_WALKERS.getDefault()
                || CombatWalkersConfig.LOCK_PLAYERS.get()
                || !CombatWalkersConfig.LOCK_NEUTRAL_MOBS.get()
                || CombatWalkersConfig.LOCK_FRIENDLY_MOBS.get()
                || CombatWalkersConfig.LOCK_COMBAT_WALKERS.get()) {
            h.fail("targeting config must be loaded with lockPlayers=false, lockNeutralMobs=true, "
                    + "lockFriendlyMobs=false, lockCombatWalkers=false");
            return;
        }
        EngagementPolicy defaults = EngagementPolicy.fromConfig();
        if (defaults.allowsPlayers() || !defaults.allowsNeutral() || defaults.allowsFriendly()
                || defaults.allowsCombatWalkers()) {
            h.fail("default engagement policy must allow only neutral mobs among the opt-in categories: "
                    + defaults);
            return;
        }
        ServerLevel level = h.getLevel();
        TestWalkerCore core = new TestWalkerCore(h.absolutePos(new BlockPos(4, 1, 4)));
        core.setLevel(level);
        Vec3 origin = Vec3.atCenterOf(h.absolutePos(new BlockPos(0, 2, 2)));
        Vec3 look = new Vec3(1.0D, 0.0D, 0.0D);

        Cow cow = spawn(h, EntityType.COW.create(level), origin.add(3.0D, 0.0D, 0.0D));
        EnderMan enderman = spawn(h, EntityType.ENDERMAN.create(level), origin.add(2.0D, 0.0D, 2.0D));
        Pillager pillager = spawn(h, EntityType.PILLAGER.create(level), origin.add(2.0D, 0.0D, -2.0D));
        Wolf tamed = EntityType.WOLF.create(level);
        tamed.setTame(true, true);
        tamed.setOwnerUUID(UUID.randomUUID());
        spawn(h, tamed, origin.add(3.0D, 0.0D, 1.8D));
        Wolf wild = spawn(h, EntityType.WOLF.create(level), origin.add(3.0D, 0.0D, -1.8D));

        if (TargetClassifier.classify(cow) != TargetAffinity.FRIENDLY
                || TargetClassifier.classify(tamed) != TargetAffinity.FRIENDLY
                || TargetClassifier.classify(enderman) != TargetAffinity.NEUTRAL
                || TargetClassifier.classify(wild) != TargetAffinity.NEUTRAL
                || TargetClassifier.classify(pillager) != TargetAffinity.HOSTILE) {
            h.fail("vanilla target classification mismatch");
            return;
        }
        Player mockPlayer = h.makeMockPlayer(GameType.SURVIVAL);
        if (TargetClassifier.classify(mockPlayer) != TargetAffinity.PLAYER
                || TargetClassifier.classify(mockPlayer) == TargetAffinity.HOSTILE) {
            h.fail("players must always classify as PLAYER");
            return;
        }

        List<TargetObservation> observed = AssistTargetSensor.collect(level, core, origin, null, 32.0D);
        boolean sawPillager = observed.stream().anyMatch(o -> o.key().id().equals(pillager.getUUID()));
        boolean sawCow = observed.stream().anyMatch(o -> o.key().id().equals(cow.getUUID()));
        boolean sawEnderman = observed.stream().anyMatch(o -> o.key().id().equals(enderman.getUUID()));
        boolean sawTamed = observed.stream().anyMatch(o -> o.key().id().equals(tamed.getUUID()));
        boolean sawWild = observed.stream().anyMatch(o -> o.key().id().equals(wild.getUUID()));
        if (!sawPillager || !sawEnderman || !sawWild || sawCow || sawTamed) {
            h.fail("default sensor must see hostiles and neutrals but not friendly mobs: pillager=" + sawPillager
                    + " cow=" + sawCow + " enderman=" + sawEnderman
                    + " tamedWolf=" + sawTamed + " wildWolf=" + sawWild);
            return;
        }

        AssistAimTracker tracker = new AssistAimTracker();
        AssistAimState friendlyAim = tracker.update(level, core,
                new PilotAimInput(origin, cow.getBoundingBox().getCenter().subtract(origin).normalize(),
                        null, level.getGameTime()));
        if (friendlyAim != null || tracker.lockedKey() != null) {
            h.fail("default crosshair aim assist must not lock a cow: " + tracker.lockedKey());
            return;
        }
        AssistAimState hostileAim = tracker.update(level, core,
                new PilotAimInput(origin, pillager.getBoundingBox().getCenter().subtract(origin).normalize(),
                        null, level.getGameTime() + 1L));
        if (hostileAim == null || tracker.lockedKey() == null
                || !tracker.lockedKey().id().equals(pillager.getUUID())) {
            h.fail("default crosshair aim assist must still acquire a hostile pillager: " + tracker.lockedKey());
            return;
        }

        // The same sensor is used by autonomous scans; explicit policy values
        // prove each switch is independently configurable at runtime.
        boolean neutralDenied = AssistTargetSensor.collect(level, core, origin, null, 32.0D,
                new EngagementPolicy(false, false, false)).stream()
                .noneMatch(o -> o.key().id().equals(enderman.getUUID())); /* denied */
        boolean neutralOnly = AssistTargetSensor.collect(level, core, origin, null, 32.0D,
                new EngagementPolicy(false, true, false)).stream().anyMatch(o -> o.key().id().equals(enderman.getUUID()));
        boolean friendlyOnly = AssistTargetSensor.collect(level, core, origin, null, 32.0D,
                new EngagementPolicy(false, false, true)).stream().anyMatch(o -> o.key().id().equals(cow.getUUID()));
        boolean both = AssistTargetSensor.collect(level, core, origin, null, 32.0D,
                new EngagementPolicy(false, true, true)).stream().anyMatch(o -> o.key().id().equals(cow.getUUID()))
                && AssistTargetSensor.collect(level, core, origin, null, 32.0D,
                new EngagementPolicy(false, true, true)).stream().anyMatch(o -> o.key().id().equals(enderman.getUUID()));
        if (!neutralDenied || !neutralOnly || !friendlyOnly || !both
                || !new EngagementPolicy(true).allowsPlayers()) {
            h.fail("targeting switches must independently enable neutral/friendly/player locking: neutral="
                    + neutralOnly + " friendly=" + friendlyOnly + " both=" + both);
            return;
        }
        cow.discard();
        enderman.discard();
        pillager.discard();
        tamed.discard();
        wild.discard();
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "targeting_policy")
    public static void combatWalkerLockIsOptInForAimAssistAndAutonomousFire(GameTestHelper h) {
        if (CombatWalkersConfig.SPEC == null || !CombatWalkersConfig.SPEC.isLoaded()
                || CombatWalkersConfig.LOCK_COMBAT_WALKERS.get()) {
            h.fail("combat-walker lock test requires the loaded config default lockCombatWalkers=false");
            return;
        }
        ServerLevel level = h.getLevel();
        TestWalkerCore core = new TestWalkerCore(h.absolutePos(new BlockPos(4, 1, 4)));
        core.setLevel(level);
        AssistTargetKey otherWalker = new AssistTargetKey(AssistTargetKind.COMBAT_WALKER, UUID.randomUUID());

        EngagementPolicy defaults = EngagementPolicy.fromConfig();
        if (defaults.allowsCombatWalkers()
                || defaults.isEngageable(level, core, null, otherWalker)
                || defaults.isEngageableForAutonomous(level, core, null, null, otherWalker)) {
            h.fail("lockCombatWalkers=false must deny combat walkers to both aim assist and autonomous fire");
            return;
        }
        try {
            CombatWalkersConfig.LOCK_COMBAT_WALKERS.set(true);
            EngagementPolicy enabled = EngagementPolicy.fromConfig();
            if (!enabled.allowsCombatWalkers()
                    || !enabled.isEngageable(level, core, null, otherWalker)
                    || !enabled.isEngageableForAutonomous(level, core, null, null, otherWalker)) {
                h.fail("lockCombatWalkers=true must enable other combat walkers for aim assist and autonomous fire");
                return;
            }
        } finally {
            CombatWalkersConfig.LOCK_COMBAT_WALKERS.set(false);
        }
        if (EngagementPolicy.fromConfig().allowsCombatWalkers()) {
            h.fail("lockCombatWalkers did not restore to false after the opt-in check");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "targeting_policy")
    public static void unknownLivingEntityDefaultsHostileAndBatStaysFriendly(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Bat bat = spawn(h, EntityType.BAT.create(level), Vec3.atCenterOf(h.absolutePos(new BlockPos(2, 2, 2))));
        if (TargetClassifier.classify(bat) != TargetAffinity.FRIENDLY) {
            h.fail("known benign vanilla bat must remain friendly");
            bat.discard();
            return;
        }
        // A living subclass with no Enemy/NeutralMob/Ownable marker and a type
        // id outside the explicit benign vanilla whitelist models an unknown
        // mob using the final fallback branch. The vanilla type only supplies
        // valid default attributes for constructing the test entity.
        @SuppressWarnings("unchecked")
        EntityType<LivingEntity> moddedType = (EntityType<LivingEntity>) (EntityType<?>) EntityType.PILLAGER;
        LivingEntity unknown = new LivingEntity(moddedType, level) {
            @Override
            public Iterable<ItemStack> getArmorSlots() {
                return List.of();
            }

            @Override
            public ItemStack getItemBySlot(EquipmentSlot slot) {
                return ItemStack.EMPTY;
            }

            @Override
            public void setItemSlot(EquipmentSlot slot, ItemStack stack) {
            }

            @Override
            public HumanoidArm getMainArm() {
                return HumanoidArm.RIGHT;
            }
        };
        if (TargetClassifier.classify(unknown) != TargetAffinity.HOSTILE) {
            h.fail("unknown/modded living entity without an explicit marker must default to hostile, got "
                    + TargetClassifier.classify(unknown));
            bat.discard();
            return;
        }
        bat.discard();
        h.succeed();
    }
}
