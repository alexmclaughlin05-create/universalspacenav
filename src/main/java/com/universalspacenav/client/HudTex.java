package com.universalspacenav.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.universalspacenav.UniversalSpaceNavigation;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/**
 * Draws the Stark HUD texture pack: monochrome, transparent PNGs tinted at draw time, filtered linearly (the
 * .png.mcmeta files switch blur on), with free rotation, partial UV ranges and the 9-slice panel frame.
 * Sizes are the pack's own: source pixels / 4 gives the default GUI size.
 */
final class HudTex {
    private static final Map<String, ResourceLocation> CACHE = new HashMap<>();

    private HudTex() {
    }

    static ResourceLocation loc(String name) {
        return CACHE.computeIfAbsent(name, n -> ResourceLocation.fromNamespaceAndPath(UniversalSpaceNavigation.MODID,
                "textures/gui/stark/" + n + ".png"));
    }

    private static int col(int rgb, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255f)));
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    private static BufferBuilder bb;
    private static Matrix4f m;

    private static void begin(GuiGraphics g, String name) {
        g.flush();
        m = new Matrix4f(g.pose().last().pose());
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, loc(name));
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
    }

    private static void end() {
        MeshData md = bb.build();
        bb = null;
        if (md != null) BufferUploader.drawWithShader(md);
    }

    private static void vtx(float x, float y, float u, float v, int c) {
        bb.addVertex(m, x, y, 0f).setUv(u, v).setColor(c);
    }

    /** Batch: many quads of one texture in a single draw call (compass ticks, segments, blips). */
    static void batch(GuiGraphics g, String name) {
        begin(g, name);
    }

    static void put(float x, float y, float w, float h, int rgb, float alpha) {
        if (bb == null || alpha <= 0.003f) return;
        int c = col(rgb, alpha);
        vtx(x, y + h, 0f, 1f, c);
        vtx(x + w, y + h, 1f, 1f, c);
        vtx(x + w, y, 1f, 0f, c);
        vtx(x, y, 0f, 0f, c);
    }

    static void putUv(float x, float y, float w, float h, float u0, float u1, int rgb, float alpha) {
        if (bb == null || alpha <= 0.003f) return;
        int c = col(rgb, alpha);
        vtx(x, y + h, u0, 1f, c);
        vtx(x + w, y + h, u1, 1f, c);
        vtx(x + w, y, u1, 0f, c);
        vtx(x, y, u0, 0f, c);
    }

    static void endBatch() {
        if (bb != null) end();
    }

    /** Whole texture into the box (x, y, w, h). */
    static void draw(GuiGraphics g, String name, float x, float y, float w, float h, int rgb, float alpha) {
        drawUv(g, name, x, y, w, h, 0f, 1f, rgb, alpha);
    }

    /** Horizontal slice u0..u1 of the texture stretched over the box. */
    static void drawUv(GuiGraphics g, String name, float x, float y, float w, float h, float u0, float u1, int rgb,
            float alpha) {
        if (alpha <= 0.003f) return;
        int c = col(rgb, alpha);
        begin(g, name);
        vtx(x, y + h, u0, 1f, c);
        vtx(x + w, y + h, u1, 1f, c);
        vtx(x + w, y, u1, 0f, c);
        vtx(x, y, u0, 0f, c);
        end();
    }

    /** Texture of size w x h centred on (cx, cy), turned by deg degrees clockwise on screen. */
    static void drawRot(GuiGraphics g, String name, float cx, float cy, float w, float h, float deg, int rgb,
            float alpha) {
        if (alpha <= 0.003f) return;
        int c = col(rgb, alpha);
        double r = Math.toRadians(deg);
        float cs = (float) Math.cos(r), sn = (float) Math.sin(r);
        float hw = w / 2f, hh = h / 2f;
        begin(g, name);
        float[][] p = {{-hw, hh, 0f, 1f}, {hw, hh, 1f, 1f}, {hw, -hh, 1f, 0f}, {-hw, -hh, 0f, 0f}};
        for (float[] q : p) vtx(cx + q[0] * cs - q[1] * sn, cy + q[0] * sn + q[1] * cs, q[2], q[3], c);
        end();
    }

    /** The mirrored texture (left-right) in the box. */
    static void drawFlip(GuiGraphics g, String name, float x, float y, float w, float h, int rgb, float alpha) {
        drawUv(g, name, x, y, w, h, 1f, 0f, rgb, alpha);
    }

    /** panel_frame_9slice: corners keep their size (inset GUI units), edges stretch one way, centre stays empty. */
    static void nine(GuiGraphics g, float x, float y, float w, float h, float inset, int rgb, float alpha) {
        if (alpha <= 0.003f) return;
        inset = Math.min(inset, Math.min(w, h) / 2f);
        int c = col(rgb, alpha);
        float[] xs = {x, x + inset, x + w - inset, x + w};
        float[] ys = {y, y + inset, y + h - inset, y + h};
        float[] us = {0f, 0.25f, 0.75f, 1f};
        begin(g, "panel_frame_9slice");
        for (int j = 0; j < 3; j++) {
            for (int i = 0; i < 3; i++) {
                if (i == 1 && j == 1) continue;
                vtx(xs[i], ys[j + 1], us[i], us[j + 1], c);
                vtx(xs[i + 1], ys[j + 1], us[i + 1], us[j + 1], c);
                vtx(xs[i + 1], ys[j], us[i + 1], us[j], c);
                vtx(xs[i], ys[j], us[i], us[j], c);
            }
        }
        end();
    }
}
