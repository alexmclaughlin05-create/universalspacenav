package com.universalspacenav;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

/**
 * Stellar Gauntlet compatibility, server side.
 *
 * Diagnostics: every line starts with "[USN StoneWatch]". It logs the world's found mask at start, login and stop,
 * every change to it with the call stack (via StellarStoneWatchMixin), what the stone loot filter gets and returns,
 * and where stone items go once dropped.
 *
 * Fix: the Cosmic Herald's stone is marked found the moment its loot is rolled. If another mod then removes that
 * stone from the Herald's drops (or cancels the drops), the stone is gone for good. Here, after every other mod has
 * handled the Herald's drops, any stone that was rolled but will not reach the world is dropped after all, unless a
 * nearby player already has it. It is the same stone the mod already counted, so this never makes a duplicate.
 */
@EventBusSubscriber(modid = UniversalSpaceNavigation.MODID)
public final class StoneWatch {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String P = "[USN StoneWatch] ";
    private static final String NS = "stellargauntlet";
    private static final Set<String> STONES = Set.of("power_stone", "space_stone", "reality_stone", "soul_stone",
            "time_stone", "mind_stone");
    private static final ResourceLocation HERALD = ResourceLocation.fromNamespaceAndPath(NS, "cosmic_herald");
    private static final Map<LivingEntity, List<ItemEntity>> SNAP = new IdentityHashMap<>();
    private static Method foundMethod;
    private static boolean foundMissing;

    private StoneWatch() {
    }

    static boolean isStone(ItemStack s) {
        if (s == null || s.isEmpty()) return false;
        ResourceLocation k = BuiltInRegistries.ITEM.getKey(s.getItem());
        return NS.equals(k.getNamespace()) && STONES.contains(k.getPath());
    }

    private static String mask(MinecraftServer server) {
        if (server == null || foundMissing) return "?";
        try {
            if (foundMethod == null) {
                foundMethod = Class.forName("com.stellargauntlet.world.UniqueStones")
                        .getMethod("found", MinecraftServer.class);
            }
            return String.valueOf(foundMethod.invoke(null, server));
        } catch (Throwable t) {
            foundMissing = true;
            return "?";
        }
    }

    private static String items(List<ItemStack> list) {
        if (list == null) return "null";
        StringBuilder b = new StringBuilder("[");
        for (ItemStack s : list) {
            if (s == null || s.isEmpty()) continue;
            if (b.length() > 1) b.append(", ");
            b.append(s.getCount()).append("x ").append(BuiltInRegistries.ITEM.getKey(s.getItem()));
        }
        return b.append("]").toString();
    }

    private static String stack() {
        StackTraceElement[] st = new Throwable().getStackTrace();
        StringBuilder b = new StringBuilder();
        for (int i = 2; i < st.length && i < 45; i++) b.append("\n    at ").append(st[i]);
        return b.toString();
    }

    private static final String[] PREVIEW_PACKAGES = {"cy.jdkdigital.jeistuff."};
    private static int blocked;

    /** True while a loot-preview mod (not real play) is rolling loot tables on this thread. */
    static boolean inPreview() {
        try {
            return StackWalker.getInstance().walk(s -> s.anyMatch(f -> {
                String c = f.getClassName();
                for (String p : PREVIEW_PACKAGES) if (c.startsWith(p)) return true;
                return false;
            }));
        } catch (Throwable t) {
            return false;
        }
    }

    /** Called from the mixin before Stellar Gauntlet marks a stone found. True = skip it. */
    public static boolean blockMark(MinecraftServer server, Object stone) {
        if (!inPreview()) return false;
        blocked++;
        if (blocked <= 6 || blocked % 100 == 0) {
            LOG.info(P + "blocked a JEI loot preview from marking " + stone + " found (mask stays " + mask(server)
                    + ", blocked so far: " + blocked + ")");
        }
        return true;
    }

    /** Called from the mixin before Stellar Gauntlet changes its found mask. */
    public static void onMaskChange(String what, MinecraftServer server, Object stone) {
        try {
            LOG.info(P + what + (stone != null ? " " + stone : "") + " (mask before=" + mask(server) + ")" + stack());
        } catch (Throwable ignored) {
        }
    }

    /** Called from the mixin when the stone loot filter runs. Only logs lists that matter. */
    public static void onFilter(String dir, MinecraftServer server, List<ItemStack> list, ResourceLocation table) {
        try {
            boolean herald = table != null && table.getPath().contains("cosmic_herald");
            boolean hasStone = false;
            if (list != null) for (ItemStack s : list) if (isStone(s)) hasStone = true;
            if (!herald && !hasStone && "out".equals(dir)) return;
            if (!herald && !hasStone) return;
            if (inPreview()) return; // JEI preview rolls: not real loot, skip the noise
            LOG.info(P + "filter " + dir + " table=" + table + " mask=" + mask(server) + " items=" + items(list));
        } catch (Throwable ignored) {
        }
    }

    /** Names of the stones set in a mask, using Stellar Gauntlet's own stone list and bits. */
    private static String names(MinecraftServer server) {
        try {
            int m = Integer.parseInt(mask(server));
            Class<?> c = Class.forName("com.stellargauntlet.item.StellarStone");
            Method bit = c.getMethod("mask");
            StringBuilder b = new StringBuilder();
            for (Object s : c.getEnumConstants()) {
                if ((m & (Integer) bit.invoke(s)) != 0) b.append(b.length() > 0 ? ", " : "").append(s);
            }
            return m + (b.length() > 0 ? " (" + b + ")" : " (none)");
        } catch (Throwable t) {
            return mask(server);
        }
    }

    /** /usnstones status | reset  (operators). reset clears the six-stone record so they can drop again. */
    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("usnstones").requires(s -> s.hasPermission(2))
                .then(Commands.literal("status").executes(c -> {
                    MinecraftServer server = c.getSource().getServer();
                    c.getSource().sendSuccess(() -> Component.literal("Stellar stones marked found: " + names(server)),
                            false);
                    return 1;
                }))
                .then(Commands.literal("reset").executes(c -> {
                    MinecraftServer server = c.getSource().getServer();
                    try {
                        Class.forName("com.stellargauntlet.world.UniqueStones")
                                .getMethod("setFound", MinecraftServer.class, int.class).invoke(null, server, 0);
                    } catch (Throwable t) {
                        c.getSource().sendFailure(Component.literal("Stellar Gauntlet not found or changed: " + t));
                        return 0;
                    }
                    LOG.info(P + c.getSource().getTextName() + " reset the stone record");
                    c.getSource().sendSuccess(() -> Component.literal(
                            "Stone record cleared. Stones held by players are re-counted when they next log in."), true);
                    return 1;
                })));
    }

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent e) {
        LOG.info(P + "server started, found mask=" + mask(e.getServer()));
    }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent e) {
        LOG.info(P + "server stopping, found mask=" + mask(e.getServer()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer sp) {
            LOG.info(P + sp.getGameProfile().getName() + " logged in, found mask=" + mask(sp.server));
        }
    }

    private static boolean watched(LivingEntity le, List<ItemEntity> stones) {
        return HERALD.equals(BuiltInRegistries.ENTITY_TYPE.getKey(le.getType())) || !stones.isEmpty();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void dropsFirst(LivingDropsEvent e) {
        try {
            LivingEntity le = e.getEntity();
            if (le.level().isClientSide) return;
            List<ItemEntity> stones = new ArrayList<>();
            for (ItemEntity ie : e.getDrops()) if (isStone(ie.getItem())) stones.add(ie);
            if (!watched(le, stones)) return;
            List<ItemStack> all = new ArrayList<>();
            for (ItemEntity ie : e.getDrops()) all.add(ie.getItem());
            LOG.info(P + "drops (first) from " + BuiltInRegistries.ENTITY_TYPE.getKey(le.getType()) + " at "
                    + le.blockPosition() + ": " + items(all));
            if (!stones.isEmpty()) SNAP.put(le, stones);
        } catch (Throwable ignored) {
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void dropsLast(LivingDropsEvent e) {
        try {
            LivingEntity le = e.getEntity();
            if (le.level().isClientSide) return;
            List<ItemEntity> snap = SNAP.remove(le);
            List<ItemEntity> now = new ArrayList<>();
            for (ItemEntity ie : e.getDrops()) if (isStone(ie.getItem())) now.add(ie);
            if (snap == null && !watched(le, now)) return;
            List<ItemStack> all = new ArrayList<>();
            for (ItemEntity ie : e.getDrops()) all.add(ie.getItem());
            LOG.info(P + "drops (last) from " + BuiltInRegistries.ENTITY_TYPE.getKey(le.getType()) + " canceled="
                    + e.isCanceled() + ": " + items(all));
            if (snap == null || !(le.level() instanceof ServerLevel level)) return;
            for (ItemEntity ie : snap) {
                boolean arriving = !e.isCanceled() && e.getDrops().contains(ie);
                if (arriving) continue;
                ItemStack st = ie.getItem();
                String id = String.valueOf(BuiltInRegistries.ITEM.getKey(st.getItem()));
                if (st.isEmpty()) {
                    LOG.warn(P + "a stone was emptied out of the drops by another mod; not restoring");
                    continue;
                }
                if (ie.isAddedToLevel()) {
                    LOG.info(P + id + " left the drops list but is already in the world; nothing to do");
                    continue;
                }
                if (nearbyPlayerHas(level, le, st.getItem())) {
                    LOG.info(P + id + " left the drops list and a nearby player has it; not restoring");
                    continue;
                }
                ItemEntity drop = new ItemEntity(level, le.getX(), le.getY() + 0.5, le.getZ(), st.copy());
                drop.setDefaultPickUpDelay();
                level.addFreshEntity(drop);
                LOG.warn(P + "RESTORED " + id + ": another mod removed it from the drops"
                        + (e.isCanceled() ? " (drops event canceled)" : ""));
            }
        } catch (Throwable t) {
            LOG.warn(P + "drop check failed", t);
        }
    }

    private static boolean nearbyPlayerHas(ServerLevel level, Entity at, Item item) {
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(at) > 128 * 128) continue;
            if (p.getInventory().hasAnyMatching(s -> s.is(item))) return true;
        }
        return false;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onJoin(EntityJoinLevelEvent e) {
        try {
            if (e.getLevel().isClientSide() || !(e.getEntity() instanceof ItemEntity ie) || !isStone(ie.getItem())) return;
            LOG.info(P + "stone item " + BuiltInRegistries.ITEM.getKey(ie.getItem().getItem()) + " entering "
                    + e.getLevel().dimension().location() + " at " + ie.blockPosition() + " canceled=" + e.isCanceled()
                    + " loaded-from-disk=" + e.loadedFromDisk());
        } catch (Throwable ignored) {
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLeave(EntityLeaveLevelEvent e) {
        try {
            if (e.getLevel().isClientSide() || !(e.getEntity() instanceof ItemEntity ie)) return;
            if (!isStone(ie.getItem())) return; // a picked-up stone is already empty here; pickups log via markFound
            LOG.info(P + "stone item leaving world: " + items(List.of(ie.getItem())) + " reason=" + ie.getRemovalReason()
                    + " at " + ie.blockPosition());
        } catch (Throwable ignored) {
        }
    }
}
