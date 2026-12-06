package com.universalspacenav.client;

import com.universalspacenav.UsnConfig;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The Stark Industries visor layout. Every block is drawn on its own, anchored to a screen edge,
 * scaled with the window and driven by real game and suit data. The middle of the view stays clear.
 */
final class StarkHud {
    private static final int RED = 0xFF4A4A;
    private static final int GREEN = 0x5CFF8A;
    private static final int GOLD = 0xFFD24A;
    private static final int WHITE = 0xFFFFFF;

    private static float k = 1f;
    private static int W, H;
    private static float baseOpacity = 1f;
    private static long lastFrame;
    private static float dt = 0.016f;

    // smoothed values
    private static int colCur = -1;
    private static float energySm = -1f;
    private static final float[] armSm = new float[4];
    private static float targetHpSm;
    private static float targetAlpha;
    private static float healthSm = 1f;
    private static IronHudExtras.Mode modePrev;
    private static IronHudExtras.Mode modeNow;
    private static long modeAt;

    // flight time estimate
    private static long etaT;
    private static float etaE = -1f;
    private static float etaRate;

    private static final String[] SLOT_NAMES = {"Helmet", "Chest", "Legs", "Boots"};
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET};
    private static final String[] MARVEL_ARMS = {"repulsor", "unibeam", "photon_blast", "flamethrower", "sonic_boom"};

    private StarkHud() {
    }

    // ------------------------------------------------------------------ small helpers

    private static int a(int rgb, int alpha) {
        return IronHud.argb(rgb, alpha);
    }

    private static float sm(float cur, float target, float speed) {
        return cur + (target - cur) * (1f - (float) Math.exp(-dt * speed));
    }

    private static int mixCol(int c1, int c2, float f) {
        f = Mth.clamp(f, 0f, 1f);
        int r = (int) (((c1 >> 16) & 255) * (1 - f) + ((c2 >> 16) & 255) * f);
        int g = (int) (((c1 >> 8) & 255) * (1 - f) + ((c2 >> 8) & 255) * f);
        int b = (int) ((c1 & 255) * (1 - f) + (c2 & 255) * f);
        return (r << 16) | (g << 8) | b;
    }

    private static void txt(GuiGraphics g, Font f, String s, int x, int y, int c) {
        HudFont.draw(g, f, s, x, y, c, false);
    }

    private static void bold(GuiGraphics g, Font f, String s, int x, int y, int c) {
        HudFont.draw(g, f, s, x, y, c, true);
    }

    private static void txtR(GuiGraphics g, Font f, String s, int xr, int y, int c) {
        HudFont.draw(g, f, s, xr - HudFont.w(f, s), y, c, false);
    }

    private static void scaled(GuiGraphics g, Font f, String s, int x, int y, float sc, int c, boolean center) {
        push(g);
        g.pose().translate(x, y, 0);
        g.pose().scale(sc, sc, 1f);
        int w = HudFont.w(f, s);
        HudFont.draw(g, f, s, center ? -w / 2 : 0, 0, c, false);
        pop(g);
    }

    private static void rectGlow(GuiGraphics g, int x1, int y1, int x2, int y2, int col, int alpha) {
        g.fill(x1, y1 - 1, x2, y2 + 2, a(col, alpha / 5));
        g.fill(x1, y1, x2, y2 + 1, a(col, alpha));
    }

    /** Projected holographic panel: cut corners, thin glowing outline, see-through body. */
    static void panel(GuiGraphics g, int x, int y, int w, int h, int col, int c) {
        float ch = Math.max(8f, c * 1.8f);
        float[] xs = {x + ch, x + w, x + w, x + w - ch, x, x};
        float[] ys = {y, y, y + h - ch, y + h, y + h, y + ch};
        int bright = a(col, 235);
        int mid = a(col, 150);
        int dim = a(col, 70);
        HudGfx.begin(g);
        HudGfx.fan(xs, ys, a(0x041626, 70), a(0x020C16, 26));
        HudGfx.glowLine(xs[0], ys[0], xs[1], ys[1], 1.2f, bright, dim);
        HudGfx.glowLine(xs[1], ys[1], xs[2], ys[2], 1.0f, dim, dim);
        HudGfx.glowLine(xs[2], ys[2], xs[3], ys[3], 1.2f, mid, bright);
        HudGfx.glowLine(xs[3], ys[3], xs[4], ys[4], 1.0f, bright, mid);
        HudGfx.glowLine(xs[4], ys[4], xs[5], ys[5], 1.2f, mid, bright);
        HudGfx.glowLine(xs[5], ys[5], xs[0], ys[0], 1.4f, bright, bright);
        // accent ticks on the cut corners
        HudGfx.line(xs[0] + 5, ys[0] + 3.2f, xs[0] + 22, ys[0] + 3.2f, 1.6f, a(col, 255));
        HudGfx.line(xs[3] - 22, ys[3] - 3.2f, xs[3] - 5, ys[3] - 3.2f, 1.6f, a(col, 255));
        HudGfx.line(x + 3.2f, ys[5] + 6, x + 3.2f, ys[5] + 20, 1.6f, a(col, 255));
        HudGfx.end();
    }

    /** One armour plate: translucent fill, glowing edge. mirror = the same plate on the other side of the body. */
    private static void plate(float cx, float y, float[][] pts, int colour, boolean mirror) {
        int n = pts.length;
        float[] xs = new float[n];
        float[] ys = new float[n];
        for (int i = 0; i < n; i++) {
            xs[i] = cx + (mirror ? -pts[i][0] : pts[i][0]);
            ys[i] = y + pts[i][1];
        }
        HudGfx.fan(xs, ys, HudGfx.fade(colour, 0.22f), HudGfx.fade(colour, 0.08f));
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            HudGfx.glowLine(xs[i], ys[i], xs[j], ys[j], 1.0f, HudGfx.fade(colour, 0.9f), HudGfx.fade(colour, 0.9f));
        }
    }

    private static void header(GuiGraphics g, Font f, String s, int x, int y, int col, int width) {
        bold(g, f, s, x, y, a(WHITE, 255));
        g.fill(x, y + 11, x + width, y + 12, a(col, 110));
        g.fill(x, y + 11, x + 26, y + 12, a(col, 255));
    }

    private static void seg(GuiGraphics g, int x, int y, int w, int h, int n, float frac, int col) {
        int gap = 2;
        int sw = (w - gap * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            int sx = x + i * (sw + gap);
            float local = Mth.clamp(frac * n - i, 0f, 1f);
            g.fill(sx, y, sx + sw, y + h, a(col, 40));
            if (local > 0f) g.fill(sx, y, sx + Math.max(1, Math.round(sw * local)), y + h, a(col, 235));
        }
    }

    private static void disc(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int y = -r; y <= r; y++) {
            int half = (int) Math.round(Math.sqrt(Math.max(0, r * r - y * y)));
            g.fill(cx - half, cy + y, cx + half + 1, cy + y + 1, color);
        }
    }

    static int depth;
    private static final java.util.Set<String> REPORTED = new java.util.HashSet<>();

    /** Runs one panel; a bug in it is logged once and drawn as nothing, instead of taking the whole HUD down. */
    private static void safe(GuiGraphics g, String id, Runnable r) {
        int d0 = depth;
        try {
            r.run();
        } catch (Throwable t) {
            while (depth > d0) {
                g.pose().popPose();
                depth--;
            }
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            if (REPORTED.add(id)) {
                com.universalspacenav.UniversalSpaceNavigation.LOGGER.error("Stark HUD panel '" + id + "' failed", t);
            }
            ERRORS = id + ": " + t.getClass().getSimpleName();
        }
    }

    static String ERRORS;

    static void push(GuiGraphics g) {
        g.pose().pushPose();
        depth++;
    }

    static void pop(GuiGraphics g) {
        g.pose().popPose();
        depth--;
    }

    /** After an error: pop whatever this HUD pushed and did not pop. */
    static void unwind(GuiGraphics g) {
        while (depth > 0) {
            g.pose().popPose();
            depth--;
        }
        depth = 0;
    }

    private static boolean begin(GuiGraphics g, String id, int idx, int ax, int ay, float pw, float ph, float mx,
            float my, long el) {
        UsnConfig.Panel pc = UsnConfig.CLIENT.panels.get(id);
        float s = k * pc.scale().get().floatValue();
        float ap = el < 3800L ? Mth.clamp((el - 200 - idx * 150) / 450f, 0f, 1f) : 1f;
        if (ap <= 0f) return false;
        float x0 = ax < 0 ? mx * k : ax > 0 ? W - mx * k - pw * s : (W - pw * s) / 2f;
        float y0 = ay < 0 ? my * k : ay > 0 ? H - my * k - ph * s : (H - ph * s) / 2f;
        x0 += pc.x().get() + ax * (1f - ap) * 40f;
        y0 += pc.y().get() + ay * (1f - ap) * 24f;
        push(g);
        g.pose().translate(x0, y0, 0);
        g.pose().scale(s, s, 1f);
        IronHud.setOpacity(baseOpacity * pc.alpha().get().floatValue() * ap);
        return true;
    }

    private static void end(GuiGraphics g) {
        pop(g);
        IronHud.setOpacity(baseOpacity);
    }

    // ------------------------------------------------------------------ entry point

    static void render(GuiGraphics g, Minecraft mc, LocalPlayer p, ClientLevel level, float pt, long now,
            IronHudExtras.Mode mode, int targetCol, float energy, IronHud.Blip target, int override) {
        Font font = mc.font;
        var cfg = UsnConfig.CLIENT;
        W = g.guiWidth();
        H = g.guiHeight();
        baseOpacity = IronHud.opacity();
        dt = lastFrame == 0 ? 0.016f : Mth.clamp((now - lastFrame) / 1000f, 0.001f, 0.1f);
        lastFrame = now;
        k = Mth.clamp(Math.min(W / 960f, H / 540f) * cfg.ironHudScale.get().floatValue(), 0.55f, 2.0f);

        // colour and mode transitions
        if (colCur < 0) colCur = targetCol;
        colCur = mixCol(colCur, targetCol, 1f - (float) Math.exp(-dt * 6f));
        int col = colCur;
        if (modeNow != mode) {
            modePrev = modeNow;
            modeNow = mode;
            modeAt = now;
        }
        long el = now - IronHudExtras.bootStart();

        // smoothed data
        if (energy >= 0f) energySm = energySm < 0f ? energy : sm(energySm, energy, 5f);
        else energySm = -1f;
        healthSm = sm(healthSm, Mth.clamp(p.getHealth() / Math.max(1f, p.getMaxHealth()), 0f, 1f), 5f);
        trackEta(now, energy);

        if (cfg.helmetBorder.get()) IronHudStyle.visor(g, W, H, cfg.borderColor.get(), now);

        float ct = IronCollision.tti();
        if (ct >= 0f && ct < 1.2f) {
            int ra = (int) (70 * (1f - ct / 1.2f) * (0.6f + 0.4f * Mth.sin(now * 0.02f)));
            g.fillGradient(0, 0, W, 60, a(RED, ra), a(RED, 0));
            g.fillGradient(0, H - 60, W, H, a(RED, 0), a(RED, ra));
        }
        if (cfg.modReticle.get()) safe(g, "reticle", () -> reticle(g, col, now));

        if (cfg.modHorizon.get()) safe(g, "attitude", () -> attitude(g, font, col, p, mode, now));
        int idx = 0;
        if (cfg.modJarvis.get() && begin(g, "jarvis", idx++, -1, -1, 200, 92, 8, 8, el)) {
            safe(g, "jarvis", () -> jarvis(g, font, col, p, now, energy, mode));
            end(g);
        }
        if (cfg.modCompass.get() && begin(g, "compass", idx++, 0, -1, 330, 66, 0, 6, el)) {
            safe(g, "compass", () -> compass(g, font, col, p, level, mode, override, now));
            end(g);
        }
        if (cfg.modInfo.get() && begin(g, "info", idx++, 1, -1, 190, 66, 8, 8, el)) {
            safe(g, "info", () -> info(g, font, col, p, level));
            end(g);
        }
        if (cfg.modDiagnostics.get() && begin(g, "diagnostics", idx++, -1, -1, 190, 164, 8, 106, el)) {
            safe(g, "diagnostics", () -> diagnostics(g, font, col, p, now));
            end(g);
        }
        if (cfg.modRadar.get() && begin(g, "radar", idx++, -1, 1, 190, 104, 8, 162, el)) {
            safe(g, "radar", () -> radar(g, font, col, p, now));
            end(g);
        }
        if (cfg.ironHudTerrain.get() && mode != IronHudExtras.Mode.STEALTH
                && begin(g, "terrain", idx++, -1, 1, 190, 76, 8, 80, el)) {
            safe(g, "terrain", () -> {
                panel(g, 0, 0, 190, 76, col, 6);
                push(g);
                g.pose().translate(5, 13, 0);
                IronHudTerrain.render(mc, g, font, col, p, level, 180, 58);
                pop(g);
                txt(g, font, "TERRAIN SCAN", 7, 3, a(WHITE, 240));
            });
            end(g);
        }
        if (cfg.modEnvironment.get() && begin(g, "environment", idx++, -1, 1, 190, 66, 8, 8, el)) {
            safe(g, "environment", () -> environment(g, font, col, p, level, mode));
            end(g);
        }
        if (cfg.modReactor.get() && begin(g, "reactor", idx++, 0, 1, 360, 30, 0, 64f / k, el)) {
            safe(g, "reactor", () -> reactor(g, font, col, p, now, mode));
            end(g);
        }
        boolean side = cfg.modSidePanel.get();
        if (side && cfg.modTarget.get() && begin(g, "target", idx++, 1, -1, 190, 112, 8, 80, el)) {
            safe(g, "targetLock", () -> targetLock(g, font, col, p, level, target, now));
            end(g);
        }
        if (side && cfg.modWeapons.get() && begin(g, "weapons", idx++, 1, -1, 190, 112, 8, 198, el)) {
            safe(g, "weapons", () -> weapons(g, font, col, p, now));
            end(g);
        }
        if (cfg.modScanner.get() && begin(g, "scanner", idx, 1, 1, 190, 92, 8, 8, el)) {
            safe(g, "scanner", () -> scanner(g, font, col, p, level));
            end(g);
        }

        if (cfg.modWarnings.get()) safe(g, "warnings", () -> warnings(g, font, p, energy, mode, now));
        if (ERRORS != null) g.drawString(font, "HUD panel error " + ERRORS, 6, H - 12, 0xFF5555, true);
        IronHud.setOpacity(baseOpacity);
    }

    // ------------------------------------------------------------------ jarvis + log

    private static void jarvis(GuiGraphics g, Font f, int col, LocalPlayer p, long now, float energy,
            IronHudExtras.Mode mode) {
        panel(g, 0, 0, 200, 92, col, 8);
        // arc reactor icon
        int cx = 26, cy = 24;
        float pulse = 0.6f + 0.4f * Mth.sin(now * 0.004f);
        IronHud.ellipse(g, cx, cy, 17, 17, a(col, 230), 70);
        IronHud.ellipse(g, cx, cy, 14, 14, a(col, 120), 56);
        for (int i = 0; i < 10; i++) {
            double an = (now * 0.0008) + i * Math.PI / 5;
            int x = cx + (int) Math.round(Math.cos(an) * 12);
            int y = cy + (int) Math.round(Math.sin(an) * 12);
            g.fill(x - 1, y - 1, x + 1, y + 1, a(col, 200));
        }
        triangle(g, cx, cy + 2, 7, a(WHITE, (int) (255 * pulse)));
        scaled(g, f, "STARK INDUSTRIES", 52, 5, 0.8f, a(WHITE, 255), false);
        String name = UsnConfig.CLIENT.ironHudAssistant.get().toUpperCase(Locale.ROOT);
        scaled(g, f, name, 52, 15, 1.5f, a(col, 255), false);
        // heartbeat line
        int hx = 52, hy = 38;
        for (int i = 0; i < 24; i++) {
            double ph = now * 0.006 - i * 0.5;
            int yo = (int) Math.round(Math.sin(ph) * (i % 8 == 3 ? 5 : 1.5));
            g.fill(hx + i * 2, hy + yo, hx + i * 2 + 2, hy + yo + 1, a(col, 160));
        }
        boolean nominal = IronHudExtras.warningList(p, energy, mode).isEmpty();
        txt(g, f, nominal ? "Systems Online" : "Attention Required", 104, 34, a(nominal ? col : RED, 255));
        g.fill(8, 48, 192, 49, a(col, 90));
        // log: new lines are typed out
        List<String[]> log = IronHudExtras.log(now);
        int shown = Math.min(log.size(), 4);
        int y = 53;
        if (shown == 0) {
            txt(g, f, "> " + IronHudExtras.markLabel(p) + " online", 8, y, a(WHITE, 215));
            txt(g, f, "> Suit link established", 8, y + 10, a(WHITE, 190));
            txt(g, f, "> Awaiting events", 8, y + 20, a(WHITE, 160));
        }
        for (int i = log.size() - shown; i < log.size(); i++) {
            String[] m = log.get(i);
            long age = Long.parseLong(m[1]);
            String t = m[0];
            int chars = (int) Math.max(0L, Math.min((long) t.length(), age / 20));
            String s = "> " + t.substring(0, chars);
            while (HudFont.w(f, s) > 186 && s.length() > 4) s = s.substring(0, s.length() - 1);
            boolean newest = i == log.size() - 1;
            txt(g, f, s, 8, y, a(WHITE, newest ? 245 : 150));
            y += 10;
        }
    }

    private static void triangle(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int i = -r; i <= r; i++) {
            int half = (int) Math.round((r - i) * 0.8) ;
            g.fill(cx - half, cy + i, cx + half + 1, cy + i + 1, color);
        }
    }

    // ------------------------------------------------------------------ compass + mode

    private static void compass(GuiGraphics g, Font f, int col, LocalPlayer p, ClientLevel level,
            IronHudExtras.Mode mode, int override, long now) {
        int cx = 165;
        int top = 14;
        float bearing = Mth.wrapDegrees(p.getYRot() + 180f);
        if (bearing < 0) bearing += 360f;
        float ppd = 2.2f;
        // trapezoid frame
        IronHud.line(g, 10, 4, 320, 4, a(col, 200));
        IronHud.line(g, 10, 4, 30, 30, a(col, 120));
        IronHud.line(g, 320, 4, 300, 30, a(col, 120));
        g.fill(0, 3, 14, 5, a(RED, 230));
        g.fill(316, 3, 330, 5, a(RED, 230));
        g.fill(30, top + 16, 300, top + 17, a(col, 100));
        for (int deg = 0; deg < 360; deg += 5) {
            float d = Mth.wrapDegrees(deg - bearing);
            if (Math.abs(d) > 62f) continue;
            int x = cx + Math.round(d * ppd);
            boolean major = deg % 15 == 0;
            boolean cardinal = deg % 45 == 0;
            int al = (int) (255 * (1f - Math.abs(d) / 70f));
            g.fill(x, top + (cardinal ? 7 : major ? 11 : 13), x + 1, top + 17, a(col, al));
            if (cardinal) {
                String lab = switch (deg) {
                    case 0 -> "N";
                    case 45 -> "NE";
                    case 90 -> "E";
                    case 135 -> "SE";
                    case 180 -> "S";
                    case 225 -> "SW";
                    case 270 -> "W";
                    default -> "NW";
                };
                txt(g, f, lab, x - HudFont.w(f, lab) / 2, top - 4, a(deg == 0 ? RED : WHITE, al));
            }
        }
        if (UsnConfig.CLIENT.modWaypoints.get()) IronHudWorld.compassMarkers(g, f, level, p, cx, top, bearing, ppd, col);
        g.fill(cx - 2, top + 18, cx + 3, top + 19, a(RED, 255));
        g.fill(cx - 1, top + 19, cx + 2, top + 20, a(RED, 255));
        g.fill(cx, top + 20, cx + 1, top + 21, a(RED, 255));

        scaled(g, f, IronHudExtras.markLabel(p), cx, top + 26, 1.2f, a(WHITE, 255), true);
        // mode pill with a cross-fade when the mode changes
        long since = now - modeAt;
        float fade = Mth.clamp(since / 400f, 0f, 1f);
        int px = cx - 78, py = top + 40;
        panel(g, px, py, 156, 16, col, 4);
        String label = mode.label + " MODE";
        if (modePrev != null && fade < 1f) {
            String old = modePrev.label + " MODE";
            txt(g, f, old, cx - HudFont.w(f, old) / 2, py + 4, a(WHITE, (int) (255 * (1f - fade))));
        }
        txt(g, f, label, cx - HudFont.w(f, label) / 2, py + 4, a(WHITE, (int) (255 * (modePrev == null ? 1f : fade))));
        if (override != 0) txt(g, f, "M", px + 4, py + 4, a(GOLD, 220));
    }

    // ------------------------------------------------------------------ info (top right)

    private static void info(GuiGraphics g, Font f, int col, LocalPlayer p, ClientLevel level) {
        panel(g, 0, 0, 190, 66, col, 8);
        String dim = level.dimension().location().getPath().replace('_', ' ');
        dim = Character.toUpperCase(dim.charAt(0)) + dim.substring(1);
        long dt24 = level.getDayTime() % 24000L;
        int hour = (int) ((dt24 / 1000L + 6L) % 24L);
        int min = (int) ((dt24 % 1000L) * 60L / 1000L);
        String phase = hour >= 5 && hour < 8 ? "Dawn" : hour >= 8 && hour < 17 ? "Day" : hour >= 17 && hour < 20 ? "Dusk" : "Night";
        String weather = level.isThundering() ? "Thunderstorm" : level.isRaining() ? "Rain" : "Clear";
        // small icons
        g.fill(10, 8, 18, 16, a(col, 220));
        g.fill(12, 10, 16, 14, a(0x000000, 200));
        txt(g, f, dim, 24, 8, a(WHITE, 255));
        disc(g, 14, 27, 4, a(GOLD, 255));
        txt(g, f, String.format(Locale.ROOT, "%02d:%02d (%s)", hour, min, phase), 24, 23, a(WHITE, 255));
        g.fill(10, 38, 20, 41, a(col, 200));
        g.fill(12, 36, 17, 39, a(col, 200));
        txt(g, f, weather, 24, 36, a(WHITE, 255));
        BlockPos bp = p.blockPosition();
        txt(g, f, "X: " + bp.getX() + "  Y: " + bp.getY() + "  Z: " + bp.getZ(), 10, 51, a(col, 255));
    }

    // ------------------------------------------------------------------ suit diagnostics

    private static int partColor(int pc, int col) {
        if (pc < 0) return RED;
        if (pc < 25) return RED;
        if (pc < 60) return GOLD;
        return col;
    }

    private static void diagnostics(GuiGraphics g, Font f, int col, LocalPlayer p, long now) {
        panel(g, 0, 0, 190, 164, col, 8);
        header(g, f, "SUIT DIAGNOSTICS", 10, 6, col, 170);
        energyBlock(g, f, col, now, 8, 118);
        int[] pc = new int[4];
        for (int i = 0; i < 4; i++) pc[i] = IronHudExtras.integrity(p.getItemBySlot(SLOTS[i]));
        int cx = 36, y = 22;
        int ch = a(partColor(pc[0], col), 230), cb = a(partColor(pc[1], col), 230), cl = a(partColor(pc[2], col), 230),
                cf = a(partColor(pc[3], col), 230);
        // armour silhouette: every plate is its own glowing polygon, coloured by that part's integrity
        final float[][] helmet = {{-6, 0}, {6, 0}, {8, 6}, {7, 13}, {3, 17}, {-3, 17}, {-7, 13}, {-8, 6}};
        final float[][] neck = {{-3, 17}, {3, 17}, {3, 20}, {-3, 20}};
        final float[][] chest = {{-16, 20}, {16, 20}, {13, 36}, {8, 46}, {-8, 46}, {-13, 36}};
        final float[][] waist = {{-8, 46}, {8, 46}, {10, 54}, {-10, 54}};
        final float[][] pauldron = {{-20, 21}, {-14, 19}, {-15, 28}, {-21, 29}};
        final float[][] upperArm = {{-21, 29}, {-15, 28}, {-14, 42}, {-20, 43}};
        final float[][] foreArm = {{-20, 43}, {-14, 42}, {-14, 58}, {-19, 60}};
        final float[][] hand = {{-19, 60}, {-14, 58}, {-14, 64}, {-18, 65}};
        final float[][] thigh = {{-10, 54}, {-1, 54}, {-2, 72}, {-10, 72}};
        final float[][] shin = {{-10, 72}, {-2, 72}, {-3, 88}, {-10, 88}};
        final float[][] boot = {{-11, 88}, {-3, 88}, {-2, 94}, {-13, 94}};
        HudGfx.begin(g);
        plate(cx, y, helmet, ch, false);
        plate(cx, y, neck, cb, false);
        plate(cx, y, chest, cb, false);
        plate(cx, y, waist, cb, false);
        for (float[][] part : new float[][][] {pauldron, upperArm, foreArm, hand, thigh, shin, boot}) {
            int pcol = part == thigh || part == shin ? cl : part == boot ? cf : cb;
            plate(cx, y, part, pcol, false);
            plate(cx, y, part, pcol, true);
        }
        // visor slit and centre line
        HudGfx.line(cx - 4.5f, y + 8, cx + 4.5f, y + 8, 1.4f, a(WHITE, 200));
        HudGfx.line(cx, y + 20, cx, y + 46, 1.0f, a(col, 70));
        float sy = y + (float) ((Math.sin(now * 0.002) * 0.5 + 0.5) * 94);
        HudGfx.line(cx - 26, sy, cx + 26, sy, 1.2f, a(WHITE, 90), a(WHITE, 20));
        HudGfx.end();
        // arc reactor
        IronHud.ellipse(g, cx, y + 31, 5, 5, a(WHITE, 220), 18);
        triangle(g, cx, y + 31, 3, a(WHITE, (int) (170 + 80 * Mth.sin(now * 0.005f))));
        // bars
        for (int i = 0; i < 4; i++) {
            float target = pc[i] < 0 ? 0f : pc[i] / 100f;
            armSm[i] = sm(armSm[i], target, 6f);
            int ry = 24 + i * 24;
            int rc = partColor(pc[i], col);
            txt(g, f, SLOT_NAMES[i], 78, ry, a(WHITE, 255));
            txtR(g, f, pc[i] < 0 ? "MISSING" : pc[i] + "%", 182, ry, a(rc, 255));
            seg(g, 78, ry + 11, 104, 5, 10, armSm[i], rc);
        }
    }

    // ------------------------------------------------------------------ radar

    private static void radar(GuiGraphics g, Font f, int col, LocalPlayer p, long now) {
        panel(g, 0, 0, 190, 104, col, 8);
        final int R = 42;
        int cx = 52, cy = 52;
        double range = UsnConfig.CLIENT.ironHudRange.get();
        disc(g, cx, cy, R, a(0x02121C, 150));
        IronHud.ellipse(g, cx, cy, R, R, a(col, 230), 120);
        IronHud.ellipse(g, cx, cy, R * 2 / 3, R * 2 / 3, a(col, 110), 80);
        IronHud.ellipse(g, cx, cy, R / 3, R / 3, a(col, 90), 48);
        g.fill(cx - R, cy, cx + R + 1, cy + 1, a(col, 55));
        g.fill(cx, cy - R, cx + 1, cy + R + 1, a(col, 55));
        // sweep with a fading trail
        double sweep = (now % 2600L) / 2600.0 * Math.PI * 2.0;
        for (int i = 0; i < 14; i++) {
            double an = sweep - i * 0.05;
            IronHud.line(g, cx, cy, cx + (int) Math.round(Math.sin(an) * R), cy - (int) Math.round(Math.cos(an) * R),
                    a(col, 140 - i * 9));
        }
        // viewing cone
        for (int sg = -1; sg <= 1; sg += 2) {
            double an = Math.toRadians(35.0) * sg;
            IronHud.line(g, cx, cy, cx + (int) (Math.sin(an) * R), cy - (int) (Math.cos(an) * R), a(col, 90));
        }
        int[] counts = new int[5];
        for (int i = IronHud.BLIPS.size() - 1; i >= 0; i--) {
            IronHud.Blip b = IronHud.BLIPS.get(i);
            counts[b.kind]++;
            double rr = Math.sqrt(b.a * b.a + b.b * b.b);
            if (rr > range) continue;
            int bx = cx + (int) Math.round(b.a / range * R);
            int by = cy - (int) Math.round(b.b / range * R);
            int c = IronHud.kindColor(b.kind);
            boolean pulse = b.kind == IronHud.KIND_HOSTILE && (now / 300) % 2 == 0;
            g.fill(bx - 1, by - 1, bx + 2, by + 2, a(c, 255));
            if (pulse) IronHud.ellipse(g, bx, by, 3, 3, a(c, 150), 12);
            double dy = b.e.getY() - p.getY();
            if (dy > 3) g.fill(bx, by - 4, bx + 1, by - 3, a(c, 200));
            else if (dy < -3) g.fill(bx, by + 3, bx + 1, by + 4, a(c, 200));
        }
        // you
        triangle(g, cx, cy, 3, a(WHITE, 255));
        // legend
        String[] labels = {"Hostile", "Player", "Passive", "Neutral", "Ally"};
        int[] kinds = {IronHud.KIND_HOSTILE, IronHud.KIND_PLAYER, IronHud.KIND_LIFE, IronHud.KIND_NEUTRAL, IronHud.KIND_ALLY};
        for (int i = 0; i < 5; i++) {
            int y = 14 + i * 14;
            disc(g, 112, y + 4, 3, a(IronHud.kindColor(kinds[i]), 255));
            txt(g, f, labels[i], 120, y, a(WHITE, 235));
            txtR(g, f, String.valueOf(counts[kinds[i]]), 182, y, a(col, 255));
        }
        bold(g, f, "RADAR  " + (int) range + "m", 108, 3, a(WHITE, 255));
    }

    // ------------------------------------------------------------------ environment

    private static void environment(GuiGraphics g, Font f, int col, LocalPlayer p, ClientLevel level,
            IronHudExtras.Mode mode) {
        panel(g, 0, 0, 190, 66, col, 8);
        header(g, f, "ENVIRONMENTAL", 10, 4, col, 170);
        BlockPos bp = p.blockPosition();
        var biomeHolder = level.getBiome(bp);
        String biome = biomeHolder.unwrapKey().map(k -> k.location().getPath().replace('_', ' ')).orElse("unknown");
        biome = Character.toUpperCase(biome.charAt(0)) + biome.substring(1);
        float temp = biomeHolder.value().getBaseTemperature();
        String climate = temp < 0.15f ? "Freezing" : temp < 0.5f ? "Cold" : temp < 1.0f ? "Temperate" : temp < 1.5f ? "Warm" : "Hot";
        String atmo;
        boolean space = mode == IronHudExtras.Mode.SPACE;
        if (p.isUnderWater()) {
            atmo = "Air " + Math.max(0, Math.round(100f * p.getAirSupply() / Math.max(1, p.getMaxAirSupply()))) + "%";
        } else if (space) {
            atmo = ClientState.reserve >= 0 && ClientState.reserveMax > 0
                    ? "Reserve " + Math.round(100f * ClientState.reserve / ClientState.reserveMax) + "%" : "Vacuum / unknown";
        } else {
            atmo = "Breathable";
        }
        int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING, bp.getX(), bp.getZ());
        String depth = bp.getY() < surface - 3 ? "Underground " + (surface - bp.getY()) + " m" : "Surface";
        int light = level.getMaxLocalRawBrightness(bp);
        txt(g, f, "Biome: " + biome, 10, 18, a(WHITE, 240));
        txt(g, f, "Climate: " + climate + String.format(Locale.ROOT, " (%.1f)", temp), 10, 28, a(WHITE, 240));
        txt(g, f, "Atmosphere: " + atmo, 10, 38, a(space ? GOLD : GREEN, 255));
        txt(g, f, depth + "   Light: " + light, 10, 48, a(WHITE, 240));
    }

    // ------------------------------------------------------------------ arc reactor + stats

    private static void trackEta(long now, float energy) {
        if (energy < 0f) {
            etaE = -1f;
            return;
        }
        if (etaE < 0f) {
            etaE = energy;
            etaT = now;
            return;
        }
        if (now - etaT >= 1000L) {
            float rate = (etaE - energy) / ((now - etaT) / 1000f); // percent per second, positive while draining
            etaRate = etaRate * 0.6f + rate * 0.4f;
            etaE = energy;
            etaT = now;
        }
    }

    private static String flightTime(float energy) {
        if (energy < 0f) return "--";
        if (etaRate > 0.02f) {
            int sec = (int) (energy / etaRate);
            return sec >= 3600 ? ">1h" : String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60);
        }
        return "∞";
    }

    private static void reactor(GuiGraphics g, Font f, int col, LocalPlayer p, long now, IronHudExtras.Mode mode) {
        // slim telemetry strip: ALT / SPD / INTEGRITY / FLIGHT TIME
        for (int i = 0; i < 360; i += 2) {
            int al = (int) (150 * (1.0 - Math.abs(i - 180) / 180.0));
            g.fill(i, 28, i + 2, 29, a(col, al));
        }
        String alt = (int) p.getY() + " m";
        String spd = String.format(Locale.ROOT, "%.1f m/s", IronHudExtras.speed());
        int sum = 0, n = 0;
        for (int i = 0; i < 4; i++) {
            int v = IronHudExtras.integrity(p.getItemBySlot(SLOTS[i]));
            if (v >= 0) {
                sum += v;
                n++;
            }
        }
        String integ = n == 0 ? "--" : (sum / n) + "%";
        stat(g, f, 14, 2, "ALT", alt, col);
        stat(g, f, 100, 2, "SPD", spd, col);
        stat(g, f, 202, 2, "INTEGRITY", integ, col);
        stat(g, f, 286, 2, "FLIGHT TIME", flightTime(energySm < 0f ? -1f : energySm), col);
    }

    /** Small arc reactor + segmented energy bar, drawn inside the diagnostics panel. */
    private static void energyBlock(GuiGraphics g, Font f, int col, long now, int x, int y) {
        float en = energySm < 0f ? 1f : Mth.clamp(energySm / 100f, 0f, 1f);
        boolean low = energySm >= 0f && energySm < 20f;
        int bar = low && (now / 250) % 2 == 0 ? RED : col;
        float pulse = 0.55f + 0.45f * Mth.sin(now * (low ? 0.012f : 0.004f));
        int cx = x + 17, cy = y + 17;
        disc(g, cx, cy, 13, a(0x02101A, 160));
        IronHud.ellipse(g, cx, cy, 16, 16, a(col, 230), 120);
        int ticks = 24;
        for (int i = 0; i < ticks; i++) {
            double an = i * Math.PI * 2 / ticks - Math.PI / 2;
            boolean lit = i / (float) ticks < en;
            IronHud.line(g, cx + (int) Math.round(Math.cos(an) * 14), cy + (int) Math.round(Math.sin(an) * 14),
                    cx + (int) Math.round(Math.cos(an) * 11), cy + (int) Math.round(Math.sin(an) * 11),
                    a(lit ? bar : col, lit ? 230 : 45));
        }
        for (int i = 0; i < 8; i++) {
            double an = now * 0.0015 + i * 0.1;
            g.fill(cx + (int) Math.round(Math.cos(an) * 8), cy + (int) Math.round(Math.sin(an) * 8),
                    cx + (int) Math.round(Math.cos(an) * 8) + 1, cy + (int) Math.round(Math.sin(an) * 8) + 1,
                    a(WHITE, 150));
        }
        disc(g, cx, cy, 6, a(bar, (int) (60 + 70 * pulse)));
        triangle(g, cx, cy + 1, 5, a(WHITE, (int) (180 + 70 * pulse)));
        scaled(g, f, "SUIT ENERGY", x + 40, y + 2, 0.75f, a(WHITE, 220), false);
        scaled(g, f, energySm < 0f ? "--" : Math.round(energySm) + "%", x + 40, y + 11, 1.3f, a(bar, 255), false);
        seg(g, x + 40, y + 28, 134, 5, 14, en, bar);
    }

    private static void stat(GuiGraphics g, Font f, int x, int y, String label, String value, int col) {
        scaled(g, f, label, x, y, 0.7f, a(WHITE, 200), false);
        scaled(g, f, value, x, y + 8, 1.0f, a(WHITE, 255), false);
    }

    // ------------------------------------------------------------------ target lock

    private static void targetLock(GuiGraphics g, Font f, int col, LocalPlayer p, ClientLevel level,
            IronHud.Blip blip, long now) {
        LivingEntity e = blip == null ? null : blip.e;
        var look = Minecraft.getInstance().crosshairPickEntity;
        if (look instanceof LivingEntity le && le.isAlive() && le != p) e = le;
        targetAlpha = sm(targetAlpha, e == null ? 0f : 1f, 8f);
        int tc = 0xFF4A4A;
        panel(g, 0, 0, 190, 112, tc, 8);
        header(g, f, "TARGET LOCK", 10, 6, tc, 170);
        if (e == null) {
            txt(g, f, "NO TARGET", 10, 24, a(WHITE, 160));
            int sc = (int) ((now / 12) % 170);
            g.fill(10 + sc, 40, 12 + sc, 44, a(tc, 120));
            txt(g, f, "Scanning...", 10, 52, a(WHITE, 110));
            return;
        }
        // portrait
        int kc = blip != null && blip.e == e ? IronHud.kindColor(blip.kind) : tc;
        g.fill(10, 22, 40, 52, a(kc, 120));
        g.fill(10, 22, 40, 23, a(kc, 255));
        g.fill(10, 51, 40, 52, a(kc, 255));
        g.fill(10, 22, 11, 52, a(kc, 255));
        g.fill(39, 22, 40, 52, a(kc, 255));
        String nm = e.getName().getString();
        scaled(g, f, nm.substring(0, 1).toUpperCase(Locale.ROOT), 25, 30, 1.8f, a(WHITE, 240), true);
        if (nm.length() > 18) nm = nm.substring(0, 18);
        bold(g, f, nm, 48, 22, a(WHITE, 255));
        float hp = e.getHealth();
        float max = Math.max(1f, e.getMaxHealth());
        targetHpSm = sm(targetHpSm, hp / max, 8f);
        txt(g, f, String.format(Locale.ROOT, "HP: %.0f / %.0f", hp, max), 48, 33, a(WHITE, 255));
        g.fill(48, 44, 182, 48, a(0x400000, 200));
        g.fill(48, 44, 48 + Math.round(134 * Mth.clamp(targetHpSm, 0f, 1f)), 48, a(RED, 255));
        double armor = e.getAttributeValue(Attributes.ARMOR);
        txt(g, f, "Armor: " + Math.round(armor), 10, 58, a(WHITE, 240));
        double dist = Math.sqrt(e.distanceToSqr(p));
        txt(g, f, String.format(Locale.ROOT, "Distance: %.1f m", dist), 10, 68, a(WHITE, 240));
        txt(g, f, String.format(Locale.ROOT, "Δ Height: %+.1f m", e.getY() - p.getY()), 10, 78, a(WHITE, 240));
        String lv = IronHud.threatLevel(e);
        txt(g, f, "Threat:", 10, 90, a(WHITE, 240));
        txt(g, f, lv, 52, 90, a(IronHud.threatColor(lv), 255));
    }

    // ------------------------------------------------------------------ weapon systems

    private static void weapons(GuiGraphics g, Font f, int col, LocalPlayer p, long now) {
        panel(g, 0, 0, 190, 112, col, 8);
        header(g, f, "WEAPON SYSTEMS", 10, 6, col, 170);
        int y = 22;
        int rows = 0;
        if (ArsenalLink.available()) {
            int wcd = ArsenalLink.weaponCd();
            y = weaponRow(g, f, col, y, ArsenalLink.weapon() + " [Primary]", wcd <= 0 ? "READY" : String.format(Locale.ROOT, "CD %.1fs", wcd / 20f), wcd <= 0, true);
            int acd = ArsenalLink.abilityCd();
            y = weaponRow(g, f, col, y, ArsenalLink.ability(), acd <= 0 ? "READY" : String.format(Locale.ROOT, "CD %.1fs", acd / 20f), acd <= 0, false);
            rows += 2;
            if (ArsenalLink.shield() > 0) {
                y = weaponRow(g, f, col, y, "Shield", (ArsenalLink.shield() / 20) + "s", true, false);
                rows++;
            }
            if (ArsenalLink.overdrive() > 0) {
                y = weaponRow(g, f, col, y, "Overdrive", (ArsenalLink.overdrive() / 20) + "s", true, false);
                rows++;
            }
        }
        for (ItemStack st : p.getInventory().items) {
            if (rows >= 5) break;
            if (st.isEmpty()) continue;
            var id = BuiltInRegistries.ITEM.getKey(st.getItem());
            if (!"marvel".equals(id.getNamespace())) continue;
            boolean isArm = false;
            for (String m : MARVEL_ARMS) if (id.getPath().equals(m)) isArm = true;
            if (!isArm) continue;
            String name = id.getPath().replace('_', ' ');
            name = Character.toUpperCase(name.charAt(0)) + name.substring(1);
            boolean held = p.getMainHandItem() == st;
            boolean cd = p.getCooldowns().isOnCooldown(st.getItem());
            String state = cd ? "CD " + Math.round(p.getCooldowns().getCooldownPercent(st.getItem(), 0f) * 100f) + "%" : held ? "EQUIPPED" : "READY";
            y = weaponRow(g, f, col, y, name, state, !cd, held);
            rows++;
        }
        if (rows == 0) txt(g, f, "No weapons linked", 10, 24, a(WHITE, 150));
    }

    private static int weaponRow(GuiGraphics g, Font f, int col, int y, String name, String state, boolean ready,
            boolean primary) {
        if (primary) {
            g.fill(6, y - 3, 184, y + 11, a(col, 55));
            g.fill(6, y - 3, 8, y + 11, a(col, 255));
        }
        disc(g, 16, y + 4, 3, a(ready ? col : 0x889099, 255));
        String s = name;
        while (HudFont.w(f, s) > 100 && s.length() > 3) s = s.substring(0, s.length() - 1);
        txt(g, f, s, 26, y, a(WHITE, 255));
        txtR(g, f, state, 182, y, a(ready ? GREEN : GOLD, 255));
        return y + 16;
    }

    // ------------------------------------------------------------------ scanner

    private static void scanner(GuiGraphics g, Font f, int col, LocalPlayer p, ClientLevel level) {
        panel(g, 0, 0, 190, 92, col, 8);
        header(g, f, "SCANNER", 10, 5, col, 170);
        int players = 0, hostile = 0;
        for (IronHud.Blip b : IronHud.BLIPS) {
            if (b.kind == IronHud.KIND_PLAYER) players++;
            if (b.kind == IronHud.KIND_HOSTILE) hostile++;
        }
        int ore = IronHudExtras.oreCount();
        txt(g, f, "Entities: " + IronHud.BLIPS.size() + "  (Hostile " + hostile + ")", 10, 19, a(WHITE, 245));
        txt(g, f, "Players: " + players, 10, 30, a(WHITE, 245));
        txt(g, f, "Resources: " + (ore > 0 ? ore + " (Nearby)" : "none in 8 m"), 10, 41, a(WHITE, 245));
        txt(g, f, "Points of Interest: " + IronHudWorld.count(level), 10, 52, a(WHITE, 245));
        var death = p.getLastDeathLocation();
        if (death.isPresent() && death.get().dimension().equals(level.dimension())) {
            BlockPos dp = death.get().pos();
            double dx = dp.getX() + 0.5 - p.getX(), dz = dp.getZ() + 0.5 - p.getZ();
            txt(g, f, "Last death: " + Math.round(Math.sqrt(dx * dx + dz * dz)) + " m", 10, 63, a(GOLD, 230));
        }
        txt(g, f, "Ground: " + (IronHudExtras.agl() >= 0 && !p.onGround() ? IronHudExtras.agl() + " m" : "--"), 10, 74, a(col, 220));
    }

    // ------------------------------------------------------------------ warnings + reticle

    private static void warnings(GuiGraphics g, Font f, LocalPlayer p, float energy, IronHudExtras.Mode mode, long now) {
        List<String> list = IronHudExtras.warningList(p, energy, mode);
        if (list.isEmpty()) return;
        float flash = 0.55f + 0.45f * Mth.sin(now * 0.012f);
        int y = (int) (82 * k);
        int shown = 0;
        for (String s : list) {
            if (shown++ >= 4) break;
            int tw = HudFont.w(f, s);
            int shake = (now / 60) % 2 == 0 ? 1 : 0;
            int cx = W / 2 + shake;
            int pad = 14;
            g.fill(cx - tw / 2 - pad, y - 2, cx + tw / 2 + pad, y + 11, IronHud.argb(0x300000, 170));
            g.fill(cx - tw / 2 - pad, y - 2, cx - tw / 2 - pad + 2, y + 11, IronHud.argb(RED, (int) (255 * flash)));
            g.fill(cx + tw / 2 + pad - 2, y - 2, cx + tw / 2 + pad, y + 11, IronHud.argb(RED, (int) (255 * flash)));
            txt(g, f, "▲", cx - tw / 2 - pad + 4, y, IronHud.argb(RED, (int) (255 * flash)));
            txt(g, f, "▲", cx + tw / 2 + pad - 12, y, IronHud.argb(RED, (int) (255 * flash)));
            txt(g, f, s, cx - tw / 2, y, IronHud.argb(RED, (int) (255 * flash)));
            y += (int) (15 * Math.max(1f, k));
        }
    }

    /** Thin brackets and arcs around the middle of the view; nothing is drawn in the centre itself. */
    private static void reticle(GuiGraphics g, int col, long now) {
        int cx = W / 2, cy = H / 2;
        int bw = (int) (150 * k), bh = (int) (96 * k), len = (int) (18 * k);
        int c = IronHud.argb(col, 150);
        int[][] corners = {{-1, -1}, {1, -1}, {-1, 1}, {1, 1}};
        for (int[] cr : corners) {
            int x = cx + cr[0] * bw, y = cy + cr[1] * bh;
            g.fill(Math.min(x, x - cr[0] * len), y, Math.max(x, x - cr[0] * len) + 1, y + 1, c);
            g.fill(x, Math.min(y, y - cr[1] * len), x + 1, Math.max(y, y - cr[1] * len) + 1, c);
        }
        int rx = (int) (230 * k), ry = (int) (170 * k);
        for (int i = -28; i <= 28; i++) {
            double an = Math.toRadians(i * 1.6);
            int ox = (int) Math.round(Math.sin(an) * ry * 0.0 + Math.cos(an) * rx);
            int oy = (int) Math.round(Math.sin(an) * ry);
            IronHud.px(g, cx - ox, cy + oy, IronHud.argb(col, 70 + (Math.abs(i) < 6 ? 60 : 0)));
            IronHud.px(g, cx + ox, cy + oy, IronHud.argb(col, 70 + (Math.abs(i) < 6 ? 60 : 0)));
        }
    }

    // ------------------------------------------------------------------ attitude (pitch + roll)

    /** Roll arc over the reticle and a fading pitch ladder. Only in flight, kept thin so the centre stays clear. */
    private static void attitude(GuiGraphics g, Font f, int col, LocalPlayer p, IronHudExtras.Mode mode, long now) {
        boolean flying = mode == IronHudExtras.Mode.FLIGHT || p.getAbilities().flying
                || (!p.onGround() && IronHudExtras.speed() > 6.0);
        float want = flying ? 1f : 0f;
        attAlpha = sm(attAlpha, want, 5f);
        if (attAlpha < 0.03f) return;
        int al = (int) (255 * attAlpha);
        float roll = IronHudExtras.roll();
        float pitch = -p.getXRot();
        int cx = W / 2, cy = H / 2;
        float r = 118f * k;

        // roll scale: arc from -60 to +60 degrees over the top, rotates with the horizon
        push(g);
        g.pose().translate(cx, cy, 0);
        g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(roll));
        for (int d = -60; d <= 60; d += 5) {
            double an = Math.toRadians(d - 90);
            boolean major = d % 30 == 0;
            float len = major ? 9f * k : 5f * k;
            int x1 = (int) Math.round(Math.cos(an) * r), y1 = (int) Math.round(Math.sin(an) * r);
            int x2 = (int) Math.round(Math.cos(an) * (r - len)), y2 = (int) Math.round(Math.sin(an) * (r - len));
            IronHud.line(g, x1, y1, x2, y2, a(col, (int) ((major ? 200 : 110) * attAlpha)));
        }
        pop(g);
        // fixed roll pointer
        int py = cy - (int) r;
        IronHud.line(g, cx, py + 1, cx - 5, py - 6, a(WHITE, al));
        IronHud.line(g, cx, py + 1, cx + 5, py - 6, a(WHITE, al));
        IronHud.line(g, cx - 5, py - 6, cx + 5, py - 6, a(WHITE, al));

        // pitch ladder, rotated by roll, with an open middle
        push(g);
        g.pose().translate(cx, cy, 0);
        g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(roll));
        float ppd = 3.2f * k;
        for (int d = -40; d <= 40; d += 10) {
            float off = (pitch - d) * ppd;
            if (Math.abs(off) > r * 0.8f) continue;
            float fade = 1f - Math.abs(off) / (r * 0.8f);
            int a2 = (int) ((d == 0 ? 190 : 120) * fade * attAlpha);
            int in = (int) (30 * k), out = (int) ((d == 0 ? 78 : 52) * k);
            int y = Math.round(off);
            g.fill(-out, y, -in, y + 1, a(col, a2));
            g.fill(in, y, out, y + 1, a(col, a2));
            if (d != 0) {
                g.fill(-out, y + (d > 0 ? 0 : -3), -out + 1, y + (d > 0 ? 4 : 1), a(col, a2));
                g.fill(out - 1, y + (d > 0 ? 0 : -3), out, y + (d > 0 ? 4 : 1), a(col, a2));
                String t = String.valueOf(Math.abs(d));
                HudFont.draw(g, f, t, out + 3, y - 3, a(col, a2), false);
                HudFont.draw(g, f, t, -out - 3 - HudFont.w(f, t), y - 3, a(col, a2), false);
            }
        }
        pop(g);
        // readout
        String ro = String.format(Locale.ROOT, "P %+d\u00B0   R %+d\u00B0", Math.round(pitch), Math.round(roll));
        scaled(g, f, ro, cx, cy + (int) (r + 8 * k), 0.8f, a(col, al), true);
    }

    private static float attAlpha;
}
