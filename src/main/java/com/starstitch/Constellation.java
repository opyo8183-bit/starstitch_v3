package com.starstitch;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.*;

/** The finisher: seal -> pull -> darkness -> sky strike. */
public class Constellation {
    private static final DustParticleOptions THREAD = new DustParticleOptions(new Vector3f(0.35f, 0.9f, 1f), 0.9f);
    private static final DustParticleOptions GOLD = new DustParticleOptions(new Vector3f(1f, 0.82f, 0.25f), 1.6f);
    private static final int PULL_AT = 140, BURST_AT = 260;
    private static final List<Constellation> ACTIVE = new ArrayList<>();

    private final ServerLevel world;
    private final Player owner;
    private final Map<LivingEntity, Boolean> stars = new LinkedHashMap<>(); // mob -> had no gravity
    private final Vec3 center;
    private int age;
    private static final int RADIUS = 12;           // crater size
    private static final int BLOCKS_PER_TICK = 600; // lower this if it stutters
    private int digY = Integer.MIN_VALUE, digI;

    private Constellation(ServerLevel world, Player owner, List<LivingEntity> targets) {
        this.world = world;
        this.owner = owner;
        Vec3 sum = Vec3.ZERO;
        for (LivingEntity e : targets) {
            stars.put(e, e.isNoGravity());
            sum = sum.add(e.position());
        }
        center = sum.scale(1.0 / targets.size()).add(0, 5, 0);
    }

    static void start(ServerLevel world, Player owner, List<LivingEntity> targets) {
        Constellation c = new Constellation(world, owner, targets);
        ACTIVE.add(c);
        StrikePayload payload = new StrikePayload(c.center, owner.getY(),
                targets.stream().map(LivingEntity::getId).toList());
        for (ServerPlayer player : world.players()) ServerPlayNetworking.send(player, payload);
        sound(world, owner.position(), SoundEvents.END_PORTAL_SPAWN, 1f, 1.6f);
        sound(world, owner.position(), SoundEvents.BEACON_DEACTIVATE, 2f, 1.6f);
    }

    static void tickAll(ServerLevel world) {
        ACTIVE.removeIf(c -> c.world == world && c.tick());
    }

    private boolean tick() {
        age++;
        if (age > BURST_AT) return dig(); // beam keeps drilling
        int i = 0;
        for (LivingEntity e : stars.keySet()) {
            double angle = age * 0.09 + i++ * Math.PI * 2 / stars.size();
            if (!e.isAlive()) continue;
            e.setNoGravity(true);
            Vec3 move;
            if (age < 50) {
                move = new Vec3(0, 0.07, 0); // slow rise
            } else if (age < PULL_AT) {
                move = new Vec3(0, Math.sin(age * 0.15) * 0.02, 0); // hover
            } else {
                // orbit the core, spiralling inwards
                double r = 7 * Math.max(0, 1 - (age - PULL_AT) / 100.0);
                Vec3 goal = center.add(Math.cos(angle) * r, 0, Math.sin(angle) * r);
                move = goal.subtract(e.position()).scale(0.25);
            }
            e.setDeltaMovement(move);
            e.hurtMarked = true;
            e.fallDistance = 0;
        }
        // soundtrack
        if (age < PULL_AT && age % 20 == 0) sound(world, owner.position(), SoundEvents.WARDEN_HEARTBEAT, 3f, 0.8f);
        if (age >= 50 && age <= 130 && age % 20 == 10) {
            sound(world, owner.position(), SoundEvents.BELL_RESONATE, 2f, 0.5f + (age - 50) * 0.008f);
        }
        if (age == PULL_AT) sound(world, owner.position(), SoundEvents.WITHER_SPAWN, 0.6f, 0.6f);
        if (age > PULL_AT && age < 220 && age % 10 == 0) {
            sound(world, owner.position(), SoundEvents.RESPAWN_ANCHOR_CHARGE, 2f, 0.6f + (age - PULL_AT) * 0.015f);
        }
        if (age == 205) sound(world, owner.position(), SoundEvents.WARDEN_SONIC_CHARGE, 3f, 0.7f);
        if (age == BURST_AT) {
            sound(world, center, SoundEvents.WARDEN_SONIC_BOOM, 3f, 0.6f);
            sound(world, center, SoundEvents.END_PORTAL_SPAWN, 1f, 0.8f);
        }
        if (age < BURST_AT) return false;
        burst();
        return false;
    }

    /** Removes a cylinder from the top down, keeping bedrock. */
    private boolean dig() {
        int bottom = world.getMinBuildHeight();
        if (digY == Integer.MIN_VALUE) {
            digY = Math.min(world.getMaxBuildHeight() - 1, (int) owner.getY() + 12);
        }
        int side = RADIUS * 2 + 1, removed = 0, checked = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (digY >= bottom && removed < BLOCKS_PER_TICK && checked < 4000) {
            int dx = digI % side - RADIUS, dz = digI / side - RADIUS;
            if (dx * dx + dz * dz <= RADIUS * RADIUS) {
                checked++;
                pos.set(Mth.floor(center.x) + dx, digY, Mth.floor(center.z) + dz);
                BlockState state = world.getBlockState(pos);
                // negative destroy speed = unbreakable (bedrock, barriers)
                if (!state.isAir() && state.getDestroySpeed(world, pos) >= 0) {
                    world.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
                    removed++;
                }
            }
            if (++digI >= side * side) {
                digI = 0;
                digY--;
            }
        }
        return digY < bottom;
    }

    private void burst() {
        world.sendParticles(ParticleTypes.FLASH, center.x, center.y, center.z, 1, 0, 0, 0, 0);
        world.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 1, 0, 0, 0, 0);
        world.sendParticles(ParticleTypes.FIREWORK, center.x, center.y, center.z, 80, 0, 0, 0, 0.6);
        sound(world, center, SoundEvents.LIGHTNING_BOLT_THUNDER, 3f, 1.4f);
        sound(world, center, SoundEvents.AMETHYST_BLOCK_CHIME, 3f, 0.5f);

        for (Map.Entry<LivingEntity, Boolean> entry : stars.entrySet()) {
            LivingEntity e = entry.getKey();
            e.setNoGravity(entry.getValue());
            if (!e.isAlive()) continue;
            e.hurt(world.damageSources().playerAttack(owner), 40f);
            Vec3 away = e.position().subtract(center).normalize();
            e.setDeltaMovement(away.x * 1.2, 0.6, away.z * 1.2);
            e.hurtMarked = true;
        }
    }

    static List<Vec3> points(Collection<LivingEntity> mobs) {
        List<Vec3> pts = new ArrayList<>();
        for (LivingEntity e : mobs) {
            if (e.isAlive()) pts.add(e.position().add(0, e.getBbHeight() + 0.6, 0));
        }
        return pts;
    }

    static void draw(ServerLevel world, List<Vec3> pts) {
        for (int i = 0; i < pts.size(); i++) {
            Vec3 p = pts.get(i);
            world.sendParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 2, 0.1, 0.1, 0.1, 0.01);
            if (i > 0) line(world, pts.get(i - 1), p, THREAD);
        }
    }

    private static void line(ServerLevel world, Vec3 a, Vec3 b, DustParticleOptions dust) {
        Vec3 d = b.subtract(a);
        int steps = Math.min(40, (int) (d.length() / 0.45) + 1); // capped for weak PCs
        for (int i = 0; i <= steps; i++) {
            Vec3 p = a.add(d.scale((double) i / steps));
            world.sendParticles(dust, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
    }

    private static void sound(ServerLevel world, Vec3 p, net.minecraft.sounds.SoundEvent s, float vol, float pitch) {
        world.playSound(null, p.x, p.y, p.z, s, SoundSource.PLAYERS, vol, pitch);
    }
}
