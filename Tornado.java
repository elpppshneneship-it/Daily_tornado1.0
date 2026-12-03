package com.example.dailytornado;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.FallingBlockEntity;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

public class Tornado {
    // ---- настройки ----
    private static final int MAX_BLOCKS = 140;      // сколько блоков крутится одновременно
    private static final int LIFETIME = 520;        // тиков жизни (~26 сек)
    private static final double HEIGHT = 26;        // высота воронки
    private static final double SPEED = 0.15;       // скорость движения к игроку (блоков/тик)
    private static final boolean TEAR_TERRAIN = true; // вырывать настоящие блоки из земли
    // -------------------

    private static final Block[] PALETTE = {
        Blocks.STONE, Blocks.DIRT, Blocks.COBBLESTONE, Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS,
        Blocks.SAND, Blocks.GRAVEL, Blocks.RED_WOOL, Blocks.BLUE_WOOL, Blocks.YELLOW_CONCRETE,
        Blocks.GREEN_CONCRETE, Blocks.WHITE_CONCRETE, Blocks.BRICKS, Blocks.NETHERRACK,
        Blocks.GLASS, Blocks.COPPER_BLOCK, Blocks.HAY_BLOCK, Blocks.MOSS_BLOCK, Blocks.TERRACOTTA,
        Blocks.PUMPKIN, Blocks.OAK_LOG, Blocks.SNOW_BLOCK, Blocks.PURPLE_WOOL, Blocks.ORANGE_CONCRETE
    };

    private record Part(FallingBlockEntity entity, double angle, double height, double speed) {}

    private final ServerWorld world;
    private final UUID targetId;
    private final Random random;
    private final List<Part> parts = new ArrayList<>();
    private double x, z;
    private int age;

    public Tornado(ServerWorld world, UUID targetId, double x, double z) {
        this.world = world;
        this.targetId = targetId;
        this.random = world.getRandom();
        this.x = x;
        this.z = z;
    }

    /** @return false, когда торнадо закончилось */
    public boolean tick() {
        ServerPlayerEntity target = world.getServer().getPlayerManager().getPlayer(targetId);
        if (target == null || !target.isAlive() || target.getWorld() != world || age >= LIFETIME) {
            release();
            return false;
        }
        age++;

        // движение к игроку
        double dx = target.getX() - x, dz = target.getZ() - z;
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist > 1) {
            x += dx / dist * SPEED;
            z += dz / dist * SPEED;
        }
        if (!world.getChunkManager().isChunkLoaded(((int) Math.floor(x)) >> 4, ((int) Math.floor(z)) >> 4)) {
            release();
            return false;
        }
        int groundY = world.getTopY(Heightmap.Type.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));

        // набираем блоки
        if (age % 2 == 0 && parts.size() < MAX_BLOCKS) {
            for (int i = 0; i < 3; i++) addPart();
        }

        // раскручиваем блоки
        Iterator<Part> it = parts.iterator();
        while (it.hasNext()) {
            Part p = it.next();
            FallingBlockEntity e = p.entity();
            if (e.isRemoved()) { it.remove(); continue; }
            double ang = p.angle() + age * p.speed();
            double rad = 1.2 + p.height() * 0.2;
            Vec3d want = new Vec3d(
                x + Math.cos(ang) * rad - e.getX(),
                groundY + p.height() - e.getY(),
                z + Math.sin(ang) * rad - e.getZ()).multiply(0.35);
            double len = want.length();
            if (len > 1.2) want = want.multiply(1.2 / len);
            e.setVelocity(want);
            e.velocityModified = true;
            e.fallDistance = 0;
        }

        affectPlayers(groundY);

        // эффекты
        for (int i = 0; i < 5; i++) {
            double h = random.nextDouble() * HEIGHT;
            double a = random.nextDouble() * Math.PI * 2;
            double r = 1.2 + h * 0.2;
            world.spawnParticles(ParticleTypes.CLOUD, x + Math.cos(a) * r, groundY + h, z + Math.sin(a) * r,
                1, 0, 0, 0, 0.02);
        }
        if (age % 30 == 1) {
            world.playSound(null, x, groundY + 5, z, SoundEvents.ENTITY_ENDER_DRAGON_FLAP,
                SoundCategory.WEATHER, 5.0f, 0.5f);
        }
        return true;
    }

    private void addPart() {
        double a = random.nextDouble() * Math.PI * 2;
        double r = random.nextDouble() * 4.0;
        int bx = (int) Math.floor(x + Math.cos(a) * r);
        int bz = (int) Math.floor(z + Math.sin(a) * r);
        int by = world.getTopY(Heightmap.Type.MOTION_BLOCKING, bx, bz) - 1;
        BlockPos pos = new BlockPos(bx, by, bz);
        BlockState state = world.getBlockState(pos);

        float hardness = state.getHardness(world, pos);
        boolean real = TEAR_TERRAIN && !state.isAir() && state.getFluidState().isEmpty()
            && !state.hasBlockEntity() && hardness >= 0 && hardness < 10 && random.nextInt(10) < 7;

        if (!real) { // блок из палитры — для разнообразия
            pos = new BlockPos(bx, by + 1, bz);
            if (!world.getBlockState(pos).isAir()) return;
            state = PALETTE[random.nextInt(PALETTE.length)].getDefaultState();
        }

        FallingBlockEntity fb = FallingBlockEntity.spawnFromBlock(world, pos, state);
        fb.setNoGravity(true);
        fb.dropItem = false;
        fb.setHurtEntities(2.0f, 30);
        parts.add(new Part(fb, random.nextDouble() * Math.PI * 2,
            1 + random.nextDouble() * (HEIGHT - 1), 0.18 + random.nextDouble() * 0.12));
    }

    private void affectPlayers(int groundY) {
        for (ServerPlayerEntity pl : world.getPlayers()) {
            if (pl.isCreative() || pl.isSpectator()) continue;
            double dx = pl.getX() - x, dz = pl.getZ() - z;
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d > 7 || d < 0.01 || pl.getY() > groundY + HEIGHT + 5) continue;

            double pull = (7 - d) / 7;
            double nx = dx / d, nz = dz / d;
            Vec3d v = pl.getVelocity().add(
                -nx * 0.05 * pull + -nz * 0.09 * pull,
                0.07 * pull,
                -nz * 0.05 * pull + nx * 0.09 * pull);
            if (v.y > 0.6) v = new Vec3d(v.x, 0.6, v.z);
            pl.setVelocity(v);
            pl.velocityModified = true;
            pl.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(pl));

            if (d < 3 && age % 20 == 0) {
                pl.damage(world, world.getDamageSources().generic(), 1.0f);
            }
        }
    }

    /** Торнадо стихает: блоки падают обратно на землю. */
    private void release() {
        for (Part p : parts) {
            if (!p.entity().isRemoved()) p.entity().setNoGravity(false);
        }
        parts.clear();
    }
}
