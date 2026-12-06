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

    private static float heightAt(double wx, double wz, float fallback) {
        double fx = (wx - gx0) / CELL;
        double fz = (wz - gz0) / CELL;
        int ix = Mth.floor(fx);
        int iz = Mth.floor(fz);
        if (ix < 0 || iz < 0 || ix >= N - 1 || iz >= N - 1) return Float.NaN;
        int i00 = ix * N + iz;
        if (T[i00] == 0 || T[i00 + 1] == 0 || T[i00 + N] == 0 || T[i00 + N + 1] == 0) return Float.NaN;
        float tx = (float) (fx - ix);
        float tz = (float) (fz - iz);
        float a = Mth.lerp(tz, H[i00], H[i00 + 1]);
        float b = Mth.lerp(tz, H[i00 + N], H[i00 + N + 1]);
        return Mth.lerp(tx, a, b);
    }

    private static final int GC = 25;   // grid columns across
    private static final int GR = 17;   // grid rows deep
    private static final float[] SX = new float[GC * GR];
    private static final float[] SY = new float[GC * GR];
    private static final float[] SD = new float[GC * GR];
    private static final float[] SH = new float[GC * GR];
    private static final boolean[] OK = new boolean[GC * GR];

    /** Draws the 3D scan as a glowing wireframe mesh of the ground ahead into a PW x PH box at the pose origin. */
    static void render(Minecraft mc, GuiGraphics g, Font font, int col, LocalPlayer p, ClientLevel level, int PW, int PH) {
        refresh(p, level);
        double yaw = Math.toRadians(p.getYRot());
        double fxv = -Math.sin(yaw);
        double fzv = Math.cos(yaw);
        double rxv = -fzv;
        double rzv = fxv;
        double gy = groundY(p, level);
        double vs = Mth.clamp(9.0D / Math.max(4.0D, p.getY() - gy), 0.15D, 1.0D);
        double camY = p.getY() + 10.0D;
        float cx = PW / 2f;
        float hy = PH * 0.18f;
        float focal = PH * 1.35f;
        double span = 34.0D;     // blocks to each side at the far edge
        double near = 3.0D;
        double far = 44.0D;
        float cur = (float) p.getY();
        for (int r = 0; r < GR; r++) {
            double d = near + (far - near) * Math.pow(r / (double) (GR - 1), 1.35D);
            for (int c = 0; c < GC; c++) {
                double lat = (c / (double) (GC - 1) - 0.5D) * 2.0D * span * (0.45D + 0.55D * d / far);
                double wx = p.getX() + fxv * d + rxv * lat;
                double wz = p.getZ() + fzv * d + rzv * lat;
                int i = r * GC + c;
                float h = heightAt(wx, wz, cur);
                if (Float.isNaN(h)) {
                    OK[i] = false;
                    continue;
                }
                OK[i] = true;
                double depth = d + 5.0D;
                SX[i] = (float) (cx + lat * focal / depth * 0.62D);
                SY[i] = (float) (hy + (camY - h) * vs * focal / depth);
                SD[i] = (float) (d / far);
                SH[i] = h - cur;
            }
        }
        // soft backing
        HudGfx.begin(g);
        HudGfx.rect(0, 0, PW, PH, IronHud.argb(0x03111C, 70), IronHud.argb(0x03111C, 20));
        HudGfx.end();
        HudGfx.begin(g);
        for (int r = 0; r < GR; r++) {
            for (int c = 0; c < GC; c++) {
                int i = r * GC + c;
                if (!OK[i]) continue;
                int ci = ramp(SH[i], col) | 0;
                int al = (int) (235 * (1f - SD[i] * 0.78f));
                int c0 = IronHud.argb(ci, al);
                if (c + 1 < GC && OK[i + 1]) {
                    int c1 = IronHud.argb(ramp(SH[i + 1], col), (int) (235 * (1f - SD[i + 1] * 0.78f)));
                    HudGfx.clippedLine(SX[i], SY[i], SX[i + 1], SY[i + 1], 0, 0, PW, PH, 1.0f, c0, c1);
                }
                if (r + 1 < GR && OK[i + GC]) {
                    int j = i + GC;
                    int c1 = IronHud.argb(ramp(SH[j], col), (int) (235 * (1f - SD[j] * 0.78f)));
                    HudGfx.clippedLine(SX[i], SY[i], SX[j], SY[j], 0, 0, PW, PH, 1.0f, c0, c1);
                }
            }
        }
        // contacts: glowing markers standing on the mesh
        for (int i = IronHud.BLIPS.size() - 1; i >= 0; i--) {
            IronHud.Blip b = IronHud.BLIPS.get(i);
            if (b.b < 3.0D || b.b > far || Math.abs(b.a) > span) continue;
            double depth = b.b + 5.0D;
            float ex = (float) (cx + b.a * focal / depth * 0.62D);
            float ey = (float) (hy + (camY - b.e.getY()) * vs * focal / depth);
            if (ex < 2 || ex > PW - 2 || ey < 6 || ey > PH - 2) continue;
            int color = IronHud.argb(IronHud.kindColor(b.kind), 255);
            HudGfx.line(ex, ey, ex, ey - 7, 1.2f, color, IronHud.argb(IronHud.kindColor(b.kind), 120));
            HudGfx.line(ex - 2.2f, ey - 7, ex + 2.2f, ey - 7, 1.4f, color);
        }
        // you: a bright chevron at the bottom centre
        int white = IronHud.argb(0xFFFFFF, 240);
        HudGfx.line(cx - 5, PH - 3, cx, PH - 10, 1.6f, white);
        HudGfx.line(cx + 5, PH - 3, cx, PH - 10, 1.6f, white);
        HudGfx.end();
        int hdgDeg = ((int) Math.floor(p.getYRot() + 180f) % 360 + 360) % 360;
        IronHud.text(g, font, String.format("HDG %03d", hdgDeg), PW - 44, 2, IronHud.argb(IronHudStyle.AMBER, 230));
    }
}
