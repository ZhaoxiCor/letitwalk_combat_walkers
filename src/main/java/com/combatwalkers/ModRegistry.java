package com.combatwalkers;

import com.combatwalkers.content.CombatWalkerControllerBlock;
import com.combatwalkers.autonomy.AutonomousComputerBlock;
import com.combatwalkers.autonomy.AutonomousComputerBlockEntity;
import com.combatwalkers.iff.IffControllerBlock;
import com.combatwalkers.iff.IffControllerBlockEntity;
import net.minecraft.world.item.BlockItem;
import com.combatwalkers.content.CombatWalkerControllerItem;
import com.combatwalkers.content.CombatWalkerControllerMenu;
import com.combatwalkers.content.CombatWalkerCoreItem;
import com.combatwalkers.content.CombatWalkerCoreProfile;
import com.combatwalkers.content.CombatWalkerEnergyProxyBlock;
import com.combatwalkers.content.CombatWalkerEnergyProxyBlockEntity;
import com.combatwalkers.content.CombatWalkerEnergyProxyItem;
import com.combatwalkers.content.EncasedWalkerPipeBlock;
import com.combatwalkers.content.LavaMotorBlock;
import com.combatwalkers.content.LavaMotorBlockEntity;
import com.combatwalkers.content.WalkerPipeBlock;
import com.combatwalkers.content.CombatWalkerEquipmentBlock;
import com.combatwalkers.content.CombatWalkerEquipmentBlockItem;
import com.combatwalkers.content.CombatWalkerHitbox;
import com.combatwalkers.content.CombatWalkerWeaponProxyBlock;
import com.combatwalkers.content.CombatWalkerWeaponProxyBlockEntity;
import com.combatwalkers.content.CombatWalkerWeaponProxyItem;
import com.combatwalkers.content.CombatWalkerWeaponProxyMenu;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyBlock;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyBlockEntity;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyItem;
import com.combatwalkers.content.ControlChairBlock;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.ControlChairItem;
import com.combatwalkers.content.ControlChairMenu;
import com.combatwalkers.missile.GuidanceImpactFuzeItem;
import com.combatwalkers.missile.GuidanceProximityFuzeItem;
import com.combatwalkers.content.TrainingAutocannonItem;
import com.combatwalkers.content.TrainingAutocannonProjectile;
import com.combatwalkers.content.TrainingMachineGunProjectile;
import com.combatwalkers.content.TrainingSmgItem;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.content.WalkerHandBlock;
import com.combatwalkers.content.WalkerHandBlockEntity;
import com.combatwalkers.content.WalkerHandItem;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.simibubi.create.api.stress.BlockStressValues;
import com.simibubi.create.content.decoration.encasing.EncasingRegistry;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredRegister;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;

public final class ModRegistry {
    public static final String MOD_ID = "letitwalk_combat_walkers";

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, MOD_ID);
    private static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, MOD_ID);
    public static final DeferredHolder<SoundEvent, SoundEvent> MISSILE_ACQUIRING =
            SOUNDS.register("missile_acquiring", SoundEvent::createVariableRangeEvent);
    public static final DeferredHolder<SoundEvent, SoundEvent> MISSILE_LOCKED =
            SOUNDS.register("missile_locked", SoundEvent::createVariableRangeEvent);
    public static final DeferredHolder<SoundEvent, SoundEvent> THREAT_TRACKING =
            SOUNDS.register("threat_tracking", SoundEvent::createVariableRangeEvent);
    public static final DeferredHolder<SoundEvent, SoundEvent> THREAT_LOCKED =
            SOUNDS.register("threat_locked", SoundEvent::createVariableRangeEvent);
    public static final DeferredHolder<SoundEvent, SoundEvent> THREAT_MISSILE =
            SOUNDS.register("threat_missile", SoundEvent::createVariableRangeEvent);
    public static final DeferredHolder<SoundEvent, SoundEvent> OVERHEAT_WARNING =
            SOUNDS.register("overheat_warning", SoundEvent::createVariableRangeEvent);

    public static final DeferredBlock<ControlChairBlock> CONTROL_CHAIR = BLOCKS.register(
            "combat_walker_control_chair",
            () -> new ControlChairBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5F, 6.0F)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    public static final DeferredItem<ControlChairItem> CONTROL_CHAIR_ITEM = ITEMS.register(
            "combat_walker_control_chair",
            () -> new ControlChairItem(CONTROL_CHAIR.get(), new Item.Properties()));

    public static final DeferredBlock<CombatWalkerControllerBlock> COMBAT_WALKER_CONTROLLER = BLOCKS.register(
            "combat_walker_controller",
            () -> new CombatWalkerControllerBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion()));

    public static final DeferredItem<CombatWalkerControllerItem> COMBAT_WALKER_CONTROLLER_ITEM = ITEMS.register(
            "combat_walker_controller",
            () -> new CombatWalkerControllerItem(COMBAT_WALKER_CONTROLLER.get(), new Item.Properties()));

    public static final DeferredBlock<Block> COMBAT_WALKER_CASING = BLOCKS.registerSimpleBlock(
            "combat_walker_casing", BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GREEN)
                    .strength(2.5F, 6.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> COMBAT_WALKER_CASING_ITEM =
            ITEMS.registerSimpleBlockItem(COMBAT_WALKER_CASING);

    public static final DeferredBlock<CombatWalkerWeaponProxyBlock> COMBAT_WALKER_WEAPON_PROXY = BLOCKS.register(
            "combat_walker_weapon_proxy",
            () -> new CombatWalkerWeaponProxyBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.5F, 6.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    public static final DeferredItem<CombatWalkerWeaponProxyItem> COMBAT_WALKER_WEAPON_PROXY_ITEM = ITEMS.register(
            "combat_walker_weapon_proxy",
            () -> new CombatWalkerWeaponProxyItem(COMBAT_WALKER_WEAPON_PROXY.get(), new Item.Properties()));

    public static final DeferredBlock<CombatWalkerEnergyProxyBlock> COMBAT_WALKER_ENERGY_PROXY = BLOCKS.register(
            "combat_walker_energy_proxy",
            () -> new CombatWalkerEnergyProxyBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.5F, 6.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    public static final DeferredItem<CombatWalkerEnergyProxyItem> COMBAT_WALKER_ENERGY_PROXY_ITEM = ITEMS.register(
            "combat_walker_energy_proxy",
            () -> new CombatWalkerEnergyProxyItem(COMBAT_WALKER_ENERGY_PROXY.get(), new Item.Properties()));

    public static final DeferredBlock<WalkerPipeBlock> WALKER_PIPE = BLOCKS.register("walker_pipe",
            () -> new WalkerPipeBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL).strength(1.5F, 4.0F)
                    .sound(SoundType.COPPER).requiresCorrectToolForDrops().noOcclusion()));
    public static final DeferredItem<BlockItem> WALKER_PIPE_ITEM = ITEMS.registerSimpleBlockItem(WALKER_PIPE);
    public static final DeferredBlock<EncasedWalkerPipeBlock> ENCASED_WALKER_PIPE = BLOCKS.register("encased_walker_pipe",
            () -> new EncasedWalkerPipeBlock(BlockBehaviour.Properties.ofFullCopy(COMBAT_WALKER_CASING.get())
                    .lootFrom(WALKER_PIPE)));

    public static final DeferredBlock<LavaMotorBlock> LAVA_MOTOR = BLOCKS.register("lava_motor",
            () -> new LavaMotorBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL).strength(2.5F, 6.0F)
                    .sound(SoundType.METAL).requiresCorrectToolForDrops().noOcclusion()));
    public static final DeferredItem<BlockItem> LAVA_MOTOR_ITEM = ITEMS.registerSimpleBlockItem(LAVA_MOTOR);

    public static final DeferredBlock<CbcMountProxyBlock> CBC_MOUNT_PROXY = BLOCKS.register(
            "cbc_mount_proxy",
            () -> new CbcMountProxyBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.5F, 6.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    public static final DeferredItem<CbcMountProxyItem> CBC_MOUNT_PROXY_ITEM = ITEMS.register(
            "cbc_mount_proxy",
            () -> new CbcMountProxyItem(CBC_MOUNT_PROXY.get(), new Item.Properties()));

    public static final DeferredBlock<IffControllerBlock> IFF_CONTROLLER = BLOCKS.register("iff_controller",
            () -> new IffControllerBlock(computerProperties()));
    public static final DeferredItem<BlockItem> IFF_CONTROLLER_ITEM = ITEMS.registerSimpleBlockItem(IFF_CONTROLLER);
    public static final DeferredBlock<AutonomousComputerBlock> AUTONOMOUS_COMPUTER =
            BLOCKS.register("autonomous_fire_control_computer", () -> new AutonomousComputerBlock(computerProperties()));
    public static final DeferredItem<BlockItem> AUTONOMOUS_COMPUTER_ITEM = ITEMS.registerSimpleBlockItem(AUTONOMOUS_COMPUTER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<IffControllerBlockEntity>> IFF_CONTROLLER_BE =
            BLOCK_ENTITIES.register("iff_controller", () -> BlockEntityType.Builder.of(
                    IffControllerBlockEntity::new, IFF_CONTROLLER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AutonomousComputerBlockEntity>> AUTONOMOUS_COMPUTER_BE =
            BLOCK_ENTITIES.register("autonomous_fire_control_computer", () -> BlockEntityType.Builder.of(
                    AutonomousComputerBlockEntity::new, AUTONOMOUS_COMPUTER.get()).build(null));

    private static BlockBehaviour.Properties computerProperties() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.5F, 6.0F)
                .sound(SoundType.METAL).requiresCorrectToolForDrops().noOcclusion();
    }

    public static final DeferredBlock<WalkerHandBlock> WALKER_HAND = BLOCKS.register(
            "walker_hand",
            () -> new WalkerHandBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.5F, 6.0F)
                    .sound(SoundType.COPPER)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    public static final DeferredItem<WalkerHandItem> WALKER_HAND_ITEM = ITEMS.register(
            "walker_hand",
            () -> new WalkerHandItem(WALKER_HAND.get(), new Item.Properties()));

    public static final DeferredItem<TrainingSmgItem> TRAINING_SMG = ITEMS.register(
            "training_smg",
            () -> new TrainingSmgItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<TrainingAutocannonItem> TRAINING_AUTOCANNON = ITEMS.register(
            "training_autocannon",
            () -> new TrainingAutocannonItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<GuidanceProximityFuzeItem> GUIDANCE_PROXIMITY_FUZE = ITEMS.register(
            "guidance_proximity_fuze",
            () -> new GuidanceProximityFuzeItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<GuidanceImpactFuzeItem> GUIDANCE_IMPACT_FUZE = ITEMS.register(
            "guidance_impact_fuze",
            () -> new GuidanceImpactFuzeItem(new Item.Properties().stacksTo(1), false));

    public static final DeferredItem<GuidanceImpactFuzeItem> GUIDANCE_HIGH_PERFORMANCE_IMPACT_FUZE = ITEMS.register(
            "guidance_high_performance_impact_fuze",
            () -> new GuidanceImpactFuzeItem(new Item.Properties().stacksTo(1), true));

    // Combat walker cores: capacity-only profiles. Inserting a core raises the
    // controller's stat ceilings and speed-gear limit without refilling current values.
    public static final DeferredItem<CombatWalkerCoreItem> COMBAT_WALKER_CORE_LIGHT = ITEMS.register(
            "combat_walker_core_light",
            () -> new CombatWalkerCoreItem(new Item.Properties().stacksTo(1),
                    CombatWalkerCoreProfile.capacities(320.0D, 240.0D, 24.0D, 16.0D, 16.0D, 26.0D, 4)));

    public static final DeferredItem<CombatWalkerCoreItem> COMBAT_WALKER_CORE_STANDARD = ITEMS.register(
            "combat_walker_core_standard",
            () -> new CombatWalkerCoreItem(new Item.Properties().stacksTo(1),
                    CombatWalkerCoreProfile.capacities(400.0D, 400.0D, 20.0D, 20.0D, 20.0D, 20.0D, 3)));

    public static final DeferredItem<CombatWalkerCoreItem> COMBAT_WALKER_CORE_HEAVY = ITEMS.register(
            "combat_walker_core_heavy",
            () -> new CombatWalkerCoreItem(new Item.Properties().stacksTo(1),
                    CombatWalkerCoreProfile.capacities(640.0D, 800.0D, 16.0D, 30.0D, 24.0D, 14.0D, 2)));

    public static final DeferredItem<CombatWalkerCoreItem> COMBAT_WALKER_CORE_EXPERIMENTAL = ITEMS.register(
            "combat_walker_core_experimental",
            () -> new CombatWalkerCoreItem(new Item.Properties().stacksTo(1),
                    CombatWalkerCoreProfile.capacities(280.0D, 200.0D, 42.0D, 36.0D, 38.0D, 44.0D, 5)));

    // Controller blocks mounted on a combat walker. Each block reserves
    // 5 CPU / 2 power grid and enables one capability only while physically
    // present on the walker structure.
    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_RADAR_CONTROLLER = BLOCKS.register(
            "combat_walker_radar_controller",
            () -> equipmentBlock(WalkerEquipmentSlot.RADAR_CONTROLLER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_RADAR_CONTROLLER_ITEM =
            ITEMS.register(
                    "combat_walker_radar_controller",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_RADAR_CONTROLLER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.RADAR_CONTROLLER));

    // Missile radar controller: same equipment-block binding as the optical
    // radar controller, but its capability gates only the missile lock logic.
    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_MISSILE_RADAR_CONTROLLER =
            BLOCKS.register(
                    "combat_walker_missile_radar_controller",
                    () -> equipmentBlock(WalkerEquipmentSlot.MISSILE_RADAR_CONTROLLER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_MISSILE_RADAR_CONTROLLER_ITEM =
            ITEMS.register(
                    "combat_walker_missile_radar_controller",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_MISSILE_RADAR_CONTROLLER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.MISSILE_RADAR_CONTROLLER));

    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_AUXILIARY_LOCK_CONTROLLER =
            BLOCKS.register(
                    "combat_walker_auxiliary_lock_controller",
                    () -> equipmentBlock(WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_AUXILIARY_LOCK_CONTROLLER_ITEM =
            ITEMS.register(
                    "combat_walker_auxiliary_lock_controller",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_AUXILIARY_LOCK_CONTROLLER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER));

    // Redstone-driven health equipment. Each block occupies its own slot and
    // reserves the CPU / power-grid load declared by WalkerEquipmentSlot.
    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_SMALL_SHIELD_RECHARGER =
            BLOCKS.register("combat_walker_small_shield_recharger",
                    () -> equipmentBlock(WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_SMALL_SHIELD_RECHARGER_ITEM =
            ITEMS.register("combat_walker_small_shield_recharger",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_SMALL_SHIELD_RECHARGER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER));

    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_MEDIUM_SHIELD_RECHARGER =
            BLOCKS.register("combat_walker_medium_shield_recharger",
                    () -> equipmentBlock(WalkerEquipmentSlot.MEDIUM_SHIELD_RECHARGER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_MEDIUM_SHIELD_RECHARGER_ITEM =
            ITEMS.register("combat_walker_medium_shield_recharger",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_MEDIUM_SHIELD_RECHARGER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.MEDIUM_SHIELD_RECHARGER));

    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_LARGE_SHIELD_RECHARGER =
            BLOCKS.register("combat_walker_large_shield_recharger",
                    () -> equipmentBlock(WalkerEquipmentSlot.LARGE_SHIELD_RECHARGER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_LARGE_SHIELD_RECHARGER_ITEM =
            ITEMS.register("combat_walker_large_shield_recharger",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_LARGE_SHIELD_RECHARGER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.LARGE_SHIELD_RECHARGER));

    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_SMALL_ARMOR_REPAIRER =
            BLOCKS.register("combat_walker_small_armor_repairer",
                    () -> equipmentBlock(WalkerEquipmentSlot.SMALL_ARMOR_REPAIRER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_SMALL_ARMOR_REPAIRER_ITEM =
            ITEMS.register("combat_walker_small_armor_repairer",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_SMALL_ARMOR_REPAIRER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.SMALL_ARMOR_REPAIRER));

    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_MEDIUM_ARMOR_REPAIRER =
            BLOCKS.register("combat_walker_medium_armor_repairer",
                    () -> equipmentBlock(WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_MEDIUM_ARMOR_REPAIRER_ITEM =
            ITEMS.register("combat_walker_medium_armor_repairer",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_MEDIUM_ARMOR_REPAIRER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER));

    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_LARGE_ARMOR_REPAIRER =
            BLOCKS.register("combat_walker_large_armor_repairer",
                    () -> equipmentBlock(WalkerEquipmentSlot.LARGE_ARMOR_REPAIRER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_LARGE_ARMOR_REPAIRER_ITEM =
            ITEMS.register("combat_walker_large_armor_repairer",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_LARGE_ARMOR_REPAIRER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.LARGE_ARMOR_REPAIRER));

    // Damage-reduction amplifiers: redstone-triggered variants have a timed
    // 25% benefit window; passive variants give a permanent 10% reduction.
    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_ADAPTIVE_SHIELD_AMPLIFIER =
            BLOCKS.register("combat_walker_adaptive_shield_amplifier",
                    () -> equipmentBlock(WalkerEquipmentSlot.ADAPTIVE_SHIELD_AMPLIFIER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_ADAPTIVE_SHIELD_AMPLIFIER_ITEM =
            ITEMS.register("combat_walker_adaptive_shield_amplifier",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_ADAPTIVE_SHIELD_AMPLIFIER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.ADAPTIVE_SHIELD_AMPLIFIER));

    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_REACTIVE_ARMOR_AMPLIFIER =
            BLOCKS.register("combat_walker_reactive_armor_amplifier",
                    () -> equipmentBlock(WalkerEquipmentSlot.REACTIVE_ARMOR_AMPLIFIER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_REACTIVE_ARMOR_AMPLIFIER_ITEM =
            ITEMS.register("combat_walker_reactive_armor_amplifier",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_REACTIVE_ARMOR_AMPLIFIER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.REACTIVE_ARMOR_AMPLIFIER));

    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_SELF_TUNING_SHIELD_MASK =
            BLOCKS.register("combat_walker_self_tuning_shield_mask",
                    () -> equipmentBlock(WalkerEquipmentSlot.SELF_TUNING_SHIELD_MASK));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_SELF_TUNING_SHIELD_MASK_ITEM =
            ITEMS.register("combat_walker_self_tuning_shield_mask",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_SELF_TUNING_SHIELD_MASK.get(),
                            new Item.Properties(), WalkerEquipmentSlot.SELF_TUNING_SHIELD_MASK));

    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_VOLTAGE_NANOFILM =
            BLOCKS.register("combat_walker_voltage_nanofilm",
                    () -> equipmentBlock(WalkerEquipmentSlot.VOLTAGE_NANOFILM));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_VOLTAGE_NANOFILM_ITEM =
            ITEMS.register("combat_walker_voltage_nanofilm",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_VOLTAGE_NANOFILM.get(),
                            new Item.Properties(), WalkerEquipmentSlot.VOLTAGE_NANOFILM));

    // Redstone-triggered miners. Each block reserves its CPU / power-grid load
    // and exposes its fixed ghost filter slots through the weapon proxy.
    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_MINING_LASER =
            BLOCKS.register("combat_walker_mining_laser",
                    () -> equipmentBlock(WalkerEquipmentSlot.MINING_LASER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_MINING_LASER_ITEM =
            ITEMS.register("combat_walker_mining_laser",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_MINING_LASER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.MINING_LASER));

    public static final DeferredBlock<CombatWalkerEquipmentBlock> COMBAT_WALKER_SURFACE_MINER =
            BLOCKS.register("combat_walker_surface_miner",
                    () -> equipmentBlock(WalkerEquipmentSlot.SURFACE_MINER));

    public static final DeferredItem<CombatWalkerEquipmentBlockItem> COMBAT_WALKER_SURFACE_MINER_ITEM =
            ITEMS.register("combat_walker_surface_miner",
                    () -> new CombatWalkerEquipmentBlockItem(COMBAT_WALKER_SURFACE_MINER.get(),
                            new Item.Properties(), WalkerEquipmentSlot.SURFACE_MINER));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WalkerHandBlockEntity>> WALKER_HAND_BE =
            BLOCK_ENTITIES.register(
                    "walker_hand",
                    () -> BlockEntityType.Builder.of(WalkerHandBlockEntity::new, WALKER_HAND.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ControlChairBlockEntity>> CONTROL_CHAIR_BE =
            BLOCK_ENTITIES.register(
                    "combat_walker_control_chair",
                    () -> BlockEntityType.Builder.of(ControlChairBlockEntity::new, CONTROL_CHAIR.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CombatWalkerWeaponProxyBlockEntity>>
            COMBAT_WALKER_WEAPON_PROXY_BE = BLOCK_ENTITIES.register(
            "combat_walker_weapon_proxy",
            () -> BlockEntityType.Builder.of(CombatWalkerWeaponProxyBlockEntity::new,
                    COMBAT_WALKER_WEAPON_PROXY.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CombatWalkerEnergyProxyBlockEntity>>
            COMBAT_WALKER_ENERGY_PROXY_BE = BLOCK_ENTITIES.register(
            "combat_walker_energy_proxy",
            () -> BlockEntityType.Builder.of(CombatWalkerEnergyProxyBlockEntity::new,
                    COMBAT_WALKER_ENERGY_PROXY.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LavaMotorBlockEntity>>
            LAVA_MOTOR_BLOCK_ENTITY = BLOCK_ENTITIES.register("lava_motor",
            () -> BlockEntityType.Builder.of(LavaMotorBlockEntity::new, LAVA_MOTOR.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CbcMountProxyBlockEntity>>
            CBC_MOUNT_PROXY_BE = BLOCK_ENTITIES.register(
            "cbc_mount_proxy",
            () -> BlockEntityType.Builder.of(CbcMountProxyBlockEntity::new,
                    CBC_MOUNT_PROXY.get()).build(null));

    public static final DeferredHolder<EntityType<?>, EntityType<ControlChairSeatEntity>> CONTROL_CHAIR_SEAT =
            ENTITY_TYPES.register(
                    "control_chair_seat",
                    () -> EntityType.Builder.of(ControlChairSeatEntity::new, MobCategory.MISC)
                            .sized(0.25F, 0.35F)
                            .clientTrackingRange(10)
                            .updateInterval(10)
                            .build(id("control_chair_seat").toString()));

    /**
     * Server-only invisible damage receiver for a live combat walker. Zero
     * client tracking range plus {@code broadcastToPlayer=false} in the entity
     * keeps it out of every client's world; it is never summoned or saved.
     */
    public static final DeferredHolder<EntityType<?>, EntityType<CombatWalkerHitbox>> COMBAT_WALKER_HITBOX =
            ENTITY_TYPES.register(
                    "combat_walker_hitbox",
                    () -> EntityType.Builder.of(CombatWalkerHitbox::new, MobCategory.MISC)
                            .sized(1.0F, 1.0F)
                            .clientTrackingRange(0)
                            .updateInterval(200)
                            .noSummon()
                            .noSave()
                            .fireImmune()
                            .build(id("combat_walker_hitbox").toString()));

    public static final DeferredHolder<EntityType<?>, EntityType<TrainingMachineGunProjectile>>
            TRAINING_MACHINE_GUN_PROJECTILE = ENTITY_TYPES.register(
            "training_machine_gun_projectile",
            () -> {
                EntityType.Builder<TrainingMachineGunProjectile> builder = EntityType.Builder.of(
                        TrainingMachineGunProjectile::new, MobCategory.MISC);
                AbstractCannonProjectile.build(builder);
                return builder.build(id("training_machine_gun_projectile").toString());
            });

    public static final DeferredHolder<EntityType<?>, EntityType<TrainingAutocannonProjectile>>
            TRAINING_AUTOCANNON_PROJECTILE = ENTITY_TYPES.register(
            "training_autocannon_projectile",
            () -> {
                EntityType.Builder<TrainingAutocannonProjectile> builder = EntityType.Builder.of(
                        TrainingAutocannonProjectile::new, MobCategory.MISC);
                AbstractCannonProjectile.build(builder);
                return builder.build(id("training_autocannon_projectile").toString());
            });

    public static final DeferredHolder<MenuType<?>, MenuType<ControlChairMenu>> CONTROL_CHAIR_MENU =
            MENUS.register(
                    "combat_walker_control_chair",
                    () -> IMenuTypeExtension.create(ControlChairMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<CombatWalkerControllerMenu>> COMBAT_WALKER_CONTROLLER_MENU =
            MENUS.register(
                    "combat_walker_controller",
                    () -> IMenuTypeExtension.create(CombatWalkerControllerMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<CombatWalkerWeaponProxyMenu>>
            COMBAT_WALKER_WEAPON_PROXY_MENU = MENUS.register(
            "combat_walker_weapon_proxy",
            () -> IMenuTypeExtension.create(CombatWalkerWeaponProxyMenu::new));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> BLOCKS_TAB =
            CREATIVE_TABS.register("blocks", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.letitwalk_combat_walkers.blocks"))
                    .icon(() -> COMBAT_WALKER_CASING_ITEM.get().getDefaultInstance())
                    .displayItems((parameters, output) -> {
                        BLOCKS.getEntries().forEach(block -> {
                            if (block.get().asItem() != Items.AIR) output.accept(block.get());
                        });
                        for (var entry : ITEMS.getEntries()) {
                            Item item = entry.get();
                            if (!(item instanceof BlockItem)) {
                                output.accept(item);
                            }
                        }
                    })
                    .build());

    private ModRegistry() {
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private static CombatWalkerEquipmentBlock equipmentBlock(WalkerEquipmentSlot slot) {
        return new CombatWalkerEquipmentBlock(BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(2.0F)
                .sound(SoundType.METAL)
                .requiresCorrectToolForDrops()
                .noOcclusion(),
                slot);
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        CREATIVE_TABS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ENTITY_TYPES.register(modBus);
        MENUS.register(modBus);
        SOUNDS.register(modBus);
        modBus.addListener((RegisterCapabilitiesEvent event) ->
                event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, LAVA_MOTOR_BLOCK_ENTITY.get(),
                        LavaMotorBlockEntity::getFluidInput));
        modBus.addListener((FMLCommonSetupEvent event) -> {
            event.enqueueWork(() -> EncasingRegistry.addVariant(WALKER_PIPE.get(), ENCASED_WALKER_PIPE.get()));
            BlockStressValues.CAPACITIES.register(LAVA_MOTOR.get(), () -> LavaMotorBlockEntity.STRESS_PER_RPM);
            BlockStressValues.RPM.register(LAVA_MOTOR.get(),
                    new BlockStressValues.GeneratedRpm(CreativeMotorBlockEntity.MAX_SPEED, true));
        });
    }
}
