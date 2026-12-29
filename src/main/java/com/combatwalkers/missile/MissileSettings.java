package com.combatwalkers.missile;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** One set of live missile settings per world save, shared by all dimensions. */
public final class MissileSettings extends SavedData {
    private static final Factory<MissileSettings> FACTORY = new Factory<>(MissileSettings::new, MissileSettings::load);
    private static final double DEFAULT_SPEED = 3.0;
    public static final double DEFAULT_RANGE = 96.0;
    private double speed = DEFAULT_SPEED;
    private double range = DEFAULT_RANGE;

    private static MissileSettings get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "combat_walkers_missiles");
    }

    public static double speed(Level level) {
        return level instanceof ServerLevel server ? get(server).speed : DEFAULT_SPEED;
    }

    public static double range(ServerLevel level) {
        return get(level).range;
    }

    private static MissileSettings load(CompoundTag tag, HolderLookup.Provider registries) {
        MissileSettings settings = new MissileSettings();
        double speed = tag.getDouble("Speed");
        double range = tag.getDouble("Range");
        if (speed >= 0.25 && speed <= 16) settings.speed = speed;
        if (range >= 1 && range <= 256) settings.range = range;
        return settings;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("Speed", speed);
        tag.putDouble("Range", range);
        return tag;
    }

    public static void registerCommands(RegisterCommandsEvent event) {
        var root = Commands.literal("cwmissile").requires(source -> source.hasPermission(2));
        for (String key : new String[]{"speed", "range"}) {
            boolean velocity = key.equals("speed");
            var argument = velocity ? DoubleArgumentType.doubleArg(0.25, 16) : DoubleArgumentType.doubleArg(1, 256);
            root.then(Commands.literal(key).executes(ctx -> {
                var settings = get(ctx.getSource().getLevel());
                ctx.getSource().sendSuccess(() -> Component.literal(key + " = "
                        + (velocity ? settings.speed : settings.range)), false);
                return 1;
            }).then(Commands.argument("value", argument).executes(ctx -> {
                var settings = get(ctx.getSource().getLevel());
                double value = DoubleArgumentType.getDouble(ctx, "value");
                if (velocity) settings.speed = value;
                else settings.range = value;
                settings.setDirty();
                ctx.getSource().sendSuccess(() -> Component.literal(key + " = " + value), true);
                return 1;
            })));
        }
        event.getDispatcher().register(root);
    }
}
