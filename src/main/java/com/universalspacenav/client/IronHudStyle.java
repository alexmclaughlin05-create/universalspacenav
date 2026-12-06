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

    /** Helmet frame (the glowing slits take the mode colour), edge darkening and faint scanlines. */
    static void visor(GuiGraphics g, int w, int h, int col, long now) {
        // vignette: horizontal edges drawn column by column, vertical edges as gradients
        int v = 46;
        for (int i = 0; i < v; i++) {
            int a = (int) (70 * Math.pow(1.0 - i / (double) v, 2));
            g.fill(i, 0, i + 1, h, a << 24);
            g.fill(w - 1 - i, 0, w - i, h, a << 24);
        }
        g.fillGradient(0, 0, w, 60, 0x66000000, 0x00000000);
        g.fillGradient(0, h - 70, w, h, 0x00000000, 0x77000000);

        // the frame picture; its light slits are white so the tint colours them
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        float r = ((col >> 16) & 255) / 255f, gg = ((col >> 8) & 255) / 255f, b = (col & 255) / 255f;
        float pulse = 0.82f + 0.18f * Mth.sin(now * 0.004f);
        RenderSystem.setShaderColor(Mth.lerp(0.55f, 1f, r) * pulse, Mth.lerp(0.55f, 1f, gg) * pulse,
                Mth.lerp(0.55f, 1f, b) * pulse, 0.97f);
        g.blit(VISOR, 0, 0, w, h, 0f, 0f, 1024, 576, 1024, 576);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);

        // scanlines
        int sl = 0x0C000000;
        for (int y = (int) ((now / 60) % 4); y < h; y += 4) g.fill(0, y, w, y + 1, sl);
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
