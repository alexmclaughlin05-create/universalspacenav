package com.universalspacenav.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;

/**
 * Smooth vector drawing for the HUD: thin anti-aliased looking lines, glows, arcs and gradient polygons built from
 * sub-pixel quads (the normal GUI fill snaps everything to chunky pixels). Call begin(), add shapes, then end().
 * The pose must not change between begin and end.
 */
final class HudGfx {
    private static BufferBuilder bb;
    private static Matrix4f m;
    /** One device pixel in the current pose's units. Line widths below are given in device pixels. */
    static float unit = 1.0F;

    private HudGfx() {
    }

    static void begin(GuiGraphics g) {
        g.flush();
        m = new Matrix4f(g.pose().last().pose());
        double gs = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
        unit = (float) (1.0D / Math.max(0.1D, gs * Math.max(0.05F, Math.abs(m.m00()))));
        bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
    }

    static void end() {
        if (bb == null) return;
        MeshData md = bb.build();
        bb = null;
        if (md == null) return;
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        BufferUploader.drawWithShader(md);
    }

    private static void v(float x, float y, int c) {
        bb.addVertex(m, x, y, 0.0F).setColor(c);
    }

    /** Thick line from (x0,y0) to (x1,y1), colour fading from c0 to c1. */
    static void line(float x0, float y0, float x1, float y1, float w, int c0, int c1) {
        if (bb == null) return;
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1.0E-4F) return;
        w *= unit;
        float nx = -dy / len * w * 0.5F;
        float ny = dx / len * w * 0.5F;
        v(x0 + nx, y0 + ny, c0);
        v(x0 - nx, y0 - ny, c0);
        v(x1 - nx, y1 - ny, c1);
        v(x1 + nx, y1 + ny, c1);
    }

    static void line(float x0, float y0, float x1, float y1, float w, int c) {
        line(x0, y0, x1, y1, w, c, c);
    }

    /** A line with a soft glow around it. */
    static void glowLine(float x0, float y0, float x1, float y1, float w, int c0, int c1) {
        line(x0, y0, x1, y1, w * 4.0F, fade(c0, 0.10F), fade(c1, 0.10F));
        line(x0, y0, x1, y1, w * 2.2F, fade(c0, 0.18F), fade(c1, 0.18F));
        line(x0, y0, x1, y1, w, c0, c1);
    }

    static int fade(int argb, float f) {
        int a = Math.round(((argb >>> 24) & 255) * f);
        return (Math.min(255, Math.max(0, a)) << 24) | (argb & 0xFFFFFF);
    }

    /** Convex polygon as a fan around its centre, with a colour at the centre and one at the rim. */
    static void fan(float[] xs, float[] ys, int cCentre, int cRim) {
        if (bb == null) return;
        float cx = 0;
        float cy = 0;
        for (int i = 0; i < xs.length; i++) {
            cx += xs[i];
            cy += ys[i];
        }
        cx /= xs.length;
        cy /= ys.length;
        for (int i = 0; i < xs.length; i++) {
            int j = (i + 1) % xs.length;
            v(cx, cy, cCentre);
            v(xs[i], ys[i], cRim);
            v(xs[j], ys[j], cRim);
            v(xs[j], ys[j], cRim);
        }
    }

    /** Vertical gradient quad. */
    static void rect(float x0, float y0, float x1, float y1, int top, int bottom) {
        if (bb == null) return;
        v(x0, y0, top);
        v(x0, y1, bottom);
        v(x1, y1, bottom);
        v(x1, y0, top);
    }

    static void arc(float cx, float cy, float r, float a0, float a1, float w, int c0, int c1) {
        int n = Math.max(4, (int) (Math.abs(a1 - a0) * r / 3.0F));
        float px = cx + (float) Math.cos(a0) * r;
        float py = cy + (float) Math.sin(a0) * r;
        for (int i = 1; i <= n; i++) {
            float t = i / (float) n;
            float a = a0 + (a1 - a0) * t;
            float x = cx + (float) Math.cos(a) * r;
            float y = cy + (float) Math.sin(a) * r;
            float tt0 = (i - 1) / (float) n;
            line(px, py, x, y, w, lerp(c0, c1, tt0), lerp(c0, c1, t));
            px = x;
            py = y;
        }
    }

    static int lerp(int c0, int c1, float t) {
        int a = (int) (((c0 >>> 24) & 255) * (1 - t) + ((c1 >>> 24) & 255) * t);
        int r = (int) (((c0 >> 16) & 255) * (1 - t) + ((c1 >> 16) & 255) * t);
        int g = (int) (((c0 >> 8) & 255) * (1 - t) + ((c1 >> 8) & 255) * t);
        int b = (int) ((c0 & 255) * (1 - t) + (c1 & 255) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** Line clipped to a rectangle (Liang-Barsky), so wireframes stay inside their panel. */
    static void clippedLine(float x0, float y0, float x1, float y1, float minX, float minY, float maxX, float maxY, float w,
            int c0, int c1) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float t0 = 0.0F;
        float t1 = 1.0F;
        float[] p = {-dx, dx, -dy, dy};
        float[] q = {x0 - minX, maxX - x0, y0 - minY, maxY - y0};
        for (int i = 0; i < 4; i++) {
            if (Math.abs(p[i]) < 1.0E-6F) {
                if (q[i] < 0) return;
            } else {
                float t = q[i] / p[i];
                if (p[i] < 0) {
                    if (t > t1) return;
                    if (t > t0) t0 = t;
                } else {
                    if (t < t0) return;
                    if (t < t1) t1 = t;
                }
            }
        }
        line(x0 + dx * t0, y0 + dy * t0, x0 + dx * t1, y0 + dy * t1, w, lerp(c0, c1, t0), lerp(c0, c1, t1));
    }
}
