package com.starstitch;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.*;

public class StarNeedleItem extends Item {
    private static final int MAX_STARS = 12;
    private static final double RANGE = 30;
    private final Map<UUID, List<LivingEntity>> marks = new HashMap<>();

    public StarNeedleItem(Properties properties) { super(properties); }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) { return UseAnim.BOW; }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity user) { return 72000; }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide) marks.put(player.getUUID(), new ArrayList<>());
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(player.getItemInHand(hand));
    }

    @Override
    public void onUseTick(Level level, LivingEntity user, ItemStack stack, int timeLeft) {
        if (!(level instanceof ServerLevel world)) return;
        List<LivingEntity> stars = marks.get(user.getUUID());
        if (stars == null) return;
        stars.removeIf(e -> !e.isAlive() || e.level() != level);

        // Every 3 ticks, mark the mob closest to the crosshair
        if (timeLeft % 3 == 0 && stars.size() < MAX_STARS) {
            Vec3 eye = user.getEyePosition();
            Vec3 look = user.getViewVector(1f);
            LivingEntity best = null;
            double bestDot = 0.95; // aim cone
            for (LivingEntity e : world.getEntitiesOfClass(LivingEntity.class,
                    user.getBoundingBox().inflate(RANGE), e -> canMark(user, e) && !stars.contains(e))) {
                Vec3 to = e.getBoundingBox().getCenter().subtract(eye);
                double dot = to.normalize().dot(look);
                if (dot > bestDot && to.length() <= RANGE && user.hasLineOfSight(e)) {
                    best = e;
                    bestDot = dot;
                }
            }
            if (best != null) {
                stars.add(best);
                // pitch climbs with every star: a little melody
                world.playSound(null, best.getX(), best.getY(), best.getZ(),
                        SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 2f, 0.6f + stars.size() * 0.11f);
            }
        }
        if (timeLeft % 3 == 0) Constellation.draw(world, Constellation.points(stars));
    }

    private static boolean canMark(LivingEntity user, LivingEntity e) {
        if (e == user || !e.isAlive() || e.isSpectator() || e instanceof ArmorStand) return false;
        if (e instanceof Player p && p.isCreative()) return false;
        return !(e instanceof TamableAnimal pet && pet.isTame());
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int timeLeft) {
        if (!(level instanceof ServerLevel world) || !(user instanceof Player player)) return;
        List<LivingEntity> stars = marks.remove(user.getUUID());
        if (stars == null || stars.isEmpty()) return;
        Constellation.start(world, player, stars);
        player.getCooldowns().addCooldown(this, 400);
    }
}
