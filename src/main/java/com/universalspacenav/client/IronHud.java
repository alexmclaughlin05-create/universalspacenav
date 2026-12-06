package com.universalspacenav.client;

import com.universalspacenav.UniversalSpaceNavigation;
import com.universalspacenav.UsnConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;

/**
 * Iron Man style scanner HUD. Drawn only while the player wears a Marvel Iron Man,
 * Iron Patriot or War Machine helmet. Everything is plain 2D drawing, arranged to look
 * like a hologram: a tilted radar disc with height stalks, a 3D terrain scan, a threat
 * list and a compass strip. It reads nothing from the Marvel mod, so it cannot break it.
 */
public final class IronHud {
    private static final int RED = 0xFF4A4A;
    private static final int GREEN = 0x5CFF8A;
    private static final int GOLD = 0xFFD24A;
    private static final int WHITE = 0xFFFFFF;
    private static final int WATER = 0x3F7BFF;
    private static final int YELLOW = 0xFFD24A;
    private static final int ALLY = 0x4AF0C8;

    /** Terrain scan radius in blocks (the scan is (2R+1) x (2R+1) columns). */
    private static final int TR = 14;
    private static final int TN = TR * 2 + 1;

    static final int KIND_HOSTILE = 0;
    static final int KIND_PLAYER = 1;
    static final int KIND_LIFE = 2;
    static final int KIND_NEUTRAL = 3;
    static final int KIND_ALLY = 4;
    private static boolean failed;

    static final class Blip {
        final LivingEntity e;
        final int kind;
        double dist;
        double a;
        double b;

        Blip(LivingEntity e, int kind) {
            this.e = e;
            this.kind = kind;
        }
    }

    static final List<Blip> BLIPS = new ArrayList<>();
    private static long lastScan = Long.MIN_VALUE;
    private static long lastTerrain = Long.MIN_VALUE;
    private static final float[] TERRAIN_DH = new float[TN * TN];
    private static final boolean[] TERRAIN_WATER = new boolean[TN * TN];
    private static final boolean[] TERRAIN_OK = new boolean[TN * TN];
    private static double groundBase;
    private static long combatUntil = 0L;
    /** 0 = automatic, 1 = forced combat, 2 = forced exploration. */
    private static int override = 0;
    private static DataComponentType<Float> energyType;
    private static boolean energyLooked;

    private IronHud() {
    }

    @EventBusSubscriber(modid = UniversalSpaceNavigation.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModBus {
        @SubscribeEvent
        public static void layers(RegisterGuiLayersEvent e) {
            e.registerAboveAll(ResourceLocation.fromNamespaceAndPath(UniversalSpaceNavigation.MODID, "iron_hud"),
                    IronHud::render);
        }
    }

    /** True while the player wears a Marvel Iron Man / Iron Patriot / War Machine helmet. */
    public static boolean wearingHelmet(Player p) {
        ItemStack s = p.getItemBySlot(EquipmentSlot.HEAD);
        if (s.isEmpty()) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(s.getItem());
        String ns = id.getNamespace();
        String path = id.getPath();
        if (!ns.equals("marvel") && !ns.equals("marvellegacy")) return false;
        if (!path.contains("helmet")) return false;
        return path.contains("iron_man") || path.contains("war_machine") || path.contains("iron_patriot");
    }

    /** Cycle automatic, then each mode in turn. Returns the new state name. */
    public static String cycleMode() {
        override = (override + 1) % (IronHudExtras.Mode.values().length + 1);
        return override == 0 ? "AUTO" : IronHudExtras.Mode.values()[override - 1].label;
    }

    static int kindColor(int kind) {
        return kind == KIND_HOSTILE ? RED : kind == KIND_PLAYER ? WHITE : kind == KIND_NEUTRAL ? YELLOW
                : kind == KIND_ALLY ? ALLY : GREEN;
    }

    /** True while the scanner HUD is on screen (wearing a helmet, enabled). */
    public static boolean active() {
        if (!UsnConfig.CLIENT.ironHud.get() || failed) return false;
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && wearingHelmet(p);
    }

    // ------------------------------------------------------------------ render

    private static void render(GuiGraphics g, DeltaTracker dt) {
        if (failed || !UsnConfig.CLIENT.ironHud.get()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        ClientLevel level = mc.level;
        if (p == null || level == null || mc.options.hideGui) return;
        if (!wearingHelmet(p)) {
            IronHudExtras.notWearing();
            return;
        }
        try {
            draw(g, mc, p, level, dt.getGameTimeDeltaPartialTick(false));
        } catch (Throwable t) {
            // never let a HUD bug crash the game: switch the HUD off for this session
            failed = true;
            UniversalSpaceNavigation.LOGGER.error("Iron Man scanner HUD switched off after an error", t);
        }
    }

    private static void draw(GuiGraphics g, Minecraft mc, LocalPlayer p, ClientLevel level, float pt) {
        var cfg = UsnConfig.CLIENT;
        opacity = cfg.ironHudOpacity.get().floatValue();
        Font font = mc.font;
        int w = g.guiWidth();
        int h = g.guiHeight();
        float s = UsnConfig.CLIENT.ironHudScale.get().floatValue();
        long now = net.minecraft.Util.getMillis();
        float pulse = 0.5F + 0.5F * Mth.sin(now * 0.006F);

        scan(mc, p, level);
        float energy = suitEnergy(p);

        int hostiles = 0;
        int life = 0;
        int players = 0;
        int hostilesNear = 0;
        Blip target = null;
        for (Blip b : BLIPS) {
            if (b.kind == KIND_HOSTILE) {
                hostiles++;
                if (b.dist <= 24.0D) hostilesNear++;
                if (target == null) target = b;
                if (b.e.getMaxHealth() >= 150.0F && target.e.getMaxHealth() < 150.0F) target = b;
            } else if (b.kind == KIND_PLAYER) players++;
            else life++;
        }
        if (hostilesNear > 0 || p.hurtTime > 0) combatUntil = now + 6000L;

        IronHudExtras.Mode mode = IronHudExtras.pickMode(p, level, now < combatUntil, override, energy);
        int col = mode == IronHudExtras.Mode.EXPLORATION ? UsnConfig.CLIENT.ironHudColor.get() : mode.color;
        if (mode == IronHudExtras.Mode.EMERGENCY && pulse < 0.5F) col = 0x9A1010;

        IronHudExtras.update(mc, p, level, now, mode, energy, hostilesNear, true);

        IronHudWorld.damageTick(p, now);

        frame(g, w, h, col, now);
        if (cfg.modCompass.get()) compass(g, font, w, col, p, level, mode, override);

        // targeting brackets, waypoint markers and the damage arc sit over the world
        if (cfg.modBrackets.get()) IronHudWorld.brackets(g, font, mc, w, h, col, pt, target, now);
        if (cfg.modWaypoints.get()) IronHudWorld.markers(g, font, mc, level, p, w, h);
        if (cfg.modDamageDirection.get()) IronHudWorld.damageArc(g, font, w, h, now);

        // radar: bottom left
        if (cfg.modRadar.get()) {
            g.pose().pushPose();
            g.pose().translate(18 + cfg.radarX.get(), h - 18 + cfg.radarY.get(), 0);
            g.pose().scale(s, s, 1);
            radar(g, font, col, p, now, hostiles, life, players);
            g.pose().popPose();
        }

        // suit diagnostics and mode readouts: top left
        if (cfg.modDiagnostics.get()) {
            g.pose().pushPose();
            g.pose().translate(18 + cfg.leftX.get(), 40 + cfg.leftY.get(), 0);
            g.pose().scale(s, s, 1);
            IronHudExtras.renderLeft(g, font, col, p, level, mode, energy);
            g.pose().popPose();
        }

        // right column
        if (cfg.modSidePanel.get()) {
            g.pose().pushPose();
            g.pose().translate(w - 18 + cfg.rightX.get(), 40 + cfg.rightY.get(), 0);
            g.pose().scale(s, s, 1);
            boolean fighting = mode == IronHudExtras.Mode.COMBAT
                    || (mode == IronHudExtras.Mode.EMERGENCY && hostiles > 0);
            if (fighting) {
                threats(g, font, col, hostiles, life, players, pulse);
                if (target != null) targetLock(g, font, col, p, target, pulse);
            } else if (mode == IronHudExtras.Mode.STEALTH) {
                threats(g, font, col, hostiles, life, players, pulse);
            } else {
                survey(g, font, col, p, level, hostiles, life, players);
            }
            g.pose().popPose();
        }

        // terrain scan: bottom right
        if (cfg.ironHudTerrain.get() && mode != IronHudExtras.Mode.STEALTH) {
            terrain(mc, g, font, col, p, level);
        }

        if (mode == IronHudExtras.Mode.FLIGHT && cfg.modHorizon.get()) {
            IronHudExtras.renderHorizon(g, font, col, w, h, p);
        }
        if (cfg.modWarnings.get()) IronHudExtras.renderWarnings(g, font, w, now, p, energy, mode);
        IronHudExtras.renderAssistant(g, font, w, h, col, now);
        if (cfg.modStatus.get()) status(g, font, w, h, col, p, level);
        IronHudExtras.renderBoot(g, font, w, h, col, now);
    }

    // ------------------------------------------------------------------ scanning

    private static void scan(Minecraft mc, LocalPlayer p, ClientLevel level) {
        long t = level.getGameTime();
        if (t - lastScan < 4 && lastScan != Long.MIN_VALUE && t >= lastScan) {
            for (Blip b : BLIPS) place(p, b);
            return;
        }
        lastScan = t;
        BLIPS.clear();
        double range = UsnConfig.CLIENT.ironHudRange.get();
        var box = p.getBoundingBox().inflate(range, Math.min(range, 40.0D), range);
        List<LivingEntity> found = level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e != p && e.isAlive() && !(e instanceof ArmorStand));
        for (LivingEntity e : found) {
            int kind;
            if (e instanceof Player) kind = KIND_PLAYER;
            else if (e instanceof TamableAnimal pet && pet.isOwnedBy(p)) kind = KIND_ALLY;
            else if (e instanceof NeutralMob nm) kind = nm.isAngryAt(p) ? KIND_HOSTILE : KIND_NEUTRAL;
            else if (e instanceof Enemy || (e instanceof Mob m && m.isAggressive())) kind = KIND_HOSTILE;
            else kind = KIND_LIFE;
            Blip b = new Blip(e, kind);
            place(p, b);
            if (b.dist <= range) BLIPS.add(b);
        }
        BLIPS.sort((x, y) -> Double.compare(x.dist, y.dist));
    }

    /** Position of an entity relative to the player: a = to the right, b = ahead. */
    private static void place(LocalPlayer p, Blip bl) {
        double dx = bl.e.getX() - p.getX();
        double dz = bl.e.getZ() - p.getZ();
        double yaw = Math.toRadians(p.getYRot());
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double rx = -Math.cos(yaw);
        double rz = -Math.sin(yaw);
        bl.a = dx * rx + dz * rz;
        bl.b = dx * fx + dz * fz;
        bl.dist = Math.sqrt(dx * dx + dz * dz);
    }

    // ------------------------------------------------------------------ drawing helpers

    /** Overall HUD opacity (config), set at the start of every frame. */
    private static float opacity = 1.0F;

    static int argb(int rgb, int a) {
        return (Mth.clamp(Math.round(a * opacity), 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    static int scale(int rgb, float f) {
        int r = Mth.clamp((int) (((rgb >> 16) & 255) * f), 0, 255);
        int gg = Mth.clamp((int) (((rgb >> 8) & 255) * f), 0, 255);
        int b = Mth.clamp((int) ((rgb & 255) * f), 0, 255);
        return (r << 16) | (gg << 8) | b;
    }

    static void px(GuiGraphics g, int x, int y, int c) {
        g.fill(x, y, x + 1, y + 1, c);
    }

    static void line(GuiGraphics g, int x0, int y0, int x1, int y1, int c) {
        if (y0 == y1) {
            g.fill(Math.min(x0, x1), y0, Math.max(x0, x1) + 1, y0 + 1, c);
            return;
        }
        if (x0 == x1) {
            g.fill(x0, Math.min(y0, y1), x0 + 1, Math.max(y0, y1) + 1, c);
            return;
        }
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1;
        int sy = y0 < y1 ? 1 : -1;
        int err = dx - dy;
        int guard = 0;
        while (guard++ < 600) {
            px(g, x0, y0, c);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 > -dy) {
                err -= dy;
                x0 += sx;
            }
            if (e2 < dx) {
                err += dx;
                y0 += sy;
            }
        }
    }

    /** A squashed circle (a circle seen from an angle). */
    static void ellipse(GuiGraphics g, int cx, int cy, int rx, int ry, int c, int steps) {
        for (int i = 0; i < steps; i++) {
            double a = (Math.PI * 2.0D) * i / steps;
            px(g, cx + (int) Math.round(Math.cos(a) * rx), cy + (int) Math.round(Math.sin(a) * ry), c);
        }
    }

    static void text(GuiGraphics g, Font font, String s, int x, int y, int c) {
        g.drawString(font, s, x, y, c, false);
    }

    static void textRight(GuiGraphics g, Font font, String s, int xRight, int y, int c) {
        g.drawString(font, s, xRight - font.width(s), y, c, false);
    }

    // ------------------------------------------------------------------ frame + compass

    private static void frame(GuiGraphics g, int w, int h, int col, long now) {
        int c = argb(col, 200);
        int dim = argb(col, 70);
        int m = 8;
        int len = 26;
        // corner brackets
        g.fill(m, m, m + len, m + 2, c);
        g.fill(m, m, m + 2, m + len, c);
        g.fill(w - m - len, m, w - m, m + 2, c);
        g.fill(w - m - 2, m, w - m, m + len, c);
        g.fill(m, h - m - 2, m + len, h - m, c);
        g.fill(m, h - m - len, m + 2, h - m, c);
        g.fill(w - m - len, h - m - 2, w - m, h - m, c);
        g.fill(w - m - 2, h - m - len, w - m, h - m, c);
        // thin edge lines with small ticks
        g.fill(m + len + 6, m, w / 2 - 150, m + 1, dim);
        g.fill(w / 2 + 150, m, w - m - len - 6, m + 1, dim);
        g.fill(m + len + 6, h - m - 1, w - m - len - 6, h - m, dim);
        for (int i = 0; i < 10; i++) {
            int y = h / 2 - 60 + i * 12;
            g.fill(m, y, m + (i % 3 == 0 ? 8 : 4), y + 1, dim);
            g.fill(w - m - (i % 3 == 0 ? 8 : 4), y, w - m, y + 1, dim);
        }
        // slow scan line sweeping down the visor
        float f = (now % 5000L) / 5000.0F;
        int sy = (int) (f * h);
        g.fill(0, sy, w, sy + 1, argb(col, 22));
        g.fill(0, sy - 1, w, sy, argb(col, 10));
        g.fill(0, sy + 1, w, sy + 2, argb(col, 10));
    }

    private static void compass(GuiGraphics g, Font font, int w, int col, LocalPlayer p, ClientLevel level, IronHudExtras.Mode mode, int override) {
        int cx = w / 2;
        int top = 14;
        int c = argb(col, 230);
        int dim = argb(col, 120);
        float bearing = Mth.wrapDegrees(p.getYRot() + 180.0F);
        if (bearing < 0) bearing += 360.0F;
        float ppd = 2.0F;
        g.fill(cx - 130, top + 16, cx + 130, top + 17, dim);
        for (int deg = 0; deg < 360; deg += 15) {
            float d = Mth.wrapDegrees(deg - bearing);
            if (Math.abs(d) > 62.0F) continue;
            int x = cx + Math.round(d * ppd);
            boolean cardinal = deg % 45 == 0;
            int a = (int) (255 * (1.0F - Math.abs(d) / 70.0F));
            g.fill(x, top + (cardinal ? 8 : 11), x + 1, top + 17, argb(col, a));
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
                int lc = (deg == 0) ? argb(RED, a) : argb(col, a);
                text(g, font, lab, x - font.width(lab) / 2, top - 2, lc);
            }
        }
        if (UsnConfig.CLIENT.modWaypoints.get()) {
            IronHudWorld.compassMarkers(g, font, level, p, cx, top, bearing, ppd, col);
        }
        // centre caret and bearing readout
        g.fill(cx - 1, top + 18, cx + 2, top + 19, c);
        g.fill(cx, top + 19, cx + 1, top + 21, c);
        String b = Math.round(bearing) + "°";
        text(g, font, b, cx - font.width(b) / 2, top + 23, c);
        String label = mode.label + " MODE" + (override == 0 ? "  [AUTO]" : "  [MANUAL]");
        text(g, font, label, cx - font.width(label) / 2, top + 35, argb(col, 255));
    }

    // ------------------------------------------------------------------ radar

    private static void radar(GuiGraphics g, Font font, int col, LocalPlayer p, long now,
            int hostiles, int life, int players) {
        final int R = 62;
        final int RY = 26; // tilted: looks like a disc seen from above at an angle
        int cx = R;
        int cy = -RY - 6;
        double range = UsnConfig.CLIENT.ironHudRange.get();

        // disc thickness (a darker copy underneath gives it depth)
        for (int i = 1; i <= 5; i++) {
            ellipse(g, cx, cy + i, R, RY, argb(scale(col, 0.35F), 160 - i * 22), 150);
        }
        // translucent floor of the disc, drawn as stacked horizontal slices
        for (int y = -RY; y <= RY; y += 2) {
            double k = 1.0D - (double) (y * y) / (RY * RY);
            int half = (int) (R * Math.sqrt(Math.max(0.0D, k)));
            g.fill(cx - half, cy + y, cx + half + 1, cy + y + 2, argb(scale(col, 0.25F), 52));
        }
        // range rings
        ellipse(g, cx, cy, R, RY, argb(col, 230), 160);
        ellipse(g, cx, cy, R * 2 / 3, RY * 2 / 3, argb(col, 110), 110);
        ellipse(g, cx, cy, R / 3, RY / 3, argb(col, 90), 70);
        // cross lines
        line(g, cx - R, cy, cx + R, cy, argb(col, 70));
        line(g, cx, cy - RY, cx, cy + RY, argb(col, 70));
        // field of view lines
        for (int sgn = -1; sgn <= 1; sgn += 2) {
            double a = Math.toRadians(35.0D) * sgn;
            line(g, cx, cy, cx + (int) (Math.sin(a) * R), cy - (int) (Math.cos(a) * RY), argb(col, 150));
        }
        // sweep with a fading trail
        double sweep = (now % 2600L) / 2600.0D * Math.PI * 2.0D;
        for (int i = 0; i < 10; i++) {
            double a = sweep - i * 0.045D;
            line(g, cx, cy, cx + (int) Math.round(Math.sin(a) * R), cy - (int) Math.round(Math.cos(a) * RY),
                    argb(col, 150 - i * 15));
        }
        // blips, far ones first so near ones sit in front
        double py = p.getY();
        for (int i = BLIPS.size() - 1; i >= 0; i--) {
            Blip b = BLIPS.get(i);
            double rr = Math.sqrt(b.a * b.a + b.b * b.b);
            if (rr > range) continue;
            int bx = cx + (int) Math.round(b.a / range * R);
            int by = cy - (int) Math.round(b.b / range * RY);
            int color = kindColor(b.kind);
            int stalk = (int) Mth.clamp((b.e.getY() - py) * 0.9D, -14.0D, 14.0D);
            // shadow on the disc, then the stalk, then the dot
            g.fill(bx - 1, by, bx + 2, by + 1, argb(color, 90));
            line(g, bx, by, bx, by - stalk, argb(color, 170));
            g.fill(bx - 1, by - stalk - 1, bx + 2, by - stalk + 2, argb(color, 255));
        }
        // you
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, argb(WHITE, 255));
        g.fill(cx, cy - 4, cx + 1, cy - 2, argb(WHITE, 255));

        text(g, font, "SCAN  " + (int) range + "m", 0, cy - RY - 14, argb(col, 255));
        String sub = "HOSTILE " + hostiles + "   LIFE " + life + "   PLAYERS " + players;
        text(g, font, sub, 0, cy + RY + 10, argb(col, 190));
    }

    // ------------------------------------------------------------------ threat list

    private static void threats(GuiGraphics g, Font font, int col, int hostiles, int life, int players, float pulse) {
        int wPanel = 176;
        int x = -wPanel; // panel runs from -wPanel to 0 (origin is the right margin)
        boolean alarm = false;
        for (Blip b : BLIPS) {
            if (b.kind == KIND_HOSTILE && b.dist < 12.0D) {
                alarm = true;
                break;
            }
        }
        int head = alarm ? argb(RED, 150 + (int) (105 * pulse)) : argb(col, 255);
        text(g, font, "THREAT ANALYSIS", x, 0, head);
        g.fill(x, 11, 0, 12, argb(alarm ? RED : col, 160));
        g.fill(x, 11, x + 38, 13, head);
        String state = hostiles == 0 ? "ALL CLEAR" : hostiles + " HOSTILE";
        int stateCol = hostiles == 0 ? argb(GREEN, 255) : argb(RED, 255);
        textRight(g, font, state, 0, 0, stateCol);
        text(g, font, "LIFE SIGNS " + (life + players), x, 16, argb(col, 200));

        int row = 0;
        for (Blip b : BLIPS) {
            if (b.kind != KIND_HOSTILE) continue;
            if (row >= 6) break;
            int y = 30 + row * 17;
            String name = b.e.getType().getDescription().getString().toUpperCase(java.util.Locale.ROOT);
            if (name.length() > 16) name = name.substring(0, 16);
            text(g, font, name, x, y, argb(RED, 255));
            textRight(g, font, (int) b.dist + "m", 0, y, argb(WHITE, 230));
            float hp = b.e.getMaxHealth() <= 0.0F ? 0.0F : Mth.clamp(b.e.getHealth() / b.e.getMaxHealth(), 0.0F, 1.0F);
            g.fill(x, y + 10, 0, y + 12, argb(RED, 60));
            g.fill(x, y + 10, x + Math.round(wPanel * hp), y + 12, argb(RED, 220));
            row++;
        }
        if (row == 0) {
            text(g, font, "NO HOSTILE SIGNATURES", x, 30, argb(GREEN, 200));
        } else if (hostiles > row) {
            text(g, font, "+" + (hostiles - row) + " MORE", x, 30 + row * 17, argb(RED, 180));
        }
    }

    // ------------------------------------------------------------------ 3D terrain scan

    private static void terrain(Minecraft mc, GuiGraphics g, Font font, int col, LocalPlayer p, ClientLevel level) {
        float s = UsnConfig.CLIENT.ironHudScale.get().floatValue();
        refreshTerrain(p, level);

        final int cell = 4;
        final int rowH = 2;
        final float hs = 1.5F;
        int panelW = TN * cell;
        int panelH = TN * rowH + 40;
        int w = g.guiWidth();
        int h = g.guiHeight();

        g.pose().pushPose();
        g.pose().translate(w - 18 - panelW * s + UsnConfig.CLIENT.terrainX.get(), h - 18 + UsnConfig.CLIENT.terrainY.get(), 0);
        g.pose().scale(s, s, 1);

        int cx0 = panelW / 2;
        int cy0 = -22 - TR * rowH; // ground line of the player's row

        // faint base plate
        for (int i = 0; i < 4; i++) {
            ellipse(g, cx0, cy0, TR * cell + i, TR * rowH + i / 2, argb(col, 50 - i * 10), 140);
        }
        ellipse(g, cx0, cy0, TR * cell, TR * rowH + 2, argb(col, 200), 160);

        // far rows first so near columns draw over them
        for (int b = TR; b >= -TR; b--) {
            for (int a = -TR; a <= TR; a++) {
                if (a * a + b * b > TR * TR) continue;
                int idx = (a + TR) * TN + (b + TR);
                if (!TERRAIN_OK[idx]) continue;
                float dh = TERRAIN_DH[idx];
                int gy = cy0 - b * rowH;
                int top = gy - Math.round(dh * hs);
                int sx = cx0 + a * cell - cell / 2;
                float f = 0.35F + 0.65F * ((dh + 12.0F) / 24.0F);
                int base = TERRAIN_WATER[idx] ? WATER : col;
                int topC = argb(scale(base, Mth.clamp(f, 0.2F, 1.0F)), 235);
                int frontC = argb(scale(base, Mth.clamp(f * 0.42F, 0.08F, 1.0F)), 215);
                g.fill(sx, top, sx + cell, gy + rowH, frontC);
                g.fill(sx, top, sx + cell, top + 1, topC);
            }
        }

        // entities standing on the scan
        for (int i = BLIPS.size() - 1; i >= 0; i--) {
            Blip bl = BLIPS.get(i);
            if (Math.abs(bl.a) > TR || Math.abs(bl.b) > TR) continue;
            if (bl.a * bl.a + bl.b * bl.b > TR * TR) continue;
            int color = kindColor(bl.kind);
            float dh = (float) Mth.clamp(bl.e.getY() - groundBase, -12.0D, 12.0D);
            int ex = cx0 + (int) Math.round(bl.a * cell);
            int ey = cy0 - (int) Math.round(bl.b * rowH) - Math.round(dh * hs);
            line(g, ex, ey, ex, ey - 8, argb(color, 220));
            g.fill(ex - 1, ey - 10, ex + 2, ey - 7, argb(color, 255));
        }
        // you
        int py = cy0;
        line(g, cx0, py, cx0, py - 12, argb(WHITE, 255));
        g.fill(cx0 - 2, py - 15, cx0 + 3, py - 11, argb(GOLD, 255));

        text(g, font, "TERRAIN SCAN", 0, cy0 - TR * rowH - 46, argb(col, 255));
        String alt = "ALT " + (int) p.getY();
        textRight(g, font, alt, panelW, cy0 - TR * rowH - 46, argb(col, 190));
        g.pose().popPose();
    }

    private static void refreshTerrain(LocalPlayer p, ClientLevel level) {
        long t = level.getGameTime();
        if (t - lastTerrain < 3 && lastTerrain != Long.MIN_VALUE && t >= lastTerrain) return;
        lastTerrain = t;
        double yaw = Math.toRadians(p.getYRot());
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double rx = -Math.cos(yaw);
        double rz = -Math.sin(yaw);
        double px = p.getX();
        double pz = p.getZ();
        int py = Mth.floor(p.getY());
        groundBase = p.getY();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean underground = !level.canSeeSky(p.blockPosition());
        for (int a = -TR; a <= TR; a++) {
            for (int b = -TR; b <= TR; b++) {
                int idx = (a + TR) * TN + (b + TR);
                if (a * a + b * b > TR * TR) {
                    TERRAIN_OK[idx] = false;
                    continue;
                }
                int wx = Mth.floor(px + a * rx + b * fx);
                int wz = Mth.floor(pz + a * rz + b * fz);
                pos.set(wx, py, wz);
                if (!level.hasChunkAt(pos)) {
                    TERRAIN_OK[idx] = false;
                    continue;
                }
                int surface;
                if (underground) {
                    // look for the floor near the player instead of the sky surface
                    surface = Integer.MIN_VALUE;
                    for (int y = py + 6; y >= py - 12; y--) {
                        pos.set(wx, y, wz);
                        if (!level.getBlockState(pos).isAir()) {
                            surface = y;
                            break;
                        }
                    }
                    if (surface == Integer.MIN_VALUE) {
                        TERRAIN_OK[idx] = false;
                        continue;
                    }
                } else {
                    surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING, wx, wz) - 1;
                }
                pos.set(wx, surface, wz);
                TERRAIN_WATER[idx] = level.getFluidState(pos).is(FluidTags.WATER);
                TERRAIN_DH[idx] = Mth.clamp((float) (surface + 1 - p.getY()), -12.0F, 12.0F);
                TERRAIN_OK[idx] = true;
            }
        }
    }

    // ------------------------------------------------------------------ target lock + survey

    private static String threatLevel(LivingEntity e) {
        float mh = e.getMaxHealth();
        if (mh >= 200.0F) return "EXTREME";
        if (mh >= 60.0F) return "HIGH";
        if (mh >= 24.0F) return "MEDIUM";
        return "LOW";
    }

    private static int threatColor(String level) {
        return switch (level) {
            case "EXTREME" -> 0xFF3030;
            case "HIGH" -> 0xFF7A30;
            case "MEDIUM" -> 0xFFD24A;
            default -> 0x5CFF8A;
        };
    }

    private static void targetLock(GuiGraphics g, Font font, int col, LocalPlayer p, Blip b, float pulse) {
        int wPanel = 176;
        int x = -wPanel;
        int y0 = 142;
        LivingEntity e = b.e;
        text(g, font, "TARGET LOCK", x, y0, argb(RED, 150 + (int) (105 * pulse)));
        g.fill(x, y0 + 11, 0, y0 + 12, argb(RED, 160));
        String name = e.getType().getDescription().getString().toUpperCase(java.util.Locale.ROOT);
        if (name.length() > 22) name = name.substring(0, 22);
        text(g, font, name, x, y0 + 16, argb(WHITE, 255));
        float hp = e.getHealth();
        float max = Math.max(1.0F, e.getMaxHealth());
        g.fill(x, y0 + 28, 0, y0 + 31, argb(RED, 60));
        g.fill(x, y0 + 28, x + Math.round(wPanel * Mth.clamp(hp / max, 0.0F, 1.0F)), y0 + 31, argb(RED, 230));
        text(g, font, "HP " + Math.round(hp) + " / " + Math.round(max), x, y0 + 35, argb(col, 255));
        textRight(g, font, "ARMOR " + e.getArmorValue(), 0, y0 + 35, argb(col, 255));
        String dmg = "--";
        try {
            if (e.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE)) {
                dmg = String.format(java.util.Locale.ROOT, "%.1f", e.getAttributeValue(Attributes.ATTACK_DAMAGE));
            }
        } catch (RuntimeException ignored) {
        }
        text(g, font, "DMG " + dmg, x, y0 + 47, argb(col, 255));
        textRight(g, font, "DIST " + (int) Math.round(Math.sqrt(b.dist * b.dist + Math.pow(e.getY() - p.getY(), 2))) + "m", 0,
                y0 + 47, argb(col, 255));
        int dy = (int) Math.round(e.getY() - p.getY());
        text(g, font, "HEIGHT " + (dy >= 0 ? "+" : "") + dy, x, y0 + 59, argb(col, 255));
        String lv = threatLevel(e);
        textRight(g, font, "THREAT " + lv, 0, y0 + 59, argb(threatColor(lv), 255));
    }

    private static void survey(GuiGraphics g, Font font, int col, LocalPlayer p, ClientLevel level,
            int hostiles, int life, int players) {
        int wPanel = 176;
        int x = -wPanel;
        text(g, font, "SURVEY", x, 0, argb(col, 255));
        g.fill(x, 11, 0, 12, argb(col, 160));
        g.fill(x, 11, x + 38, 13, argb(col, 255));
        String biome = level.getBiome(p.blockPosition()).unwrapKey()
                .map(k -> k.location().getPath()).orElse("unknown");
        biome = biome.replace('_', ' ').toUpperCase(java.util.Locale.ROOT);
        if (biome.length() > 24) biome = biome.substring(0, 24);
        text(g, font, "BIOME  " + biome, x, 18, argb(col, 230));
        long dayTime = level.getDayTime() % 24000L;
        int hour = (int) (((dayTime / 1000L) + 6L) % 24L);
        int minute = (int) ((dayTime % 1000L) * 60L / 1000L);
        String weather = level.isThundering() ? "STORM" : level.isRaining() ? "RAIN" : "CLEAR";
        text(g, font, String.format(java.util.Locale.ROOT, "TIME   %02d:%02d   %s", hour, minute, weather),
                x, 30, argb(col, 230));
        text(g, font, "LIFE " + (life + players) + "   HOSTILE " + hostiles, x, 42,
                hostiles == 0 ? argb(GREEN, 230) : argb(RED, 230));
        int row = 0;
        for (Blip b : BLIPS) {
            if (b.kind == KIND_HOSTILE) continue;
            if (row >= 5) break;
            int y = 58 + row * 12;
            String name = b.kind == KIND_PLAYER ? b.e.getName().getString()
                    : b.e.getType().getDescription().getString();
            name = name.toUpperCase(java.util.Locale.ROOT);
            if (name.length() > 18) name = name.substring(0, 18);
            text(g, font, name, x, y, argb(kindColor(b.kind), 255));
            textRight(g, font, (int) b.dist + "m", 0, y, argb(WHITE, 220));
            row++;
        }
        if (row == 0) text(g, font, "NO LIFE SIGNS IN RANGE", x, 58, argb(col, 150));
    }

    // ------------------------------------------------------------------ bottom status

    /** Marvel suit energy as a percent (0-100), lowest over the worn pieces, or -1 if unknown. */
    private static float suitEnergy(LocalPlayer p) {
        if (!energyLooked) {
            energyLooked = true;
            try {
                @SuppressWarnings("unchecked")
                DataComponentType<Float> t = (DataComponentType<Float>) BuiltInRegistries.DATA_COMPONENT_TYPE
                        .get(ResourceLocation.fromNamespaceAndPath("marvel", "energy"));
                energyType = t;
            } catch (Throwable ignored) {
                energyType = null;
            }
        }
        if (energyType == null) return -1.0F;
        float min = Float.MAX_VALUE;
        boolean any = false;
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            Float e = p.getItemBySlot(slot).get(energyType);
            if (e != null) {
                any = true;
                min = Math.min(min, e);
            }
        }
        return any ? Mth.clamp(min, 0.0F, 100.0F) : -1.0F;
    }

    private static void status(GuiGraphics g, Font font, int w, int h, int col, LocalPlayer p, ClientLevel level) {
        var v = p.getDeltaMovement();
        double speed = Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z) * 20.0D; // blocks per second
        int kmh = (int) Math.round(speed * 3.6D);
        int cx = w / 2;
        int c = argb(col, 230);

        // energy bar
        float en = suitEnergy(p);
        int bw = 180;
        int by = h - 62;
        if (en >= 0.0F) {
            int ec = en < 20.0F ? RED : en < 50.0F ? GOLD : col;
            g.fill(cx - bw / 2, by, cx + bw / 2, by + 5, argb(col, 50));
            g.fill(cx - bw / 2, by, cx - bw / 2 + Math.round(bw * en / 100.0F), by + 5, argb(ec, 235));
            for (int i = 1; i < 10; i++) {
                g.fill(cx - bw / 2 + bw * i / 10, by, cx - bw / 2 + bw * i / 10 + 1, by + 5, argb(0x000000, 120));
            }
            String es = "SUIT ENERGY " + Math.round(en) + "%";
            text(g, font, es, cx - font.width(es) / 2, by - 11, argb(ec, 255));
        } else {
            String es = "SUIT ENERGY --";
            text(g, font, es, cx - font.width(es) / 2, by - 4, argb(col, 150));
        }

        int y = h - 46;
        String a = "ALT " + (int) p.getY();
        String sp = "SPD " + kmh + " KM/H";
        float maxHp = Math.max(1.0F, p.getMaxHealth());
        String hp = "INTEGRITY " + Math.round(Mth.clamp(p.getHealth() / maxHp, 0.0F, 1.0F) * 100.0F) + "%";
        text(g, font, a, cx - 120 - font.width(a) / 2, y, c);
        text(g, font, sp, cx - font.width(sp) / 2, y, c);
        text(g, font, hp, cx + 120 - font.width(hp) / 2, y, c);

        BlockPos bp = p.blockPosition();
        String dim = level.dimension().location().getPath().replace('_', ' ').toUpperCase(java.util.Locale.ROOT);
        String xyz = "XYZ " + bp.getX() + "  " + bp.getY() + "  " + bp.getZ() + "   " + dim;
        text(g, font, xyz, cx - font.width(xyz) / 2, y + 13, argb(col, 200));
        g.fill(cx - 160, y - 4, cx + 160, y - 3, argb(col, 60));
    }
}
