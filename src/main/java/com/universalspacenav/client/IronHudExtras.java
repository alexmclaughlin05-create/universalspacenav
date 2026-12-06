package com.universalspacenav.client;

import com.universalspacenav.UsnConfig;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

/**
 * The extra Iron Man suit systems: HUD modes, armour diagnostics, warnings, flight
 * instruments, the helmet start-up sequence and the onboard assistant's messages.
 * Everything here is client-side and uses only vanilla data. Expensive scans are cached
 * and only run every few ticks.
 */
final class IronHudExtras {
    enum Mode {
        EXPLORATION("EXPLORATION", 0x35E6FF),
        COMBAT("COMBAT", 0xFF6A3D),
        FLIGHT("FLIGHT", 0x4A9BFF),
        SPACE("SPACE", 0xB05CFF),
        MINING("MINING", 0xFFB000),
        STEALTH("STEALTH", 0x2FA84F),
        EMERGENCY("EMERGENCY", 0xFF2A2A),
        UNDERWATER("UNDERWATER", 0x20D6C8);

        final String label;
        final int color;

        Mode(String label, int color) {
            this.label = label;
            this.color = color;
        }
    }

    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET};
    private static final String[] SLOT_NAMES = {"HELMET", "CHEST", "LEGS", "BOOTS"};
    private static final int RED = 0xFF4A4A;
    private static final int GREEN = 0x5CFF8A;
    private static final int WHITE = 0xFFFFFF;

    // helmet start-up
    private static boolean wasWearing;
    private static long bootStart = Long.MIN_VALUE / 2;

    // assistant messages
    private static final class Msg {
        final String text;
        final long born;

        Msg(String text, long born) {
            this.text = text;
            this.born = born;
        }
    }

    private static final Deque<Msg> MSGS = new ArrayDeque<>();
    private static final Map<String, Long> SAID = new HashMap<>();
    private static final Deque<Msg> LOG = new ArrayDeque<>();

    // trigger memory
    private static boolean hadHostile;
    private static float lastEnergy = -1.0F;
    private static Mode lastMode = Mode.EXPLORATION;

    // cached scans
    private static long lastSlow = Long.MIN_VALUE;
    private static long lastOre = Long.MIN_VALUE;
    private static boolean lava;
    private static boolean fire;
    private static float projEta = -1.0F;
    private static String projName = "";
    private static int agl = -1;
    private static int terrainAhead = -1;
    private static int oreCount;
    private static int oreNearest = -1;

    // flight
    private static float lastYaw;
    private static float roll;
    private static double vSpeed;   // blocks per second
    private static double hSpeed;   // blocks per second
    private static double speed;    // blocks per second

    private IronHudExtras() {
    }

    // ------------------------------------------------------------------ mode choice

    static Mode pickMode(LocalPlayer p, ClientLevel level, boolean combat, int override, float energy) {
        if (override > 0) return Mode.values()[Mth.clamp(override - 1, 0, Mode.values().length - 1)];
        float hp = p.getHealth() / Math.max(1.0F, p.getMaxHealth());
        if (hp < 0.25F || (energy >= 0.0F && energy < 10.0F)) return Mode.EMERGENCY;
        if (combat) return Mode.COMBAT;
        if (p.isUnderWater()) return Mode.UNDERWATER;
        if (inSpace(level)) return Mode.SPACE;
        if (flying(p)) return Mode.FLIGHT;
        if (mining(p, level)) return Mode.MINING;
        if (p.isCrouching()) return Mode.STEALTH;
        return Mode.EXPLORATION;
    }

    private static boolean flying(LocalPlayer p) {
        if (p.isFallFlying() || p.getAbilities().flying) return true;
        return !p.onGround() && !p.isInWater() && hSpeed > 10.0D;
    }

    private static boolean inSpace(ClientLevel level) {
        String d = level.dimension().location().getPath();
        return d.contains("space") || d.contains("orbit") || d.contains("moon") || d.contains("mars")
                || d.contains("venus") || d.contains("mercury") || d.contains("glacio");
    }

    private static boolean mining(LocalPlayer p, ClientLevel level) {
        if (p.getY() >= 55.0D || level.canSeeSky(p.blockPosition())) return false;
        String path = BuiltInRegistries.ITEM.getKey(p.getMainHandItem().getItem()).getPath();
        return path.contains("pickaxe") || path.contains("drill") || path.contains("excavator");
    }

    static void notWearing() {
        wasWearing = false;
    }

    // ------------------------------------------------------------------ per-frame update

    static void update(Minecraft mc, LocalPlayer p, ClientLevel level, long now, Mode mode, float energy,
            int hostilesNear, boolean wearingNow) {
        if (wearingNow && !wasWearing) {
            bootStart = now;
            MSGS.clear();
            LOG.clear();
            if (UsnConfig.CLIENT.ironHudJarvis.get()) {
                say("boot", "All systems operational, " + call() + ".", 0L, now + 2500L);
            }
        }
        wasWearing = wearingNow;

        Vec3 v = p.getDeltaMovement();
        hSpeed = Math.sqrt(v.x * v.x + v.z * v.z) * 20.0D;
        vSpeed = v.y * 20.0D;
        speed = Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z) * 20.0D;

        float yaw = p.getYRot();
        float dyaw = Mth.wrapDegrees(yaw - lastYaw);
        lastYaw = yaw;
        float targetRoll = flying(p) ? Mth.clamp(-dyaw * 4.0F, -50.0F, 50.0F) : 0.0F;
        roll = Mth.lerp(0.12F, roll, targetRoll);

        long t = level.getGameTime();
        if (!(t - lastSlow < 5 && lastSlow != Long.MIN_VALUE && t >= lastSlow)) {
            lastSlow = t;
            slowScans(p, level);
        }
        int oreEvery = mode == Mode.MINING ? 10 : 40;
        if (!(t - lastOre < oreEvery && lastOre != Long.MIN_VALUE && t >= lastOre)) {
            lastOre = t;
            oreScan(p, level);
        }

        if (UsnConfig.CLIENT.ironHudJarvis.get()) triggers(p, level, now, mode, energy, hostilesNear);
        lastMode = mode;
    }

    private static void slowScans(LocalPlayer p, ClientLevel level) {
        // hazards within two blocks
        lava = false;
        fire = false;
        BlockPos base = p.blockPosition();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    m.set(base.getX() + dx, base.getY() + dy, base.getZ() + dz);
                    BlockState st = level.getBlockState(m);
                    if (st.getFluidState().is(FluidTags.LAVA)) lava = true;
                    else if (st.is(BlockTags.FIRE) || st.is(Blocks.MAGMA_BLOCK)) fire = true;
                }
            }
        }

        // incoming projectiles
        projEta = -1.0F;
        projName = "";
        var box = p.getBoundingBox().inflate(32.0D);
        Vec3 me = p.position().add(0.0D, p.getBbHeight() * 0.5D, 0.0D);
        for (Projectile pr : level.getEntitiesOfClass(Projectile.class, box, e -> e.getOwner() != p)) {
            Vec3 v = pr.getDeltaMovement();
            double sp = v.length();
            if (sp < 0.3D) continue;
            Vec3 r = me.subtract(pr.position());
            double along = r.dot(v) / sp;
            if (along <= 0.0D) continue;
            double perp = r.subtract(v.scale(along / sp)).length();
            if (perp > 2.5D) continue;
            float eta = (float) (along / sp / 20.0D);
            if (projEta < 0.0F || eta < projEta) {
                projEta = eta;
                projName = pr.getType().getDescription().getString().toUpperCase(Locale.ROOT);
            }
        }

        // distance to the ground
        agl = -1;
        int px = Mth.floor(p.getX());
        int pz = Mth.floor(p.getZ());
        if (level.canSeeSky(p.blockPosition())) {
            int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING, px, pz);
            agl = Math.max(0, (int) (p.getY() - surface));
        } else {
            int py = Mth.floor(p.getY());
            for (int y = py; y >= py - 48; y--) {
                m.set(px, y, pz);
                if (!level.getBlockState(m).isAir()) {
                    agl = py - y;
                    break;
                }
            }
        }

        // terrain ahead while moving fast
        terrainAhead = -1;
        if (hSpeed > 12.0D && !p.onGround()) {
            Vec3 d = p.getDeltaMovement();
            double len = Math.sqrt(d.x * d.x + d.z * d.z);
            if (len > 1.0E-4D) {
                double dx = d.x / len;
                double dz = d.z / len;
                for (int dist : new int[] {15, 30, 60}) {
                    int wx = Mth.floor(p.getX() + dx * dist);
                    int wz = Mth.floor(p.getZ() + dz * dist);
                    m.set(wx, Mth.floor(p.getY()), wz);
                    if (!level.hasChunkAt(m)) continue;
                    int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING, wx, wz);
                    if (surface > p.getY() - 3.0D) {
                        terrainAhead = dist;
                        break;
                    }
                }
            }
        }
    }

    private static void oreScan(LocalPlayer p, ClientLevel level) {
        oreCount = 0;
        oreNearest = -1;
        BlockPos base = p.blockPosition();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        double best = Double.MAX_VALUE;
        final int r = 8;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    m.set(base.getX() + dx, base.getY() + dy, base.getZ() + dz);
                    if (level.getBlockState(m).is(Tags.Blocks.ORES)) {
                        oreCount++;
                        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        if (d < best) best = d;
                    }
                }
            }
        }
        if (oreCount > 0) oreNearest = (int) Math.round(best);
    }

    // ------------------------------------------------------------------ assistant

    private static String call() {
        String c = UsnConfig.CLIENT.ironHudCall.get();
        return c == null || c.isBlank() ? "sir" : c;
    }

    private static void say(String key, String text, long cooldownMs, long now) {
        Long last = SAID.get(key);
        if (last != null && now - last < cooldownMs) return;
        SAID.put(key, now);
        MSGS.addLast(new Msg(text, now));
        while (MSGS.size() > 3) MSGS.removeFirst();
        LOG.addLast(new Msg(text, now));
        while (LOG.size() > 6) LOG.removeFirst();
    }

    private static void triggers(LocalPlayer p, ClientLevel level, long now, Mode mode, float energy,
            int hostilesNear) {
        if (now - bootStart < 3200L) {
            lastEnergy = energy;
            hadHostile = hostilesNear > 0;
            return;
        }
        if (hostilesNear > 0 && !hadHostile) {
            say("hostile", "I'm detecting hostile signatures, " + call() + ".", 15000L, now);
        }
        hadHostile = hostilesNear > 0;

        if (energy >= 0.0F) {
            if (lastEnergy >= 20.0F && energy < 20.0F) {
                say("energy20", "Power reserves have fallen below twenty percent.", 20000L, now);
            }
            if (lastEnergy >= 10.0F && energy < 10.0F) {
                say("energy10", "Power reserves are critical.", 20000L, now);
            }
            lastEnergy = energy;
        }

        float hp = p.getHealth() / Math.max(1.0F, p.getMaxHealth());
        if (hp < 0.3F) {
            say("hp", "Critical damage. I would advise an immediate retreat.", 30000L, now);
        }
        if (mode != lastMode) {
            if (mode == Mode.SPACE) say("space", "Vacuum detected. Life support engaged.", 20000L, now);
            else if (mode == Mode.UNDERWATER) say("water", "Submerged. Depth monitoring active.", 20000L, now);
        }
        if (projEta >= 0.0F) say("proj", "Incoming projectile.", 3000L, now);
        if (lava) say("lava", "Lava detected nearby.", 8000L, now);
        if (terrainAhead >= 0) say("terrain", "Terrain ahead, " + call() + ". Pull up.", 6000L, now);
        if (vSpeed < -12.0D && agl >= 0 && agl / -vSpeed < 3.0D) {
            say("impact", "Ground impact imminent.", 6000L, now);
        }
    }

    // ------------------------------------------------------------------ suit information

    static String markLabel(LocalPlayer p) {
        String path = BuiltInRegistries.ITEM.getKey(p.getItemBySlot(EquipmentSlot.HEAD).getItem()).getPath();
        Matcher m = Pattern.compile("mark_(\\d+)").matcher(path);
        boolean found = m.find();
        int n = found ? Integer.parseInt(m.group(1)) : 0;
        if (path.contains("war_machine")) return found ? "WAR MACHINE MK " + n : "WAR MACHINE";
        if (path.contains("iron_patriot")) return "IRON PATRIOT";
        return found ? "MARK " + roman(n) : "IRON MAN";
    }

    private static String roman(int n) {
        int[] v = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] s = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            while (n >= v[i]) {
                n -= v[i];
                sb.append(s[i]);
            }
        }
        return sb.toString();
    }

    static double speed() { return speed; }
    static double hSpeed() { return hSpeed; }
    static double vSpeed() { return vSpeed; }
    static int agl() { return agl; }
    static int oreCount() { return oreCount; }
    static int oreNearest() { return oreNearest; }
    static float roll() { return roll; }
    static long bootStart() { return bootStart; }

    /** Assistant log lines (oldest first) as {text, ageMillis}. */
    static java.util.List<String[]> log(long now) {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        for (Msg m : LOG) out.add(new String[]{m.text, String.valueOf(now - m.born)});
        return out;
    }

    static int integrity(ItemStack st) {
        if (st.isEmpty()) return -1;
        if (!st.isDamageableItem() || st.getMaxDamage() <= 0) return 100;
        return Math.round(100.0F * (st.getMaxDamage() - st.getDamageValue()) / st.getMaxDamage());
    }

    // ------------------------------------------------------------------ drawing: boot sequence

    static void renderBoot(GuiGraphics g, Font font, int w, int h, int col, long now) {
        long el = now - bootStart;
        if (el < 0L || el > 3600L) return;
        float fade = el > 3000L ? 1.0F - (el - 3000L) / 600.0F : 1.0F;
        int a = (int) (255 * Mth.clamp(fade, 0.0F, 1.0F));
        int x = w / 2 - 100;
        int y = h / 2 - 46;
        String name = UsnConfig.CLIENT.ironHudAssistant.get().toUpperCase(Locale.ROOT);
        g.fill(x - 10, y - 10, x + 210, y + 96, IronHud.argb(0x000000, (int) (110 * fade)));
        IronHud.text(g, font, name + " // INITIALIZING", x, y, IronHud.argb(col, a));
        g.fill(x, y + 11, x + 200, y + 12, IronHud.argb(col, a / 2));
        String[] sys = {"HELMET LINK", "ARC REACTOR", "SENSOR ARRAY", "FLIGHT SYSTEMS", "TARGETING"};
        for (int i = 0; i < sys.length; i++) {
            if (el < 350L + i * 450L) continue;
            IronHud.text(g, font, sys[i], x, y + 18 + i * 11, IronHud.argb(col, a));
            IronHud.textRight(g, font, el < 600L + i * 450L ? "..." : "ONLINE", x + 200, y + 18 + i * 11,
                    IronHud.argb(GREEN, a));
        }
        float prog = Mth.clamp(el / 2800.0F, 0.0F, 1.0F);
        g.fill(x, y + 82, x + 200, y + 85, IronHud.argb(col, a / 4));
        g.fill(x, y + 82, x + Math.round(200 * prog), y + 85, IronHud.argb(col, a));
    }

    // ------------------------------------------------------------------ drawing: left panel

    /** Origin is the top left margin of the panel. */
    static void renderLeft(GuiGraphics g, Font font, int col, LocalPlayer p, ClientLevel level, Mode mode,
            float energy) {
        String name = UsnConfig.CLIENT.ironHudAssistant.get().toUpperCase(Locale.ROOT);
        IronHud.text(g, font, markLabel(p), 0, 0, IronHud.argb(col, 255));
        g.fill(0, 11, 176, 12, IronHud.argb(col, 160));
        g.fill(0, 11, 38, 13, IronHud.argb(col, 255));
        IronHud.text(g, font, name + " ONLINE", 0, 16, IronHud.argb(col, 170));

        int y = 30;
        int missing = 0;
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack st = p.getItemBySlot(SLOTS[i]);
            int pc = integrity(st);
            if (pc < 0) missing++;
            int rowColor = pc < 0 ? RED : pc < 25 ? RED : pc < 60 ? 0xFFD24A : col;
            IronHud.text(g, font, SLOT_NAMES[i], 0, y, IronHud.argb(rowColor, 255));
            g.fill(56, y + 3, 150, y + 6, IronHud.argb(col, 50));
            if (pc >= 0) g.fill(56, y + 3, 56 + Math.round(94 * pc / 100.0F), y + 6, IronHud.argb(rowColor, 230));
            IronHud.textRight(g, font, pc < 0 ? "MISSING" : pc + "%", 176, y, IronHud.argb(rowColor, 255));
            y += 12;
        }
        y += 8;

        switch (mode) {
            case FLIGHT -> {
                y = row(g, font, col, "ALT", (int) p.getY() + " M", y);
                y = row(g, font, col, "GROUND", agl >= 0 ? agl + " M" : "--", y);
                y = row(g, font, col, "VERT SPD", Math.round(vSpeed) + " M/S", y);
                double mach = speed / 343.0D;
                y = row(g, font, col, "SPEED", String.format(Locale.ROOT, "MACH %.2f", mach)
                        + (mach >= 1.0D ? " SUPERSONIC" : ""), y);
                y = row(g, font, col, "HEADING", heading(p) + "°", y);
                if (vSpeed < -1.0D && agl >= 0) {
                    y = row(g, font, col, "IMPACT", String.format(Locale.ROOT, "%.1f S", agl / -vSpeed), y);
                }
            }
            case SPACE -> {
                String dim = level.dimension().location().getPath().replace('_', ' ').toUpperCase(Locale.ROOT);
                y = row(g, font, col, "LOCATION", dim, y);
                if (ClientState.reserve >= 0 && ClientState.reserveMax > 0) {
                    int pc = Math.round(100.0F * ClientState.reserve / ClientState.reserveMax);
                    y = row(g, font, col, "OXYGEN", pc + "%", y);
                }
                String prot = ClientEvents.sources().getString();
                if (prot.length() > 26) prot = prot.substring(0, 26);
                y = row(g, font, col, "SUPPORT", prot, y);
                y = row(g, font, col, "NAV", ClientState.mode.name(), y);
            }
            case UNDERWATER -> {
                int depth = Math.max(0, 62 - (int) p.getY());
                y = row(g, font, col, "DEPTH", depth + " M", y);
                int air = Math.round(100.0F * p.getAirSupply() / Math.max(1, p.getMaxAirSupply()));
                y = row(g, font, col, "AIR", Math.max(0, air) + "%", y);
            }
            case MINING -> {
                y = row(g, font, col, "Y LEVEL", String.valueOf((int) p.getY()), y);
                y = row(g, font, col, "ORE IN RANGE", String.valueOf(oreCount), y);
                y = row(g, font, col, "NEAREST", oreNearest >= 0 ? oreNearest + " M" : "--", y);
            }
            case STEALTH -> IronHud.text(g, font, "SILENT RUNNING", 0, y, IronHud.argb(col, 220));
            case EMERGENCY -> IronHud.text(g, font, "SUIT FAILURE IMMINENT", 0, y, IronHud.argb(RED, 255));
            default -> {
                if (agl >= 0 && !p.onGround()) y = row(g, font, col, "GROUND", agl + " M", y);
            }
        }

        for (String[] r : IronHudWorld.rows(p, level, hSpeed)) {
            y = row(g, font, col, r[0], r[1], y);
        }

        // last death location
        var death = p.getLastDeathLocation();
        if (death.isPresent() && death.get().dimension().equals(level.dimension())) {
            BlockPos dp = death.get().pos();
            double dx = dp.getX() + 0.5D - p.getX();
            double dz = dp.getZ() + 0.5D - p.getZ();
            int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
            double bearing = Math.toDegrees(Math.atan2(dx, -dz));
            if (bearing < 0.0D) bearing += 360.0D;
            String[] dirs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
            String dir = dirs[(int) Math.floor((bearing + 22.5D) / 45.0D) % 8];
            row(g, font, col, "LAST DEATH", dist + " M " + dir, y + 4);
        }
    }

    private static int row(GuiGraphics g, Font font, int col, String label, String value, int y) {
        IronHud.text(g, font, label, 0, y, IronHud.argb(col, 170));
        IronHud.textRight(g, font, value, 176, y, IronHud.argb(col, 255));
        return y + 12;
    }

    private static int heading(LocalPlayer p) {
        float b = Mth.wrapDegrees(p.getYRot() + 180.0F);
        if (b < 0) b += 360.0F;
        return Math.round(b) % 360;
    }

    // ------------------------------------------------------------------ drawing: artificial horizon

    static void renderHorizon(GuiGraphics g, Font font, int col, int w, int h, LocalPlayer p) {
        int cx = w / 2;
        int cy = h / 2;
        float pitch = -p.getXRot();
        double r = Math.toRadians(roll);
        double cos = Math.cos(r);
        double sin = Math.sin(r);
        for (int deg = -40; deg <= 40; deg += 10) {
            float off = (pitch - deg) * 2.4F;
            if (Math.abs(off) > 80.0F) continue;
            int hw = deg == 0 ? 90 : 26;
            int alpha = deg == 0 ? 220 : 120;
            double x0 = -hw;
            double x1 = hw;
            int ax = cx + (int) Math.round(x0 * cos - off * sin);
            int ay = cy + (int) Math.round(x0 * sin + off * cos);
            int bx = cx + (int) Math.round(x1 * cos - off * sin);
            int by = cy + (int) Math.round(x1 * sin + off * cos);
            IronHud.line(g, ax, ay, bx, by, IronHud.argb(col, alpha));
            if (deg != 0) {
                IronHud.text(g, font, String.valueOf(Math.abs(deg)), bx + 3, by - 4, IronHud.argb(col, 140));
            }
        }
        // fixed aircraft reticle
        g.fill(cx - 22, cy, cx - 8, cy + 1, IronHud.argb(WHITE, 230));
        g.fill(cx + 8, cy, cx + 22, cy + 1, IronHud.argb(WHITE, 230));
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, IronHud.argb(WHITE, 230));
        String pr = String.format(Locale.ROOT, "PITCH %+d  ROLL %+d", Math.round(pitch), Math.round(roll));
        IronHud.text(g, font, pr, cx - HudFont.w(font, pr) / 2, cy + 90, IronHud.argb(col, 200));
    }

    // ------------------------------------------------------------------ drawing: warnings + assistant

    static java.util.List<String> warningList(LocalPlayer p, float energy, Mode mode) {
        java.util.List<String> list = new java.util.ArrayList<>();
        if (projEta >= 0.0F) {
            list.add(String.format(Locale.ROOT, "INCOMING %s  %.1fs", projName, projEta));
        }
        float ct = IronCollision.tti();
        if (ct >= 0.0F && ct < 2.0F) list.add(String.format(Locale.ROOT, "COLLISION  %.1fS  %dM", ct, Math.round(IronCollision.distance())));
        if (lava) list.add("HAZARD: LAVA NEARBY");
        if (fire || p.isOnFire()) list.add("HAZARD: FIRE");
        if (terrainAhead >= 0) list.add("TERRAIN AHEAD  " + terrainAhead + "M");
        if (vSpeed < -12.0D && agl >= 0 && agl / -vSpeed < 3.0D) list.add("GROUND IMPACT IMMINENT");
        StringBuilder miss = new StringBuilder();
        for (int i = 0; i < SLOTS.length; i++) {
            if (p.getItemBySlot(SLOTS[i]).isEmpty()) {
                if (miss.length() > 0) miss.append(", ");
                miss.append(SLOT_NAMES[i]);
            }
        }
        if (miss.length() > 0) list.add("SUIT INCOMPLETE: " + miss);
        float hp = p.getHealth() / Math.max(1.0F, p.getMaxHealth());
        if (hp < 0.3F) list.add("CRITICAL DAMAGE");
        for (int i = 0; i < SLOTS.length; i++) {
            int pc = integrity(p.getItemBySlot(SLOTS[i]));
            if (pc >= 0 && pc < 10) list.add("ARMOR CRITICAL: " + SLOT_NAMES[i]);
        }
        if (energy >= 0.0F && energy < 20.0F) list.add("LOW POWER  " + Math.round(energy) + "%");
        if (mode == Mode.SPACE && ClientState.reserve >= 0 && ClientState.reserveMax > 0
                && ClientState.reserve * 5 < ClientState.reserveMax) {
            list.add("OXYGEN LOW");
        }
        return list;
    }

    static void renderWarnings(GuiGraphics g, Font font, int w, long now, LocalPlayer p, float energy, Mode mode) {
        java.util.List<String> list = warningList(p, energy, mode);
        if (list.isEmpty()) return;
        float flash = 0.55F + 0.45F * Mth.sin(now * 0.012F);
        int cx = w / 2;
        int y = 78;
        int shown = 0;
        for (String s : list) {
            if (shown >= 4) break;
            int tw = HudFont.w(font, s);
            g.fill(cx - tw / 2 - 6, y - 2, cx + tw / 2 + 6, y + 10, IronHud.argb(0x300000, 150));
            IronHud.text(g, font, s, cx - tw / 2, y, IronHud.argb(RED, (int) (255 * flash)));
            y += 14;
            shown++;
        }
    }

    static void renderAssistant(GuiGraphics g, Font font, int w, int h, int col, long now) {
        if (!UsnConfig.CLIENT.ironHudJarvis.get()) return;
        String name = UsnConfig.CLIENT.ironHudAssistant.get();
        int y = h - 112;
        int cx = w / 2;
        for (Msg m : MSGS) {
            long age = now - m.born;
            if (age < 0L || age > 5200L) continue;
            float fade = age < 250L ? age / 250.0F : age > 4400L ? 1.0F - (age - 4400L) / 800.0F : 1.0F;
            int a = (int) (255 * Mth.clamp(fade, 0.0F, 1.0F));
            // type the text out quickly
            int chars = (int) Math.min(m.text.length(), age / 22L);
            String shown = m.text.substring(0, Math.max(0, chars));
            String full = name + ":  " + m.text;
            int tw = HudFont.w(font, full);
            g.fill(cx - tw / 2 - 8, y - 3, cx + tw / 2 + 8, y + 11, IronHud.argb(0x000000, a / 3));
            g.fill(cx - tw / 2 - 8, y - 3, cx - tw / 2 - 6, y + 11, IronHud.argb(col, a));
            IronHud.text(g, font, name + ":", cx - tw / 2, y, IronHud.argb(col, a));
            IronHud.text(g, font, shown, cx - tw / 2 + HudFont.w(font, name + ":  "), y, IronHud.argb(WHITE, a));
            y -= 16;
        }
    }
}
