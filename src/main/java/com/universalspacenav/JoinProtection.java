package com.universalspacenav;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Server side. A player who has just joined (or arrived in another dimension) cannot be hurt until their game has
 * actually loaded: protection ends the moment they move sideways, turn the camera or attack, or after a time limit.
 * Void and /kill damage still apply.
 */
@EventBusSubscriber(modid = UniversalSpaceNavigation.MODID)
public final class JoinProtection {
    private static final class State {
        final long start;
        final double x, z;
        final float yaw, pitch;

        State(ServerPlayer p, long now) {
            start = now;
            x = p.getX();
            z = p.getZ();
            yaw = p.getYRot();
            pitch = p.getXRot();
        }
    }

    private static final Map<UUID, State> ACTIVE = new HashMap<>();
    private static long tick;
    private static long tickStartNs;
    private static long graceUntil;
    // players whose own client reported a low frame rate: protected until this tick
    private static final Map<UUID, Long> CLIENT_LOW = new HashMap<>();
    // per player: {window start tick, reports in this window}; at most 30 reports a minute (a cap, not a secret)
    private static final Map<UUID, long[]> REPORTS = new HashMap<>();
    // rolling record of the last 40 server ticks (about 2 seconds): how long each one took, in ns
    private static final long[] RECENT = new long[40];
    private static int recentAt;
    private static int recentN;

    private static boolean lagOn() {
        try {
            return UsnConfig.COMMON.lagProtection.get();
        } catch (Throwable t) {
            return true;
        }
    }

    @SubscribeEvent
    public static void onTickPre(ServerTickEvent.Pre e) {
        tickStartNs = System.nanoTime();
    }

    private JoinProtection() {
    }

    private static boolean on() {
        try {
            return UsnConfig.COMMON.joinProtection.get();
        } catch (Throwable t) {
            return true;
        }
    }

    private static void start(ServerPlayer p) {
        if (!on()) return;
        ACTIVE.put(p.getUUID(), new State(p, tick));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) start(p);
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) start(p);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) start(p);
    }

    /** Called when a player's client says its own frame rate is low. */
    public static void reportClientFps(ServerPlayer p, int fps) {
        if (!lagOn() || fps >= 15) return;
        UUID id = p.getUUID();
        long[] r = REPORTS.computeIfAbsent(id, k -> new long[] {tick, 0L});
        if (tick - r[0] >= 1200L) {
            r[0] = tick;
            r[1] = 0L;
        }
        if (r[1] >= 30L) return;
        r[1]++;
        CLIENT_LOW.put(id, tick + 40L);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        ACTIVE.remove(e.getEntity().getUUID());
        CLIENT_LOW.remove(e.getEntity().getUUID());
        REPORTS.remove(e.getEntity().getUUID());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingIncomingDamageEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        if (e.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        boolean safe = ACTIVE.containsKey(p.getUUID());
        if (!safe && lagOn()) {
            safe = tick < graceUntil;
            if (!safe && p.connection != null && p.connection.latency() > 1500) safe = true;
            if (!safe && tick < CLIENT_LOW.getOrDefault(p.getUUID(), 0L)) safe = true;
        }
        if (safe) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent e) {
        if (!ACTIVE.isEmpty() && e.getEntity() instanceof ServerPlayer p) end(p, true);
    }

    private static void end(ServerPlayer p, boolean say) {
        if (ACTIVE.remove(p.getUUID()) != null && say) {
            p.displayClientMessage(Component.literal("Join protection ended"), true);
        }
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post e) {
        tick++;
        if (tickStartNs != 0L) {
            long took = System.nanoTime() - tickStartNs;
            if (took > 500_000_000L) graceUntil = tick + (took > 5_000_000_000L ? 300 : 100);
            RECENT[recentAt] = took;
            recentAt = (recentAt + 1) % RECENT.length;
            if (recentN < RECENT.length) recentN++;
            // sustained low frame rate: the average over the last ~2 s is worse than 10 ticks per second
            if (recentN == RECENT.length && lagOn()) {
                long sum = 0;
                for (long v : RECENT) sum += v;
                if (sum / RECENT.length > 100_000_000L) graceUntil = Math.max(graceUntil, tick + 20);
            }
        }
        if (ACTIVE.isEmpty() || tick % 5 != 0) return;
        long max = 20L * UsnConfig.COMMON.joinProtectionSeconds.get();
        Iterator<Map.Entry<UUID, State>> it = ACTIVE.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            ServerPlayer p = e.getServer().getPlayerList().getPlayer(en.getKey());
            if (p == null) {
                it.remove();
                continue;
            }
            State s = en.getValue();
            double dx = p.getX() - s.x, dz = p.getZ() - s.z;
            // a block or two of drift and camera turns are ignored (login input); only real walking ends it
            boolean moved = dx * dx + dz * dz > 4.0D;
            if (moved || tick - s.start > max) {
                it.remove();
                p.displayClientMessage(Component.literal("Join protection ended"), true);
            }
        }
    }
}
