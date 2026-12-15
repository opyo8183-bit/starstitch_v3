package com.starstitch;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/** All visuals: a few hundred flat glowing quads, so weak GPUs cope. */
public class StarstitchClient implements ClientModInitializer {
    private static final int PULL = 140, DARK = 240, BLAST = 260, END = 380;
    private static final int CYAN = 0x40D8FF, GOLD = 0xFFC233, VIOLET = 0x9050FF, WHITE = 0xFFFFFF;

    private static final class Strike {
        final StrikePayload data;
        int age;
        Strike(StrikePayload data) { this.data = data; }
    }

    private static final List<Strike> STRIKES = new ArrayList<>();

    private VertexConsumer out;
    private Matrix4f pose;
    private Vec3 cam;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(StrikePayload.TYPE,
                (payload, context) -> STRIKES.add(new Strike(payload)));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level == null) {
                STRIKES.clear();
                return;
            }
            if (client.isPaused()) return;
            for (Strike s : STRIKES) {
                s.age++;
                int t = s.age - BLAST;
                if (client.player != null && t >= 0 && t < 40) {
                    // camera shake that fades out
                    float power = (40 - t) * 0.06f * (t % 2 == 0 ? 1 : -1);
                    client.player.setXRot(client.player.getXRot() + power);
                    client.player.setYRot(client.player.getYRot() + power * 0.6f);
                }
            }
            STRIKES.removeIf(s -> s.age > END);
        });

        // darkness before the hit, then a white flash
        HudRenderCallback.EVENT.register((graphics, delta) -> {
            for (Strike s : STRIKES) {
                int color = 0;
                if (s.age < DARK) {
                    color = (Math.min(110, s.age / 2) << 24) | 0x000018; // night closes in
                } else if (s.age < BLAST) {
                    color = 0xE0000008;
                } else if (s.age < BLAST + 25) {
                    color = ((BLAST + 25 - s.age) * 10 << 24) | WHITE;
                }
                if (color != 0) graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), color);
            }
        });

        WorldRenderEvents.AFTER_TRANSLUCENT.register(this::render);
    }

    private void render(WorldRenderContext context) {
        if (STRIKES.isEmpty() || context.consumers() == null || context.matrixStack() == null) return;
        out = context.consumers().getBuffer(RenderType.lightning());
        pose = context.matrixStack().last().pose();
        cam = context.camera().getPosition();
        for (Strike s : STRIKES) draw(s);
        if (context.consumers() instanceof MultiBufferSource.BufferSource source) {
            source.endBatch(RenderType.lightning());
        }
    }

    private void draw(Strike s) {
        Vec3 c = s.data.center();
        Vec3 ground = new Vec3(c.x, s.data.ground() + 0.15, c.z);
        Vec3 sky = c.add(0, 18, 0);
        double age = s.age;

        if (s.age < BLAST) {
            double squeeze = s.age < 200 ? 1 : Math.max(0.08, 1 - (age - 200) / 45);
            // five seals appear one by one, stacking into the sky
            for (int layer = 0; layer < 5; layer++) {
                double grow = Math.min(1, (age - 50 - layer * 20) / 15);
                if (grow <= 0) continue;
                Vec3 at = c.add(0, 10 + layer * 7 * squeeze, 0);
                double radius = (18 - layer * 2.5) * grow * squeeze;
                double spin = age * (layer % 2 == 0 ? 0.02 : -0.03) * (s.age > PULL ? 3 : 1);
                ring(at, radius, spin, 40, layer % 2 == 0 ? GOLD : CYAN, 0.3);
                star(at, radius * 0.75, -spin, 5 + layer, 2, layer % 2 == 0 ? WHITE : VIOLET, 0.14);
            }
            // threads follow every mob
            var level = net.minecraft.client.Minecraft.getInstance().level;
            for (int id : s.data.mobs()) {
                var mob = level == null ? null : level.getEntity(id);
                if (mob == null) continue;
                Vec3 p = mob.position().add(0, mob.getBbHeight() / 2, 0);
                ring(p, 0.9, age * 0.2, 6, WHITE, 0.07);
                if (age > 40) glow(p, c, CYAN, 0.08);
            }
            // the core charges up
            if (s.age > PULL) {
                double size = Math.min(1, (age - PULL) / 60) * squeeze;
                ring(c, 4 * size, age * 0.3, 20, VIOLET, 0.5);
                ring(c, 2.5 * size, -age * 0.4, 20, WHITE, 0.3);
                // light sucked in from all around
                for (int i = 0; i < 24; i++) {
                    double a = i * 2.4;
                    double far = 25 * (1 - ((age * 0.04 + i * 0.13) % 1));
                    Vec3 dir = new Vec3(Math.cos(a), Math.sin(i * 1.7) * 0.6, Math.sin(a));
                    glow(c.add(dir.scale(far)), c.add(dir.scale(far + 2.5)), GOLD, 0.06);
                }
            }
        } else {
            double t = age - BLAST;
            double fade = t < 60 ? 1 : Math.max(0, 1 - (t - 60) / 60);
            double width = 6 * fade * Math.min(1, t / 6) * (1 + 0.12 * Math.sin(age * 2.5));
            Vec3 top = c.add(0, 120, 0);
            Vec3 deep = new Vec3(c.x, -64, c.z); // down the crater
            beam(deep, top, width * 2.2, VIOLET, 50 * fade);
            beam(deep, top, width * 1.3, CYAN, 110 * fade);
            beam(deep, top, width * 0.6, WHITE, 230 * fade);
            for (int arm = 0; arm < 3; arm++) {
                Vec3 last = null;
                for (int i = 0; i <= 36; i++) {
                    double a = i * 0.55 + age * 0.5 + arm * 2.094;
                    double r = width * 1.4 + Math.sin(i * 7.3 + age * 3) * 0.6;
                    Vec3 p = ground.add(Math.cos(a) * r, i * 1.3, Math.sin(a) * r);
                    if (last != null) glow(last, p, GOLD, 0.2 * fade);
                    last = p;
                }
            }
            // a new shockwave every second
            for (int wave = 0; wave < 4; wave++) {
                double w = t - wave * 20;
                if (w <= 0 || w > 40) continue;
                ring(ground.add(0, wave * 0.3, 0), w * 1.2, 0, 48, wave % 2 == 0 ? WHITE : CYAN, 1.2 * (1 - w / 40));
            }
            // falling stars in the aftermath
            for (int i = 0; i < 30; i++) {
                double fall = t * 0.45 - (i % 10);
                if (fall < 0 || fall > 30) continue;
                double a = i * 2.4, r = 5 + (i * 7 % 17);
                Vec3 p = ground.add(Math.cos(a) * r, 30 - fall, Math.sin(a) * r);
                glow(p, p.add(0, 1.8, 0), i % 2 == 0 ? GOLD : CYAN, 0.09);
            }
        }
    }

    private void ring(Vec3 center, double radius, double spin, int sides, int color, double width) {
        star(center, radius, spin, sides, 1, color, width);
    }

    /** Flat polygon (step 1) or star (step 2+). */
    private void star(Vec3 center, double radius, double spin, int points, int step, int color, double width) {
        for (int i = 0; i < points; i++) {
            double a = spin + i * Math.PI * 2 / points;
            double b = spin + (i + step) * Math.PI * 2 / points;
            glow(center.add(Math.cos(a) * radius, 0, Math.sin(a) * radius),
                    center.add(Math.cos(b) * radius, 0, Math.sin(b) * radius), color, width);
        }
    }

    private void glow(Vec3 a, Vec3 b, int color, double width) {
        beam(a, b, width * 2.5, color, 90);
        beam(a, b, width * 0.7, WHITE, 220);
    }

    /** A ribbon that always turns towards the camera. */
    private void beam(Vec3 a, Vec3 b, double width, int color, double alpha) {
        if (width <= 0 || alpha < 1) return;
        Vec3 side = b.subtract(a).cross(a.add(b).scale(0.5).subtract(cam)).normalize().scale(width);
        Vec3 p1 = a.add(side), p2 = a.subtract(side), p3 = b.subtract(side), p4 = b.add(side);
        int al = (int) Math.min(255, alpha);
        vertex(p1, color, al); vertex(p2, color, al); vertex(p3, color, al); vertex(p4, color, al);
        vertex(p4, color, al); vertex(p3, color, al); vertex(p2, color, al); vertex(p1, color, al);
    }

    private void vertex(Vec3 p, int color, int alpha) {
        out.addVertex(pose, (float) (p.x - cam.x), (float) (p.y - cam.y), (float) (p.z - cam.z))
                .setColor(color >> 16 & 255, color >> 8 & 255, color & 255, alpha);
    }
}
