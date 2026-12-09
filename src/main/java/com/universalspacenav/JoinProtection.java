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

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        ACTIVE.remove(e.getEntity().getUUID());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingIncomingDamageEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        if (e.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        boolean safe = ACTIVE.containsKey(p.getUUID());
        if (!safe && lagOn()) {
            safe = tick < graceUntil;
            if (!safe && p.connection != null && p.connection.latency() > 1500) safe = true;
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
            boolean moved = dx * dx + dz * dz > 0.64D;
            boolean looked = Math.abs(net.minecraft.util.Mth.wrapDegrees(p.getYRot() - s.yaw)) > 1.0F
                    || Math.abs(p.getXRot() - s.pitch) > 1.0F;
            if (moved || looked || tick - s.start > max) {
                it.remove();
                p.displayClientMessage(Component.literal("Join protection ended"), true);
            }
        }
    }
}
