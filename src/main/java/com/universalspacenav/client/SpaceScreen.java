package com.universalspacenav.client;

import com.universalspacenav.NavMode;
import com.universalspacenav.UsnConfig;
import com.universalspacenav.net.SetModePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Random;

/**
 * The destination menu. Three cards sit in the middle; picking one slides all three to the left and fades in
 * that destination's details on the right. Nothing is stored here: the highlighted card always follows the
 * mode the server last told us about, so a rejected click can never leave the screen out of step.
 */
public final class SpaceScreen extends Screen {
    private static final int CARD_W = 168, CARD_H = 54, GAP = 12, LEFT = 30;

    /** One destination card. mode == null means "not available yet". */
    private record Card(NavMode mode, String key, int c1, int c2, boolean ring) {
    }

    private static final Card[] CARDS = {
            new Card(NavMode.ARCANA, "arcana", 0xFFB48CFF, 0xFF5B3CC4, false),
            new Card(NavMode.AD_ASTRA, "ad_astra", 0xFFFFA05A, 0xFFC4452B, true),
            new Card(null, "neural", 0xFF7FF0FF, 0xFF2A7FA8, false),
    };

    private final long[] starSeed = new long[1];
    private float[] sx, sy, ss, sp;
    private int starCount;
    private long openedAt;
    private float slide;          // 0 = cards centred, 1 = cards on the left
    private long lastFrame;
    private Card selected;

    public SpaceScreen() {
        super(Component.translatable("universalspacenav.menu.title"));
    }

    @Override
    protected void init() {
        openedAt = System.nanoTime();
        lastFrame = openedAt;
        NavMode m = ClientState.mode;
        selected = null;
        slide = 0f;
        for (Card c : CARDS) {
            if (c.mode() == m) {
                selected = c;
                slide = 1f; // reopening keeps the details in view
            }
        }
        Random r = new Random(0x5EEDCAFEL);
        starCount = 140;
        sx = new float[starCount];
        sy = new float[starCount];
        ss = new float[starCount];
        sp = new float[starCount];
        for (int i = 0; i < starCount; i++) {
            sx[i] = r.nextFloat();
            sy[i] = r.nextFloat();
            ss[i] = 0.4f + r.nextFloat() * 1.2f;
            sp[i] = r.nextFloat() * 6.28f;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ layout

    private int cardX() {
        float t = ease(slide);
        int centred = (width - CARD_W) / 2;
        return Math.round(centred + (LEFT - centred) * t);
    }

    private int cardsTop() {
        int total = CARDS.length * CARD_H + (CARDS.length - 1) * GAP;
        return Math.max(46, (height - total) / 2 + 8);
    }

    private int cardY(int i) {
        return cardsTop() + i * (CARD_H + GAP);
    }

    private static float ease(float t) {
        return t * t * (3f - 2f * t);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
        lastFrame = now;
        float target = selected != null ? 1f : 0f;
        slide += (target - slide) * Math.min(1f, dt * 9f);
        if (Math.abs(target - slide) < 0.003f) slide = target;

        float time = (now - openedAt) / 1_000_000_000f;
        drawSpace(g, time);

        g.drawCenteredString(font, title, width / 2, 16, 0xFFFFE9B0);
        g.drawCenteredString(font, Component.translatable("universalspacenav.menu.subtitle"), width / 2, 28, 0xFF9FB0D8);

        int cx = cardX();
        for (int i = 0; i < CARDS.length; i++) {
            drawCard(g, CARDS[i], cx, cardY(i), mouseX, mouseY, time);
        }
        if (slide > 0.02f && selected != null) {
            drawDetails(g, selected, Math.min(1f, (slide - 0.35f) / 0.65f));
        }
    }

    private void drawSpace(GuiGraphics g, float time) {
        g.fillGradient(0, 0, width, height, 0xFF03030C, 0xFF0B0B24);
        // Soft glow behind everything so the screen has a middle.
        int gx = width / 2, gy = height / 2;
        for (int r = Math.min(width, height) / 2; r > 0; r -= 6) {
            int a = (int) (14f * (1f - (float) r / (Math.min(width, height) / 2f)));
            disc(g, gx, gy, r, (a << 24) | 0x2A2060);
        }
        for (int i = 0; i < starCount; i++) {
            float tw = 0.55f + 0.45f * (float) Math.sin(time * (0.8f + ss[i]) + sp[i]);
            int a = (int) (255 * Math.min(1f, tw * (0.5f + ss[i] * 0.4f)));
            int x = (int) (sx[i] * width), y = (int) (sy[i] * height);
            int col = (a << 24) | (ss[i] > 1.2f ? 0xFFF4D0 : 0xD8E4FF);
            g.fill(x, y, x + 1, y + 1, col);
            if (ss[i] > 1.35f) {
                g.fill(x - 1, y, x + 2, y + 1, (a / 3 << 24) | 0xFFFFFF);
                g.fill(x, y - 1, x + 1, y + 2, (a / 3 << 24) | 0xFFFFFF);
            }
        }
        // Planets: a big ringed one low right, a small cratered one top left, a distant moon.
        float drift = (float) Math.sin(time * 0.15f) * 3f;
        int bx = (int) (width * 0.86f), by = (int) (height * 0.86f + drift);
        int br = Math.max(46, Math.min(width, height) / 6);
        planet(g, bx, by, br, 0xFFE6A15A, 0xFF8A3B2A, 0xFF2A0C14);
        ring(g, bx, by, (int) (br * 1.75f), (int) (br * 0.38f), 0x88F2D8A0);
        planet(g, (int) (width * 0.1f), (int) (height * 0.2f - drift), Math.max(18, br / 3), 0xFF9FC8FF, 0xFF3A5FA8, 0xFF0C1030);
        planet(g, (int) (width * 0.7f), (int) (height * 0.12f + drift), Math.max(8, br / 7), 0xFFD8D8D8, 0xFF707070, 0xFF202020);
    }

    /** Filled disc, one horizontal strip per row. */
    private static void disc(GuiGraphics g, int cx, int cy, int r, int argb) {
        for (int dy = -r; dy <= r; dy++) {
            int dx = (int) Math.sqrt((double) r * r - (double) dy * dy);
            g.fill(cx - dx, cy + dy, cx + dx + 1, cy + dy + 1, argb);
        }
    }

    /** A disc shaded from a lit top-left to a dark bottom-right. */
    private static void planet(GuiGraphics g, int cx, int cy, int r, int lit, int mid, int dark) {
        for (int dy = -r; dy <= r; dy++) {
            int dx = (int) Math.sqrt((double) r * r - (double) dy * dy);
            for (int x = -dx; x <= dx; x += 2) {
                float lx = (x + r * 0.45f) / (r * 1.5f), ly = (dy + r * 0.45f) / (r * 1.5f);
                float d = Math.min(1f, Math.max(0f, (float) Math.sqrt(lx * lx + ly * ly)));
                int c = d < 0.5f ? mix(lit, mid, d * 2f) : mix(mid, dark, (d - 0.5f) * 2f);
                g.fill(cx + x, cy + dy, cx + x + 2, cy + dy + 1, c);
            }
        }
    }

    private static void ring(GuiGraphics g, int cx, int cy, int rx, int ry, int argb) {
        for (int a = 0; a < 360; a += 1) {
            double t = Math.toRadians(a);
            int x = cx + (int) (Math.cos(t) * rx), y = cy + (int) (Math.sin(t) * ry) - (int) (Math.cos(t) * ry * 0.45);
            g.fill(x, y, x + 2, y + 1, argb);
        }
    }

    private static int mix(int a, int b, float t) {
        int ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255;
        int br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
        return 0xFF000000 | (int) (ar + (br - ar) * t) << 16 | (int) (ag + (bg - ag) * t) << 8 | (int) (ab + (bb - ab) * t);
    }

    private boolean available(Card c) {
        return c.mode() != null;
    }

    private void drawCard(GuiGraphics g, Card c, int x, int y, int mx, int my, float time) {
        boolean on = c.mode() != null && c.mode() == ClientState.mode;
        boolean sel = c == selected;
        boolean hover = available(c) && mx >= x && mx < x + CARD_W && my >= y && my < y + CARD_H;
        int border = on ? 0xFFFFE9B0 : sel ? 0xFFB6C4F0 : hover ? 0xFF7C8CC0 : 0xFF3A4270;
        int fill = on ? 0xD0161838 : hover ? 0xC0121432 : 0xB00C0E24;
        g.fill(x - 1, y - 1, x + CARD_W + 1, y + CARD_H + 1, border);
        g.fill(x, y, x + CARD_W, y + CARD_H, fill);
        // planet badge
        int pr = 15, px = x + 12 + pr, py = y + CARD_H / 2;
        boolean locked = !available(c);
        int c1 = locked ? 0xFF6A7088 : c.c1(), c2 = locked ? 0xFF2C3044 : c.c2();
        planet(g, px, py, pr, c1, c2, 0xFF080A18);
        if (c.ring()) ring(g, px, py, pr + 9, 5, locked ? 0x66707890 : 0xAAF2D8A0);
        int tx = x + 12 + pr * 2 + 12;
        Component name = Component.translatable("universalspacenav.menu." + c.key());
        g.drawString(font, name, tx, y + 14, locked ? 0xFF8890A8 : 0xFFFFFFFF, true);
        Component sub = locked
                ? Component.translatable("universalspacenav.menu.soon")
                : on ? Component.translatable("universalspacenav.menu.active")
                : Component.translatable("universalspacenav.menu.click");
        g.drawString(font, sub, tx, y + 28, on ? 0xFFFFD27F : 0xFF8FA0C8, false);
    }

    private void drawDetails(GuiGraphics g, Card c, float fade) {
        fade = Math.max(0f, Math.min(1f, fade));
        int x = LEFT + CARD_W + 28, w = width - x - LEFT;
        if (w < 120) return;
        int top = cardsTop(), bottom = cardY(CARDS.length - 1) + CARD_H;
        int a = (int) (fade * 255);
        int panel = ((int) (fade * 0xC8) << 24) | 0x0A0C20;
        g.fill(x - 1, top - 1, x + w + 1, bottom + 1, ((int) (fade * 255) << 24) | 0x3A4270);
        g.fill(x, top, x + w, bottom, panel);

        int tx = x + 14, ty = top + 12, tw = w - 28;
        int white = (a << 24) | 0xFFFFFF, soft = (a << 24) | 0xB4C0E4, gold = (a << 24) | 0xFFD27F, dim = (a << 24) | 0x8A94B8;
        LocalPlayer p = Minecraft.getInstance().player;

        g.drawString(font, Component.translatable("universalspacenav.menu." + c.key()), tx, ty, gold, true);
        ty += 14;
        if (!available(c)) {
            for (FormattedCharSequence line : font.split(Component.translatable("universalspacenav.menu.neural.desc"), tw)) {
                g.drawString(font, line, tx, ty, soft, false);
                ty += 10;
            }
            return;
        }
        for (FormattedCharSequence line : font.split(Component.translatable("universalspacenav.menu." + c.key() + ".desc"), tw)) {
            g.drawString(font, line, tx, ty, soft, false);
            ty += 10;
        }
        ty += 6;
        g.fill(tx, ty, tx + tw, ty + 1, (a / 3 << 24) | 0x8FA0D0);
        ty += 7;

        int entry = c.mode() == NavMode.ARCANA ? UsnConfig.COMMON.arcanaAltitude.get() : UsnConfig.COMMON.adAstraAltitude.get();
        ty = row(g, "universalspacenav.menu.entry", Component.literal("Y " + entry), tx, ty, tw, dim, white);
        if (p != null) {
            ty = row(g, "universalspacenav.menu.altitude", Component.literal("Y " + (int) p.getY()), tx, ty, tw, dim, white);
            ty = row(g, "universalspacenav.menu.flight", Component.translatable(ClientEvents.method(p)), tx, ty, tw, dim, white);
        }
        ty = row(g, "universalspacenav.menu.protection", ClientEvents.sources(), tx, ty, tw, dim, white);
        if (ClientState.reserve >= 0) {
            int sec = ClientState.reserve / 20, max = ClientState.reserveMax / 20;
            ty = row(g, "universalspacenav.menu.oxygen", Component.literal(String.format("%d:%02d / %d:%02d", sec / 60, sec % 60, max / 60, max % 60)), tx, ty, tw, dim, white);
        }
        if (ClientState.suitEnergy >= 0) {
            ty = row(g, "universalspacenav.menu.suit", Component.literal(String.valueOf(ClientState.suitEnergy)), tx, ty, tw, dim, white);
        }
        if (ClientState.exoStored >= 0) {
            ty = row(g, "universalspacenav.menu.exo", Component.literal(ClientState.exoStored + " / " + ClientState.exoCap + " FE"), tx, ty, tw, dim, white);
        }
        ty += 4;
        boolean on = c.mode() == ClientState.mode;
        g.drawString(font, Component.translatable(on ? "universalspacenav.menu.set" : "universalspacenav.menu.setting"), tx, Math.min(ty, bottom - 14),
                on ? gold : soft, true);
    }

    private int row(GuiGraphics g, String labelKey, Component value, int x, int y, int w, int labelCol, int valueCol) {
        Component label = Component.translatable(labelKey);
        g.drawString(font, label, x, y, labelCol, false);
        int vx = x + Math.max(font.width(label) + 8, 92);
        List<FormattedCharSequence> lines = font.split(value, Math.max(40, x + w - vx));
        for (int i = 0; i < lines.size(); i++) {
            g.drawString(font, lines.get(i), vx, y + i * 10, valueCol, false);
        }
        return y + Math.max(1, lines.size()) * 10 + 3;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) {
            int cx = cardX();
            for (int i = 0; i < CARDS.length; i++) {
                int y = cardY(i);
                if (mx >= cx && mx < cx + CARD_W && my >= y && my < y + CARD_H) {
                    Card c = CARDS[i];
                    selected = c;
                    if (available(c) && c.mode() != ClientState.mode) {
                        PacketDistributor.sendToServer(new SetModePayload(c.mode()));
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (ClientEvents.MENU.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
}
