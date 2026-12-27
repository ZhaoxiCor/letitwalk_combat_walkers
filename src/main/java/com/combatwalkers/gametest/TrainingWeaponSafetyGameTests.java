package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.TrainingAutocannonProjectile;
import com.combatwalkers.content.WalkerWeaponDamage;
import com.combatwalkers.content.WalkerWeaponEffects;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.mojang.authlib.GameProfile;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TrainingWeaponSafetyGameTests {
    private TrainingWeaponSafetyGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    private static int count(Container container, Item item) {
        int total = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /**
     * Every real round pulled into a hand must survive clearing the ammo mark,
     * swapping the gun and unequipping it. Delivery order is player inventory,
     * then container adjacent to the proxy, then a normal pickup drop.
     */
    @GameTest(template = "chair_test", batch = "training_safety")
    public static void handAmmoMarkSwapAndUnequipReturnEveryRoundInOrder(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos proxyPos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos handPos = h.absolutePos(new BlockPos(2, 1, 1));
        BlockPos corePos = h.absolutePos(new BlockPos(3, 1, 1));
        BlockPos chestPos = proxyPos.relative(Direction.NORTH);
        level.setBlockAndUpdate(proxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState());
        level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
        if (!(level.getBlockEntity(chestPos) instanceof ChestBlockEntity chest)) {
            h.fail("adjacent refund chest missing");
            return;
        }
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker()) {
            h.fail("could not convert refund test walker");
            return;
        }
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (state == null) {
            h.fail("weapon state missing for refund test");
            return;
        }
        SeatedTestPlayer pilot = new SeatedTestPlayer(level, new GameProfile(UUID.randomUUID(), "refund-pilot"));
        pilot.getInventory().clearContent();
        var menu = new com.combatwalkers.content.CombatWalkerWeaponProxyMenu(1, pilot.getInventory(),
                proxyPos, handPos, null, List.of(), core, state);
        AABB dropArea = new AABB(proxyPos).inflate(6.0D);
        for (ItemEntity old : level.getEntitiesOfClass(ItemEntity.class, dropArea)) {
            old.discard();
        }
        ItemStack smg = new ItemStack(ModRegistry.TRAINING_SMG.get());
        ItemStack cannon = new ItemStack(ModRegistry.TRAINING_AUTOCANNON.get());
        try {
            // 1. Clearing the mark: 5 magazine + 7 buffer rounds go to the acting player.
            state.setWeapon(handPos, smg);
            if (!state.setAmmoFilter(handPos, new ItemStack(Items.IRON_NUGGET))) {
                h.fail("SMG rejected its ammo mark");
                return;
            }
            state.setAmmoBuffer(handPos, new ItemStack(Items.IRON_NUGGET, 7));
            state.handEntry(handPos).setMagazine(new ItemStack(Items.IRON_NUGGET), 5);
            menu.setCarried(ItemStack.EMPTY);
            menu.clicked(1, 0, ClickType.PICKUP, pilot);
            WalkerWeaponState.HandEntry left = state.handEntry(handPos);
            if (!state.ammoFilter(handPos).isEmpty() || left.magazine() != 0
                    || !state.ammoBuffer(handPos).isEmpty()
                    || count(pilot.getInventory(), Items.IRON_NUGGET) != 12
                    || !level.getEntitiesOfClass(ItemEntity.class, dropArea).isEmpty()) {
                h.fail("clearing ammo mark did not return 12 rounds to player inventory: inv="
                        + count(pilot.getInventory(), Items.IRON_NUGGET) + " mag=" + left.magazine()
                        + " buffer=" + state.ammoBuffer(handPos) + " mark=" + state.ammoFilter(handPos));
                return;
            }

            // 2. Swapping the gun while the player inventory is full: overflow goes to the chest.
            pilot.getInventory().clearContent();
            for (int i = 0; i < 36; i++) {
                pilot.getInventory().setItem(i, new ItemStack(Items.COBBLESTONE, 64));
            }
            if (!state.setAmmoFilter(handPos, new ItemStack(Items.IRON_NUGGET))
                    || !state.setAmmoBuffer(handPos, new ItemStack(Items.IRON_NUGGET, 15))) {
                h.fail("could not load SMG refund fixture");
                return;
            }
            state.handEntry(handPos).setMagazine(new ItemStack(Items.IRON_NUGGET), 5);
            menu.slots.get(0).setByPlayer(cannon.copy());
            if (!state.weapon(handPos).is(ModRegistry.TRAINING_AUTOCANNON.get())
                    || state.handEntry(handPos).magazine() != 0
                    || !state.ammoBuffer(handPos).isEmpty()
                    || count(pilot.getInventory(), Items.IRON_NUGGET) != 0
                    || count(chest, Items.IRON_NUGGET) != 20
                    || !level.getEntitiesOfClass(ItemEntity.class, dropArea).isEmpty()) {
                h.fail("weapon swap did not move all 20 real rounds to the adjacent chest: chest="
                        + count(chest, Items.IRON_NUGGET) + " inv="
                        + count(pilot.getInventory(), Items.IRON_NUGGET) + " newWeapon="
                        + state.weapon(handPos));
                return;
            }

            // 3. Unequipping while player and chest are both full: all rounds drop visibly.
            chest.clearContent();
            for (int i = 0; i < 27; i++) {
                chest.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
            }
            if (!state.setAmmoFilter(handPos, new ItemStack(Items.IRON_INGOT))
                    || !state.setAmmoBuffer(handPos, new ItemStack(Items.IRON_INGOT, 4))) {
                h.fail("could not load autocannon refund fixture");
                return;
            }
            state.handEntry(handPos).setMagazine(new ItemStack(Items.IRON_INGOT), 8);
            menu.slots.get(0).setByPlayer(ItemStack.EMPTY);
            int dropped = 0;
            for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, dropArea,
                    entity -> entity.getItem().is(Items.IRON_INGOT))) {
                dropped += drop.getItem().getCount();
            }
            if (!state.weapon(handPos).isEmpty() || state.handEntry(handPos).magazine() != 0
                    || !state.ammoBuffer(handPos).isEmpty() || count(pilot.getInventory(), Items.IRON_INGOT) != 0
                    || count(chest, Items.IRON_INGOT) != 0 || dropped != 12) {
                h.fail("unequipping did not drop every remaining round exactly once: dropped=" + dropped
                        + " chest=" + count(chest, Items.IRON_INGOT) + " inv="
                        + count(pilot.getInventory(), Items.IRON_INGOT) + " weapon="
                        + state.weapon(handPos));
                return;
            }
            h.succeed();
        } finally {
            for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, dropArea)) {
                drop.discard();
            }
        }
    }

    @Nullable
    private static <T extends Mob> T spawn(GameTestHelper h, T mob, Vec3 center) {
        if (mob == null) {
            return null;
        }
        mob.setNoAi(true);
        mob.setNoGravity(true);
        mob.setSilent(true);
        mob.setPos(center.x, center.y - mob.getBbHeight() / 2.0D, center.z);
        h.getLevel().addFreshEntity(mob);
        return mob;
    }

    /**
     * Training weapon direct damage and area explosion carry the authenticated
     * pilot and honor the same policy as aim assist/autonomous fire: hostile
     * and neutral targets allowed by default, friendly/tamed/teammates never,
     * players requiring explicit config plus server PvP.
     */
    @GameTest(template = "chair_test", batch = "training_safety")
    public static void trainingDamageUsesPilotAttributionAndSharedFriendlyFirePolicy(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Vec3 center = Vec3.atCenterOf(h.absolutePos(new BlockPos(2, 2, 2)));
        SeatedTestPlayer pilot = new SeatedTestPlayer(level, new GameProfile(UUID.randomUUID(), "damage-pilot"));
        pilot.setPos(center.x, center.y, center.z);
        Pillager hostile = spawn(h, EntityType.PILLAGER.create(level), center.add(0.15D, 0.0D, 0.0D));
        Pillager ally = spawn(h, EntityType.PILLAGER.create(level), center.add(-0.15D, 0.0D, 0.15D));
        Cow cow = spawn(h, EntityType.COW.create(level), center.add(0.0D, 0.0D, -0.15D));
        EnderMan neutral = spawn(h, EntityType.ENDERMAN.create(level), center.add(0.0D, 0.0D, 1.5D));
        Wolf tamed = EntityType.WOLF.create(level);
        if (tamed != null) {
            tamed.setTame(true, true);
            tamed.setOwnerUUID(UUID.randomUUID());
            spawn(h, tamed, center.add(1.5D, 0.0D, 0.0D));
        }
        if (hostile == null || ally == null || cow == null || neutral == null || tamed == null) {
            h.fail("could not create friendly-fire test targets");
            return;
        }
        Scoreboard board = level.getScoreboard();
        PlayerTeam team = board.addPlayerTeam("cbw_fire_test_team");
        board.addPlayerToTeam(pilot.getScoreboardName(), team);
        board.addPlayerToTeam(ally.getScoreboardName(), team);
        Player mockTarget = h.makeMockPlayer(GameType.SURVIVAL);
        boolean originalPvp = level.getServer().isPvpAllowed();
        try {
            EngagementPolicy defaults = EngagementPolicy.fromConfig();
            if (!defaults.canDamage(level, pilot, hostile)
                    || !defaults.canDamage(level, pilot, neutral)
                    || defaults.canDamage(level, pilot, ally)
                    || defaults.canDamage(level, pilot, cow)
                    || defaults.canDamage(level, pilot, tamed)
                    || defaults.canDamage(level, null, hostile)
                    || !WalkerWeaponDamage.canHarm(level, pilot, hostile)
                    || WalkerWeaponDamage.canHarm(level, pilot, cow)) {
                h.fail("shared damage policy mismatch: hostile/neutral must pass; cow, tamed pet, teammate and missing pilot must fail");
                return;
            }
            EngagementPolicy pvpPolicy = new EngagementPolicy(true, true, false);
            level.getServer().setPvpAllowed(false);
            boolean deniedWithoutPvp = !pvpPolicy.canDamage(level, pilot, mockTarget);
            level.getServer().setPvpAllowed(true);
            boolean allowedWithPvp = pvpPolicy.canDamage(level, pilot, mockTarget);
            if (!deniedWithoutPvp || !allowedWithPvp) {
                h.fail("player damage must require both explicit policy and server PvP: pvpOffAllowed="
                        + !deniedWithoutPvp + " pvpOnAllowed=" + allowedWithPvp);
                return;
            }
            level.getServer().setPvpAllowed(originalPvp);
            defaults = EngagementPolicy.fromConfig();
            if (defaults.canDamage(level, pilot, mockTarget)) {
                h.fail("lockPlayers=false must keep default training-weapon damage off players even with PvP on");
                return;
            }

            TrainingAutocannonProjectile projectile =
                    ModRegistry.TRAINING_AUTOCANNON_PROJECTILE.get().create(level);
            if (projectile == null) {
                h.fail("could not create training autocannon projectile");
                return;
            }
            projectile.setTrainingPilot(pilot);
            projectile.setPos(center.x, center.y, center.z);
            if (!projectile.canHitEntity(hostile) || !projectile.canHitEntity(neutral)
                    || projectile.canHitEntity(cow) || projectile.canHitEntity(tamed)
                    || projectile.canHitEntity(ally) || projectile.canHitEntity(pilot)) {
                h.fail("projectile candidate filter disagrees with shared friendly-fire policy");
                return;
            }
            float hostileBefore = hostile.getHealth();
            float cowBefore = cow.getHealth();
            float allyBefore = ally.getHealth();
            WalkerWeaponEffects.explode(level, center, 1.0F, 2.0F, null, projectile, pilot);
            if (Math.abs((hostileBefore - hostile.getHealth()) - 2.0F) > 1.0E-4F
                    || hostile.getLastHurtByMob() != pilot) {
                h.fail("training explosion damage lost pilot attribution or amount: delta="
                        + (hostileBefore - hostile.getHealth()) + " attacker=" + hostile.getLastHurtByMob());
                return;
            }
            if (cow.getHealth() != cowBefore || ally.getHealth() != allyBefore) {
                h.fail("training explosion damaged a friendly mob or same-team target: cowDelta="
                        + (cowBefore - cow.getHealth()) + " allyDelta=" + (allyBefore - ally.getHealth()));
                return;
            }
            h.succeed();
        } finally {
            level.getServer().setPvpAllowed(originalPvp);
            board.removePlayerFromTeam(pilot.getScoreboardName());
            board.removePlayerFromTeam(ally.getScoreboardName());
            board.removePlayerTeam(team);
            hostile.discard();
            ally.discard();
            cow.discard();
            neutral.discard();
            tamed.discard();
        }
    }
}
