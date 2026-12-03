package com.example.dailytornado;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

public class DailyTornadoMod implements ModInitializer {
    private static final List<Tornado> ACTIVE = new ArrayList<>();
    private static long lastDay = -1;

    @Override
    public void onInitialize() {
        ServerTickEvents.END_WORLD_TICK.register(world -> {
            if (world.getRegistryKey() != World.OVERWORLD) return;

            long day = world.getTimeOfDay() / 24000L;
            if (lastDay == -1) {
                lastDay = day;
            } else if (day != lastDay) {
                lastDay = day;
                for (ServerPlayerEntity p : new ArrayList<>(world.getPlayers())) {
                    if (!p.isSpectator()) spawnFor(p);
                }
            }
            ACTIVE.removeIf(t -> !t.tick());
        });

        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            ACTIVE.clear();
            lastDay = -1;
        });

        // /tornado — вызвать торнадо вручную (для оператора)
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, env) ->
            dispatcher.register(CommandManager.literal("tornado")
                .requires(src -> src.hasPermissionLevel(2))
                .executes(ctx -> {
                    spawnFor(ctx.getSource().getPlayerOrThrow());
                    return 1;
                })));
    }

    private static void spawnFor(ServerPlayerEntity player) {
        if (!(player.getWorld() instanceof ServerWorld world) || world.getRegistryKey() != World.OVERWORLD) {
            player.sendMessage(Text.literal("Торнадо бывают только в Верхнем мире."), false);
            return;
        }
        double a = world.getRandom().nextDouble() * Math.PI * 2;
        double dist = 40;
        ACTIVE.add(new Tornado(world, player.getUuid(),
            player.getX() + Math.cos(a) * dist, player.getZ() + Math.sin(a) * dist));
        player.sendMessage(Text.literal("🌪 Торнадо приближается! Прячься или беги!").formatted(Formatting.RED), false);
    }
}
