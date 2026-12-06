package com.universalspacenav.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.universalspacenav.UniversalSpaceNavigation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Shared look of the scanner HUD: helmet visor frame, smoked-glass panels, vignette, scanlines. */
final class IronHudStyle {
    static final int AMBER = 0xFFB347;
    static final int ICE = 0xBFE9F5;
    private static final ResourceLocation VISOR =
            ResourceLocation.fromNamespaceAndPath(UniversalSpaceNavigation.MODID, "textures/gui/iron_visor.png");

    private IronHudStyle() {
    }

    /** Helmet frame tinted with the border colour, with an inner glow, edge darkening and faint scanlines. */
    static void visor(GuiGraphics g, int w, int h, int rgb, long now) {
        int v = 46;
        for (int i = 0; i < v; i++) {
            int al = (int) (34 * Math.pow(1.0 - i / (double) v, 2));
            g.fill(i, 0, i + 1, h, al << 24);
            g.fill(w - 1 - i, 0, w - i, h, al << 24);
        }
        // inner glow in the border colour
        int glow = 0x24000000 | (rgb & 0xFFFFFF);
        int none = rgb & 0xFFFFFF;
        g.fillGradient(0, 0, w, 44, glow, none);
        int hx0 = w / 2 - 98;
        int hx1 = w / 2 + 98;
        g.fillGradient(0, h - 44, hx0, h, none, glow);
        g.fillGradient(hx1, h - 44, w, h, none, glow);
        for (int i = 0; i < 30; i++) {
            int al = (int) (26 * Math.pow(1.0 - i / 30.0, 2));
            int c = (al << 24) | (rgb & 0xFFFFFF);
            g.fill(i, 44, i + 1, h - 44, c);
            g.fill(w - 1 - i, 44, w - i, h - 44, c);
        }

        // thin glowing visor rim: cut corners, open at the bottom centre so the vanilla hotbar stays clear
        float m = 9f;
        float ch = Math.min(70f, w * 0.06f);
        float pulse = 0.85f + 0.15f * Mth.sin(now * 0.004f);
        int c = IronHud.argb(rgb, (int) (190 * pulse));
        int d = IronHud.argb(rgb, 40);
        HudGfx.begin(g);
        float cx = w / 2f;
        float[][] segs = {
            {m + ch, m, cx - 120, m}, {cx + 120, m, w - m - ch, m},
            {w - m - ch, m, w - m, m + ch * 0.8f}, {w - m, m + ch * 0.8f, w - m, h - m - ch * 1.6f},
            {w - m, h - m - ch * 1.6f, w - m - ch, h - m}, {w - m - ch, h - m, hx1 + 20, h - m},
            {hx0 - 20, h - m, m + ch, h - m}, {m + ch, h - m, m, h - m - ch * 1.6f},
            {m, h - m - ch * 1.6f, m, m + ch * 0.8f}, {m, m + ch * 0.8f, m + ch, m}};
        for (float[] sg : segs) HudGfx.glowLine(sg[0], sg[1], sg[2], sg[3], 1.1f, c, c);
        // top notch pointing at the compass
        HudGfx.glowLine(cx - 120, m, cx - 100, m + 9, 1.1f, c, c);
        HudGfx.glowLine(cx - 100, m + 9, cx + 100, m + 9, 1.1f, c, c);
        HudGfx.glowLine(cx + 100, m + 9, cx + 120, m, 1.1f, c, c);
        HudGfx.end();
    }

    /** Dark smoked-glass panel with cut corners, thin rim and bright corner ticks. */
    static void glass(GuiGraphics g, int x, int y, int w, int h, int col) {
        int c = 5;
        int fill = 0x9E04090F;
        g.fill(x + c, y, x + w - c, y + h, fill);
        g.fill(x, y + c, x + c, y + h - c, fill);
        g.fill(x + w - c, y + c, x + w, y + h - c, fill);
        // top sheen
        g.fillGradient(x + c, y, x + w - c, y + 10, 0x2A9FDDEB, 0x00000000);
        int rim = IronHud.argb(col, 120);
        int bright = IronHud.argb(col, 255);
        g.fill(x + c, y, x + w - c, y + 1, rim);
        g.fill(x + c, y + h - 1, x + w - c, y + h, rim);
        g.fill(x, y + c, x + 1, y + h - c, rim);
        g.fill(x + w - 1, y + c, x + w, y + h - c, rim);
        // diagonal corner cuts
        for (int i = 0; i < c; i++) {
            g.fill(x + c - i - 1, y + i, x + c - i, y + i + 1, rim);
            g.fill(x + w - c + i, y + i, x + w - c + i + 1, y + i + 1, rim);
            g.fill(x + c - i - 1, y + h - i - 1, x + c - i, y + h - i, rim);
            g.fill(x + w - c + i, y + h - i - 1, x + w - c + i + 1, y + h - i, rim);
        }
        // bright ticks on two opposite corners
        g.fill(x + c, y, x + c + 14, y + 2, bright);
        g.fill(x, y + c, x + 2, y + c + 10, bright);
        g.fill(x + w - c - 14, y + h - 2, x + w - c, y + h, bright);
        g.fill(x + w - 2, y + h - c - 10, x + w, y + h - c, bright);
    }

    /** Header label with a little amber marker in front, used above panels. */
    static void title(GuiGraphics g, net.minecraft.client.gui.Font font, String s, int x, int y, int col) {
        g.fill(x, y + 1, x + 3, y + 8, IronHud.argb(AMBER, 255));
        IronHud.text(g, font, s, x + 6, y, IronHud.argb(AMBER, 255));
    }

    /** A soft dark strip along the left or right edge so text stays readable over bright worlds. */
    static void edgeShade(GuiGraphics g, int x, int y, int w, int h, boolean left) {
        for (int i = 0; i < w; i++) {
            float f = 1f - i / (float) w;
            int a = (int) (110 * f * f);
            int px = left ? x + i : x - i - 1;
            g.fill(px, y, px + 1, y + h, a << 24);
        }
    }
}
