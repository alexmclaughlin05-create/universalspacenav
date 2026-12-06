package com.universalspacenav.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.universalspacenav.UniversalSpaceNavigation;
import com.universalspacenav.UsnConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Things drawn over the 3D world by the Iron Man scanner HUD: targeting brackets,
 * the damage direction arc and waypoint markers, plus the waypoint list itself
 * (saved in config/universalspacenav-waypoints.txt, managed with /usnwp).
 */
@EventBusSubscriber(modid = UniversalSpaceNavigation.MODID, value = Dist.CLIENT)
final class IronHudWorld {
    private static final int GOLD = 0xFFD24A;
    private static final int CYAN = 0x4AF0C8;
    private static final int WHITE = 0xFFFFFF;
    private static final int RED = 0xFF4A4A;

    /** Field of view the game actually used for the last world frame (degrees, vertical). */
    private static volatile double lastFov = 70.0D;

    private IronHudWorld() {
    }

    @SubscribeEvent
    public static void fov(ViewportEvent.ComputeFov e) {
        if (e.usedConfiguredFov()) lastFov = e.getFOV();
    }

    // ------------------------------------------------------------------ projection

    /** Screen position of a world point: {x, y, pixels per block at that depth, depth}. Null if behind you. */
    static float[] project(Minecraft mc, Vec3 pos, int w, int h) {
        Camera cam = mc.gameRenderer.getMainCamera();
        if (!cam.isInitialized()) return null;
        double yaw = Math.toRadians(cam.getYRot());
        double pitch = Math.toRadians(cam.getXRot());
        double lx = -Math.sin(yaw) * Math.cos(pitch);
        double ly = -Math.sin(pitch);
        double lz = Math.cos(yaw) * Math.cos(pitch);
        double rx = -Math.cos(yaw);
        double rz = -Math.sin(yaw);
        // up = right x look
        double ux = 0.0D * lz - rz * ly;
        double uy = rz * lx - rx * lz;
        double uz = rx * ly - 0.0D * lx;
        Vec3 c = cam.getPosition();
        double dx = pos.x - c.x;
        double dy = pos.y - c.y;
        double dz = pos.z - c.z;
        double z = dx * lx + dy * ly + dz * lz;
        if (z < 0.3D) return null;
        double xr = dx * rx + dz * rz;
        double yu = dx * ux + dy * uy + dz * uz;
        double f = 1.0D / Math.tan(Math.toRadians(lastFov) / 2.0D);
        double ndcX = xr / z * f * ((double) h / (double) w);
        double ndcY = yu / z * f;
        return new float[] {(float) (w / 2.0D * (1.0D + ndcX)), (float) (h / 2.0D * (1.0D - ndcY)),
                (float) (f / z * h / 2.0D), (float) z};
    }

    private static void corner(GuiGraphics g, int x, int y, int dx, int dy, int len, int th, int c) {
        g.fill(x, y, x + dx * len, y + dy * th, c);
        g.fill(x, y, x + dx * th, y + dy * len, c);
    }

    // ------------------------------------------------------------------ targeting brackets

    static void brackets(GuiGraphics g, Font font, Minecraft mc, int w, int h, int col, float pt,
            IronHud.Blip lock, long now) {
        int drawn = 0;
        float pulse = 0.5F + 0.5F * Mth.sin(now * 0.008F);
        for (IronHud.Blip b : IronHud.BLIPS) {
            if (drawn >= 10) break;
            boolean show = b.kind == IronHud.KIND_HOSTILE || b.kind == IronHud.KIND_PLAYER
                    || (b.kind == IronHud.KIND_NEUTRAL && b.dist <= 20.0D);
            if (!show) continue;
            LivingEntity e = b.e;
            double ex = Mth.lerp(pt, e.xo, e.getX());
            double ey = Mth.lerp(pt, e.yo, e.getY());
            double ez = Mth.lerp(pt, e.zo, e.getZ());
            Vec3 center = new Vec3(ex, ey + e.getBbHeight() * 0.5D, ez);
            float[] s = project(mc, center, w, h);
            if (s == null) continue;
            int x = (int) s[0];
            int y = (int) s[1];
            if (x < -40 || x > w + 40 || y < -40 || y > h + 40) continue;
            int halfH = (int) Mth.clamp(e.getBbHeight() * 0.5F * s[2], 7.0F, 90.0F);
            int halfW = (int) Mth.clamp(e.getBbWidth() * 0.5F * s[2], 6.0F, 90.0F);
            boolean isLock = b == lock;
            int color = IronHud.kindColor(b.kind);
            int len = Math.max(4, Math.min(halfW, halfH) * 45 / 100);
            int th = isLock ? 2 : 1;
            int a = isLock ? 255 : 190;
            int c = IronHud.argb(color, a);
            corner(g, x - halfW, y - halfH, 1, 1, len, th, c);
            corner(g, x + halfW, y - halfH, -1, 1, len, th, c);
            corner(g, x - halfW, y + halfH, 1, -1, len, th, c);
            corner(g, x + halfW, y + halfH, -1, -1, len, th, c);
            String label = (int) Math.round(b.dist) + "M";
            if (isLock || drawn < 3) {
                String nm = b.kind == IronHud.KIND_PLAYER ? e.getName().getString()
                        : e.getType().getDescription().getString();
                nm = nm.toUpperCase(Locale.ROOT);
                if (nm.length() > 16) nm = nm.substring(0, 16);
                label = nm + "  " + label;
            }
            IronHud.text(g, font, label, x - HudFont.w(font, label) / 2, y + halfH + 3, IronHud.argb(color, a));
            if (isLock) {
                int o = 4 + (int) (pulse * 3.0F);
                int c2 = IronHud.argb(color, 120);
                corner(g, x - halfW - o, y - halfH - o, 1, 1, len + 3, 1, c2);
                corner(g, x + halfW + o, y - halfH - o, -1, 1, len + 3, 1, c2);
                corner(g, x - halfW - o, y + halfH + o, 1, -1, len + 3, 1, c2);
                corner(g, x + halfW + o, y + halfH + o, -1, -1, len + 3, 1, c2);
                // rotating lock ring
                int rr = Math.max(halfW, halfH) + 12;
                for (int q = 0; q < 4; q++) {
                    double base = now * 0.0035D + q * Math.PI / 2;
                    for (int st = 0; st < 14; st++) {
                        double an = base + st * 0.055D;
                        g.fill(x + (int) Math.round(Math.cos(an) * rr), y + (int) Math.round(Math.sin(an) * rr),
                                x + (int) Math.round(Math.cos(an) * rr) + 2, y + (int) Math.round(Math.sin(an) * rr) + 2,
                                IronHud.argb(color, 200));
                    }
                }
                IronHud.text(g, font, "LOCK", x - HudFont.w(font, "LOCK") / 2, y - halfH - o - 11,
                        IronHud.argb(color, 150 + (int) (105 * pulse)));
                // health bar
                float hp = Mth.clamp(e.getHealth() / Math.max(1.0F, e.getMaxHealth()), 0.0F, 1.0F);
                g.fill(x - halfW, y + halfH + 14, x + halfW, y + halfH + 16, IronHud.argb(color, 60));
                g.fill(x - halfW, y + halfH + 14, x - halfW + Math.round(2 * halfW * hp), y + halfH + 16,
                        IronHud.argb(color, 230));
                // where it is heading in one second
                double vx = e.getX() - e.xo;
                double vy = e.getY() - e.yo;
                double vz = e.getZ() - e.zo;
                if (vx * vx + vy * vy + vz * vz > 0.0004D) {
                    float[] pr = project(mc, center.add(vx * 20.0D, vy * 20.0D, vz * 20.0D), w, h);
                    if (pr != null) {
                        IronHud.line(g, x, y, (int) pr[0], (int) pr[1], IronHud.argb(color, 150));
                        int px = (int) pr[0];
                        int py = (int) pr[1];
                        g.fill(px - 2, py - 2, px + 3, py + 3, IronHud.argb(color, 220));
                    }
                }
            }
            drawn++;
        }
    }

    // ------------------------------------------------------------------ damage direction

    private static int prevHurt;
    private static long dmgTime = Long.MIN_VALUE / 2;
    private static boolean dmgHasDir;
    private static double dmgAngle;
    private static String dmgName = "";
    private static int dmgDist;

    static void damageTick(LocalPlayer p, long now) {
        if (p.hurtTime > prevHurt && p.hurtTime > 0) {
            dmgTime = now;
            dmgHasDir = false;
            dmgName = "";
            dmgDist = 0;
            DamageSource src = p.getLastDamageSource();
            if (src != null) {
                if (src.getEntity() != null) {
                    dmgName = src.getEntity().getType().getDescription().getString().toUpperCase(Locale.ROOT);
                } else {
                    dmgName = src.type().msgId().toUpperCase(Locale.ROOT);
                }
                Vec3 sp = src.getSourcePosition();
                if (sp != null) {
                    double dx = sp.x - p.getX();
                    double dz = sp.z - p.getZ();
                    double yaw = Math.toRadians(p.getYRot());
                    double a = dx * -Math.cos(yaw) + dz * -Math.sin(yaw); // to your right
                    double b = dx * -Math.sin(yaw) + dz * Math.cos(yaw);  // ahead of you
                    dmgAngle = Math.atan2(a, b);
                    dmgDist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
                    dmgHasDir = true;
                }
            }
        }
        prevHurt = p.hurtTime;
    }

    static void damageArc(GuiGraphics g, Font font, int w, int h, long now) {
        long age = now - dmgTime;
        if (age < 0L || age > 2800L) return;
        float fade = 1.0F - age / 2800.0F;
        int cx = w / 2;
        int cy = h / 2;
        if (dmgHasDir) {
            for (int ring = 0; ring < 2; ring++) {
                int radius = 96 + ring * 6;
                for (int i = -4; i <= 4; i++) {
                    double ang = dmgAngle + i * 0.065D;
                    int x = cx + (int) Math.round(Math.sin(ang) * radius);
                    int y = cy - (int) Math.round(Math.cos(ang) * radius);
                    int alpha = (int) (255 * fade * (1.0F - Math.abs(i) / 6.0F) * (ring == 0 ? 1.0F : 0.6F));
                    g.fill(x - 1, y - 1, x + 2, y + 2, IronHud.argb(RED, alpha));
                }
            }
            // arrow tip pointing at the source
            int tx = cx + (int) Math.round(Math.sin(dmgAngle) * 86);
            int ty = cy - (int) Math.round(Math.cos(dmgAngle) * 86);
            int bx = cx + (int) Math.round(Math.sin(dmgAngle) * 70);
            int by = cy - (int) Math.round(Math.cos(dmgAngle) * 70);
            IronHud.line(g, bx, by, tx, ty, IronHud.argb(RED, (int) (255 * fade)));
        }
        String label = dmgHasDir && dmgDist > 0 ? "HIT BY " + dmgName + "  " + dmgDist + "M"
                : dmgName.isEmpty() ? "DAMAGE TAKEN" : "DAMAGE: " + dmgName;
        IronHud.text(g, font, label, cx - HudFont.w(font, label) / 2, cy + 112, IronHud.argb(RED, (int) (255 * fade)));
    }

    // ------------------------------------------------------------------ waypoints

    static final class Wp {
        final String name;
        final String dim;
        final int x;
        final int y;
        final int z;

        Wp(String name, String dim, int x, int y, int z) {
            this.name = name;
            this.dim = dim;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private static final List<Wp> WPS = new ArrayList<>();
    private static Wp home;
    private static String tracked = "";
    private static boolean loaded;

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("universalspacenav-waypoints.txt");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            Path f = file();
            if (!Files.exists(f)) return;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                String[] t = line.split("\\|");
                try {
                    if (t[0].equals("H") && t.length >= 5) {
                        home = new Wp("HOME", t[1], Integer.parseInt(t[2]), Integer.parseInt(t[3]), Integer.parseInt(t[4]));
                    } else if (t[0].equals("W") && t.length >= 6) {
                        WPS.add(new Wp(t[1], t[2], Integer.parseInt(t[3]), Integer.parseInt(t[4]), Integer.parseInt(t[5])));
                    } else if (t[0].equals("T") && t.length >= 2) {
                        tracked = t[1];
                    }
                } catch (NumberFormatException ignored) {
                    // skip a damaged line
                }
            }
        } catch (IOException | RuntimeException e) {
            UniversalSpaceNavigation.LOGGER.warn("Could not read the waypoint file", e);
        }
    }

    private static void save() {
        List<String> lines = new ArrayList<>();
        if (home != null) lines.add("H|" + home.dim + "|" + home.x + "|" + home.y + "|" + home.z);
        for (Wp w : WPS) lines.add("W|" + w.name + "|" + w.dim + "|" + w.x + "|" + w.y + "|" + w.z);
        if (!tracked.isEmpty()) lines.add("T|" + tracked);
        try {
            Files.write(file(), lines, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            UniversalSpaceNavigation.LOGGER.warn("Could not save the waypoint file", e);
        }
    }

    private static String dimOf(ClientLevel level) {
        return level.dimension().location().toString();
    }

    private static String clean(String n) {
        String s = n.replace('|', ' ').trim();
        if (s.length() > 24) s = s.substring(0, 24);
        return s;
    }

    static String addHere(String name) {
        load();
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        ClientLevel level = mc.level;
        if (p == null || level == null) return "No player.";
        String n = clean(name == null ? "" : name);
        if (n.isEmpty()) n = "WP " + (WPS.size() + 1);
        final String fn = n;
        WPS.removeIf(w -> w.name.equalsIgnoreCase(fn));
        WPS.add(new Wp(n, dimOf(level), p.getBlockX(), p.getBlockY(), p.getBlockZ()));
        tracked = n;
        save();
        return "Waypoint \"" + n + "\" saved at " + p.getBlockX() + " " + p.getBlockY() + " " + p.getBlockZ()
                + " and tracked.";
    }

    static String setHome() {
        load();
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        ClientLevel level = mc.level;
        if (p == null || level == null) return "No player.";
        home = new Wp("HOME", dimOf(level), p.getBlockX(), p.getBlockY(), p.getBlockZ());
        save();
        return "Home set at " + p.getBlockX() + " " + p.getBlockY() + " " + p.getBlockZ() + ".";
    }

    @SubscribeEvent
    public static void commands(RegisterClientCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("usnwp")
                .then(Commands.literal("add").executes(c -> {
                    String m = addHere("");
                    c.getSource().sendSuccess(() -> Component.literal("[USN] " + m), false);
                    return 1;
                }).then(Commands.argument("name", StringArgumentType.greedyString()).executes(c -> {
                    String m = addHere(StringArgumentType.getString(c, "name"));
                    c.getSource().sendSuccess(() -> Component.literal("[USN] " + m), false);
                    return 1;
                })))
                .then(Commands.literal("home").executes(c -> {
                    String m = setHome();
                    c.getSource().sendSuccess(() -> Component.literal("[USN] " + m), false);
                    return 1;
                }))
                .then(Commands.literal("track").then(Commands.argument("name", StringArgumentType.greedyString())
                        .executes(c -> {
                            load();
                            String n = clean(StringArgumentType.getString(c, "name"));
                            boolean ok = false;
                            for (Wp w : WPS) {
                                if (w.name.equalsIgnoreCase(n)) {
                                    tracked = w.name;
                                    ok = true;
                                }
                            }
                            if (ok) save();
                            final boolean found = ok;
                            c.getSource().sendSuccess(() -> Component.literal(
                                    "[USN] " + (found ? "Tracking \"" + n + "\"." : "No waypoint called \"" + n + "\".")), false);
                            return 1;
                        })))
                .then(Commands.literal("untrack").executes(c -> {
                    load();
                    tracked = "";
                    save();
                    c.getSource().sendSuccess(() -> Component.literal("[USN] Not tracking any waypoint."), false);
                    return 1;
                }))
                .then(Commands.literal("remove").then(Commands.argument("name", StringArgumentType.greedyString())
                        .executes(c -> {
                            load();
                            String n = clean(StringArgumentType.getString(c, "name"));
                            boolean removed = WPS.removeIf(w -> w.name.equalsIgnoreCase(n));
                            if (tracked.equalsIgnoreCase(n)) tracked = "";
                            if (removed) save();
                            c.getSource().sendSuccess(() -> Component.literal(
                                    "[USN] " + (removed ? "Removed \"" + n + "\"." : "No waypoint called \"" + n + "\".")), false);
                            return 1;
                        })))
                .then(Commands.literal("list").executes(c -> {
                    load();
                    StringBuilder sb = new StringBuilder("[USN] Waypoints:");
                    if (home != null) sb.append("\n  HOME  ").append(home.x).append(' ').append(home.y).append(' ')
                            .append(home.z).append("  (").append(home.dim).append(')');
                    for (Wp w : WPS) {
                        sb.append("\n  ").append(w.name.equalsIgnoreCase(tracked) ? "> " : "  ").append(w.name)
                                .append("  ").append(w.x).append(' ').append(w.y).append(' ').append(w.z)
                                .append("  (").append(w.dim).append(')');
                    }
                    if (home == null && WPS.isEmpty()) sb.append(" none. Use /usnwp add <name> or /usnwp home.");
                    String out = sb.toString();
                    c.getSource().sendSuccess(() -> Component.literal(out), false);
                    return 1;
                }))
                .then(Commands.literal("clear").executes(c -> {
                    load();
                    WPS.clear();
                    tracked = "";
                    save();
                    c.getSource().sendSuccess(() -> Component.literal("[USN] All waypoints removed (home kept)."), false);
                    return 1;
                })));
    }

    /** Waypoints in the player's current dimension, home first. */
    private static List<Wp> here(ClientLevel level) {
        load();
        String d = dimOf(level);
        List<Wp> out = new ArrayList<>();
        if (home != null && home.dim.equals(d)) out.add(home);
        for (Wp w : WPS) if (w.dim.equals(d)) out.add(w);
        return out;
    }

    private static boolean isTracked(Wp w) {
        return w != home && w.name.equalsIgnoreCase(tracked);
    }

    /** Label/value rows for the left panel: the tracked waypoint and home. */
    static int count(ClientLevel level) {
        return here(level).size();
    }

    static List<String[]> rows(LocalPlayer p, ClientLevel level, double hSpeed) {
        List<String[]> rows = new ArrayList<>();
        for (Wp w : here(level)) {
            boolean isHome = w == home;
            if (!isHome && !isTracked(w)) continue;
            double dx = w.x + 0.5D - p.getX();
            double dy = w.y - p.getY();
            double dz = w.z + 0.5D - p.getZ();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            String v = (int) Math.round(dist) + " M " + dir(dx, dz);
            if (hSpeed > 1.5D) v += "  " + (int) Math.round(dist / hSpeed) + "S";
            rows.add(new String[] {isHome ? "HOME" : trim(w.name.toUpperCase(Locale.ROOT)), v});
        }
        return rows;
    }

    private static String trim(String s) {
        return s.length() > 12 ? s.substring(0, 12) : s;
    }

    private static String dir(double dx, double dz) {
        double bearing = Math.toDegrees(Math.atan2(dx, -dz));
        if (bearing < 0.0D) bearing += 360.0D;
        String[] dirs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return dirs[(int) Math.floor((bearing + 22.5D) / 45.0D) % 8];
    }

    /** Small markers on the compass strip. Call with the strip's centre x and top y. */
    static void compassMarkers(GuiGraphics g, Font font, ClientLevel level, LocalPlayer p, int cx, int top,
            float bearing, float ppd, int col) {
        for (Wp w : here(level)) {
            double dx = w.x + 0.5D - p.getX();
            double dz = w.z + 0.5D - p.getZ();
            float brg = (float) Math.toDegrees(Math.atan2(dx, -dz));
            float d = Mth.wrapDegrees(brg - bearing);
            if (Math.abs(d) > 62.0F) continue;
            int x = cx + Math.round(d * ppd);
            boolean isHome = w == home;
            int color = isHome ? CYAN : isTracked(w) ? GOLD : WHITE;
            int y = top + 2;
            g.fill(x, y, x + 1, y + 5, IronHud.argb(color, 255));
            g.fill(x - 2, y + 1, x + 3, y + 2, IronHud.argb(color, 255));
            g.fill(x - 1, y, x + 2, y + 1, IronHud.argb(color, 255));
            if (isHome || isTracked(w)) {
                String t = isHome ? "H" : "◆";
                IronHud.text(g, font, t, x - HudFont.w(font, t) / 2, y - 10, IronHud.argb(color, 255));
            }
        }
    }

    /** Diamonds and labels for waypoints drawn over the world. */
    static void markers(GuiGraphics g, Font font, Minecraft mc, ClientLevel level, LocalPlayer p, int w, int h) {
        int shown = 0;
        for (Wp wp : here(level)) {
            if (shown >= 6) break;
            double dx = wp.x + 0.5D - p.getX();
            double dy = wp.y + 1.0D - p.getY();
            double dz = wp.z + 0.5D - p.getZ();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            boolean isHome = wp == home;
            boolean trk = isTracked(wp);
            if (!isHome && !trk && dist > 300.0D) continue;
            float[] s = project(mc, new Vec3(wp.x + 0.5D, wp.y + 1.5D, wp.z + 0.5D), w, h);
            if (s == null) continue;
            int x = (int) s[0];
            int y = (int) s[1];
            if (x < 10 || x > w - 10 || y < 10 || y > h - 10) continue;
            int color = isHome ? CYAN : trk ? GOLD : WHITE;
            int c = IronHud.argb(color, trk || isHome ? 255 : 170);
            for (int i = 0; i <= 5; i++) {
                g.fill(x - i, y - 5 + i, x - i + 1, y - 4 + i, c);
                g.fill(x + i, y - 5 + i, x + i + 1, y - 4 + i, c);
                g.fill(x - i, y + 5 - i, x - i + 1, y + 6 - i, c);
                g.fill(x + i, y + 5 - i, x + i + 1, y + 6 - i, c);
            }
            String label = (isHome ? "HOME" : trim(wp.name.toUpperCase(Locale.ROOT))) + "  " + (int) Math.round(dist) + "M";
            IronHud.text(g, font, label, x - HudFont.w(font, label) / 2, y + 9, c);
            shown++;
        }
    }
}
