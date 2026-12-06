package com.universalspacenav.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import com.universalspacenav.UsnConfig;

/**
 * Real 3D terrain scan. The ground around you is sampled into a height grid and drawn with a
 * "voxel space" ray caster: for every screen column a ray marches outward and paints the terrain
 * it sees from the front to the back, so hills hide what is behind them, like a hologram you look into.
 */
final class IronHudTerrain {
    private static final int R = 40;          // scan radius in blocks
    private static final int CELL = 2;         // blocks per grid cell
    private static final int N = R * 2 / CELL + 1;
    private static final float[] H = new float[N * N];
    private static final byte[] T = new byte[N * N]; // 0 none, 1 land, 2 water
    private static int gx0, gz0;
    private static long last = Long.MIN_VALUE;

    private IronHudTerrain() {
    }

    private static void refresh(LocalPlayer p, ClientLevel level) {
        long t = level.getGameTime();
        if (last != Long.MIN_VALUE && t >= last && t - last < 5) return;
        last = t;
        gx0 = Mth.floor(p.getX()) - R;
        gz0 = Mth.floor(p.getZ()) - R;
        int py = Mth.floor(p.getY());
        boolean underground = !level.canSeeSky(p.blockPosition());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int ix = 0; ix < N; ix++) {
            for (int iz = 0; iz < N; iz++) {
                int i = ix * N + iz;
                int wx = gx0 + ix * CELL;
                int wz = gz0 + iz * CELL;
                pos.set(wx, py, wz);
                if (!level.hasChunkAt(pos)) {
                    T[i] = 0;
                    continue;
                }
                int surface;
                if (underground) {
                    surface = Integer.MIN_VALUE;
                    for (int y = py + 3; y >= py - 14; y--) {
                        pos.set(wx, y, wz);
                        if (!level.getBlockState(pos).isAir()) {
                            surface = y;
                            break;
                        }
                    }
                    if (surface == Integer.MIN_VALUE) {
                        T[i] = 0;
                        continue;
                    }
                } else {
                    surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING, wx, wz) - 1;
                }
                pos.set(wx, surface, wz);
                T[i] = (byte) (level.getFluidState(pos).is(FluidTags.WATER) ? 2 : 1);
                H[i] = surface + 1;
            }
        }
    }

    private static int mix(int a, int b, float f) {
        f = Mth.clamp(f, 0f, 1f);
        int r = (int) (((a >> 16) & 255) * (1 - f) + ((b >> 16) & 255) * f);
        int g = (int) (((a >> 8) & 255) * (1 - f) + ((b >> 8) & 255) * f);
        int bl = (int) ((a & 255) * (1 - f) + (b & 255) * f);
        return (r << 16) | (g << 8) | bl;
    }

    /** Height colour ramp: deep teal -> ice -> amber, relative to the player's feet. */
    private static int ramp(float rel, int col) {
        float f = Mth.clamp((rel + 10f) / 30f, 0f, 1f);
        if (f < 0.5f) return mix(mix(col, 0x000000, 0.65f), col, f / 0.5f);
        return mix(col, 0xFFFFFF, (f - 0.5f) / 0.5f * 0.75f);
    }

    private static double groundY(LocalPlayer p, ClientLevel level) {
        int x = Mth.floor(p.getX());
        int z = Mth.floor(p.getZ());
        int y = Mth.floor(p.getY());
        int min = level.getMinBuildHeight();
        for (int yy = y; yy > Math.max(min, y - 160); yy--) {
            if (!level.getBlockState(new net.minecraft.core.BlockPos(x, yy, z)).isAir()) return yy + 1;
        }
        return p.getY() - 40.0D;
    }

    /** Draws the 3D scan into a PW x PH box at the current pose origin (the caller draws any frame). */
    static void render(Minecraft mc, GuiGraphics g, Font font, int col, LocalPlayer p, ClientLevel level, int PW, int PH) {
        refresh(p, level);
        final int VX = 0, VY = 0, VW = PW, VH = PH;
        long now = net.minecraft.Util.getMillis();
        g.fill(VX, VY, VX + VW, VY + VH, 0x90020509);

        // when flying high the camera is lowered towards the ground so the terrain stays in view
        double camY = p.getY() + 6.5D;
        double gy = groundY(p, level);
        double vs = Mth.clamp(8.0D / Math.max(3.0D, p.getY() - gy), 0.12D, 1.0D);
        double yaw = Math.toRadians(p.getYRot());
        float fov = (float) Math.toRadians(100.0D);
        int cols = VW / 2;
        int hy = VY + (int) (VH * 0.30F);
        float k = VH * 0.95F;
        int bottom = VY + VH;
        float sweep = (now % 3200L) / 3200.0F * cols;

        // geometry is clamped to the viewport by hand (we are inside a scaled pose)
        double px = p.getX();
        double pz = p.getZ();
        for (int c = 0; c < cols; c++) {
            double off = (c / (double) (cols - 1) - 0.5D) * fov;
            double a = yaw + off;
            double dx = -Math.sin(a);
            double dz = Math.cos(a);
            double cosOff = Math.cos(off);
            int ytop = bottom;
            int x = VX + c * 2;
            boolean boost = Math.abs(c - sweep) < 5;
            double d = 1.5D;
            int prevCell = Integer.MIN_VALUE;
            while (d < R - 1 && ytop > VY) {
                double wx = px + dx * d;
                double wz = pz + dz * d;
                int ix = Mth.floor((wx - gx0) / CELL);
                int iz = Mth.floor((wz - gz0) / CELL);
                if (ix >= 0 && iz >= 0 && ix < N && iz < N && T[ix * N + iz] != 0) {
                    int i = ix * N + iz;
                    double depth = Math.max(0.5D, d * cosOff);
                    float rel = (float) (H[i] - p.getY());
                    int ys = hy + (int) Math.round((camY - H[i]) * vs * k / depth);
                    if (ys < ytop) {
                        int y0 = Math.max(ys, VY);
                        float fog = (float) (d / R);
                        int base = T[i] == 2 ? 0x2E7BFF : ramp(rel, col);
                        if (((ix + iz) & 1) == 0) base = mix(base, 0x000000, 0.16f);
                        int topC = mix(base, 0x02060A, fog * 0.75f);
                        int lowC = mix(base, 0x02060A, Math.min(1f, fog * 0.75f + 0.55f));
                        if (boost) topC = mix(topC, 0xFFFFFF, 0.35f);
                        g.fillGradient(x, y0, x + 2, Math.min(ytop, bottom), 0xFF000000 | topC, 0xFF000000 | lowC);
                        // bright wire edge on the top of every visible ridge
                        if (ys >= VY) g.fill(x, ys, x + 2, ys + 1, 0xFF000000 | mix(base, 0xFFFFFF, 0.45f - fog * 0.3f));
                        // grid line where the sample moves into a new cell column
                        if (prevCell != Integer.MIN_VALUE && prevCell != ix && ys >= VY && ys + 1 < ytop) {
                            g.fill(x, ys + 1, x + 2, ys + 2, 0x55FFFFFF);
                        }
                        ytop = ys;
                    }
                    prevCell = ix;
                }
                d += 1.0D + d * 0.045D;
            }
        }

        // horizon + range ticks
        g.fill(VX, hy, VX + VW, hy + 1, IronHud.argb(col, 70));
        int[] marks = {10, 20, 30};
        for (int m : marks) {
            int yy = hy + (int) Math.round(6.5D * k / m);
            if (yy > VY && yy < bottom) {
                g.fill(VX, yy, VX + 5, yy + 1, IronHud.argb(col, 150));
                IronHud.text(g, font, m + "", VX + 7, yy - 4, IronHud.argb(col, 140));
            }
        }

        // contacts: pillars with markers, placed with the same camera
        for (int i = IronHud.BLIPS.size() - 1; i >= 0; i--) {
            IronHud.Blip b = IronHud.BLIPS.get(i);
            if (b.b < 2.0D || Math.hypot(b.a, b.b) > R) continue;
            double off = Math.atan2(b.a, b.b);
            if (Math.abs(off) > fov / 2) continue;
            double depth = Math.max(0.5D, b.b);
            int ex = VX + (int) Math.round((off / fov + 0.5D) * (cols - 1) * 2);
            int ey = hy + (int) Math.round((camY - b.e.getY()) * vs * k / depth);
            int top = hy + (int) Math.round((camY - (b.e.getY() + b.e.getBbHeight())) * vs * k / depth);
            top = Math.min(top, ey - 7);
            if (ey < VY + 3 || ey > bottom || top < VY) continue;
            int color = IronHud.kindColor(b.kind);
            g.fill(ex, top, ex + 1, ey, IronHud.argb(color, 230));
            g.fill(ex - 2, top - 2, ex + 3, top + 1, IronHud.argb(color, 255));
            g.fill(ex - 1, top - 3, ex + 2, top - 2, IronHud.argb(color, 255));
        }

        // you: chevron at the bottom centre, plus a crosshair
        int cx = VX + VW / 2;
        for (int i = 0; i < 6; i++) {
            g.fill(cx - i, bottom - 3 - (5 - i) * 1, cx + i + 1, bottom - 2 - (5 - i), IronHud.argb(0xFFFFFF, 220));
        }
        g.fill(VX + VW / 2, VY + 2, VX + VW / 2 + 1, VY + 6, IronHud.argb(col, 130));
        int hdgDeg = ((int) Math.floor(p.getYRot() + 180f) % 360 + 360) % 360;
        String hdg = String.format("HDG %03d", hdgDeg);
        IronHud.text(g, font, hdg, VX + 3, bottom - 10, IronHud.argb(IronHudStyle.AMBER, 230));
    }
}
