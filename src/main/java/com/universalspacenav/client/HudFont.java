package com.universalspacenav.client;

import com.universalspacenav.UniversalSpaceNavigation;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

/** The smooth HUD typeface (Rajdhani, SIL OFL), used for every Stark HUD label instead of the pixel font. */
final class HudFont {
    private static final Style MEDIUM = Style.EMPTY.withFont(ResourceLocation.fromNamespaceAndPath(UniversalSpaceNavigation.MODID, "hud"));
    private static final Style BOLD = Style.EMPTY.withFont(ResourceLocation.fromNamespaceAndPath(UniversalSpaceNavigation.MODID, "hudb"));

    private HudFont() {
    }

    private static final java.util.HashMap<String, Component> CM = new java.util.HashMap<>();
    private static final java.util.HashMap<String, Component> CB = new java.util.HashMap<>();

    /** Styled components are cached by text so the HUD does not build new ones every frame. */
    static Component c(String s, boolean bold) {
        var m = bold ? CB : CM;
        Component c = m.get(s);
        if (c == null) {
            if (m.size() > 600) m.clear();
            c = Component.literal(s).withStyle(bold ? BOLD : MEDIUM);
            m.put(s, c);
        }
        return c;
    }

    static int w(Font f, String s) {
        return f.width(c(s, false));
    }

    static void draw(GuiGraphics g, Font f, String s, int x, int y, int color, boolean bold) {
        g.drawString(f, c(s, bold), x, y - 1, color, false);
    }
}
