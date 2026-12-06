package com.universalspacenav.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.universalspacenav.UniversalSpaceNavigation;
import com.universalspacenav.UsnConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Collision warning. At speed, looks along the direction you are travelling and outlines the blocks you are about to hit in
 * the world: cyan while far, amber then red (pulsing) as the time to impact drops.
 */
@EventBusSubscriber(modid = UniversalSpaceNavigation.MODID, value = Dist.CLIENT)
public final class IronCollision {
    private static final List<BlockPos> BLOCKS = new ArrayList<>();
    private static float tti = -1.0F;
    private static float dist = -1.0F;

    private IronCollision() {
    }

    /** Seconds until impact at the current speed, or -1 when nothing is in the way. */
    public static float tti() {
        return tti;
    }

    public static float distance() {
        return dist;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        BLOCKS.clear();
        tti = -1.0F;
        dist = -1.0F;
        if (p == null || mc.level == null || mc.isPaused() || !IronHud.active() || p.isSpectator()) return;
        if (!UsnConfig.CLIENT.collisionWarning.get()) return;
        Vec3 v = p.getDeltaMovement();
        double perTick = v.length();
        double speed = perTick * 20.0D;
        if (speed < 9.0D || p.onGround()) return;
        Vec3 d = v.scale(1.0D / perTick);
        Vec3 up = Math.abs(d.y) > 0.95D ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 u = d.cross(up).normalize();
        Vec3 w = d.cross(u).normalize();
        double look = Math.min(72.0D, speed * 3.0D);
        Vec3 origin = p.position().add(0.0D, p.getBbHeight() * 0.5D, 0.0D);
        double best = Double.MAX_VALUE;
        List<Object[]> hits = new ArrayList<>();
        for (int iu = -1; iu <= 1; iu++) {
            for (int iw = -1; iw <= 1; iw++) {
                Vec3 o = origin.add(u.scale(iu * 0.45D)).add(w.scale(iw * 0.8D));
                for (double t = 0.8D; t <= look; t += 0.5D) {
                    BlockPos bp = BlockPos.containing(o.add(d.scale(t)));
                    var st = mc.level.getBlockState(bp);
                    if (!st.getCollisionShape(mc.level, bp).isEmpty()) {
                        hits.add(new Object[] {bp, t});
                        if (t < best) best = t;
                        break;
                    }
                }
            }
        }
        if (hits.isEmpty()) return;
        Set<BlockPos> set = new LinkedHashSet<>();
        for (Object[] h : hits) {
            if ((double) h[1] <= best + 3.0D && set.size() < 36) set.add((BlockPos) h[0]);
        }
        BLOCKS.addAll(set);
        dist = (float) best;
        tti = (float) (best / speed);
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || BLOCKS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        var buf = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buf.getBuffer(RenderType.lines());
        Vec3 cam = e.getCamera().getPosition();
        float r, g, b, a;
        float pulse = 0.5F + 0.5F * Mth.sin(System.currentTimeMillis() * 0.02F);
        if (tti < 1.0F) {
            r = 1.0F;
            g = 0.1F;
            b = 0.1F;
            a = 0.65F + 0.35F * pulse;
        } else if (tti < 2.0F) {
            r = 1.0F;
            g = 0.62F;
            b = 0.1F;
            a = 0.8F;
        } else {
            r = 0.2F;
            g = 0.9F;
            b = 1.0F;
            a = 0.55F;
        }
        var ps = e.getPoseStack();
        for (BlockPos bp : BLOCKS) {
            AABB box = new AABB(bp).inflate(0.003D).move(-cam.x, -cam.y, -cam.z);
            LevelRenderer.renderLineBox(ps, vc, box, r, g, b, a);
        }
        buf.endBatch(RenderType.lines());
    }
}
