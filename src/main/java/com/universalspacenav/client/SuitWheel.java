package com.universalspacenav.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.universalspacenav.UniversalSpaceNavigation;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.attachment.AttachmentType;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Suit abilities wheel. Hold the key, point at an ability, let go to use it. This replaces the per-ability keys that
 * Marvel Legacy / Integrated Superheroes give the Iron Man suits (those keys are switched off while you wear a suit helmet).
 */
@EventBusSubscriber(modid = UniversalSpaceNavigation.MODID, value = Dist.CLIENT)
public final class SuitWheel {
    public static final KeyMapping KEY = new KeyMapping("key.universalspacenav.suit_wheel", GLFW.GLFW_KEY_Z,
            "key.categories.universalspacenav");
    private static final String LEGACY = "com.stxllarplanes.marvellegacy.";
    private static int releaseIn = -1;
    private static String releaseName;
    private static int releaseSlot;

    private SuitWheel() {
    }

    @EventBusSubscriber(modid = UniversalSpaceNavigation.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Keys {
        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent e) {
            e.register(KEY);
        }
    }

    /** One entry: the Marvel Legacy slot index and its power name. */
    record Entry(int slot, String name) {
        String label() {
            String n = name.replace('_', ' ').replace('-', ' ').trim();
            StringBuilder sb = new StringBuilder();
            for (String w : n.split("\\s+")) {
                if (w.isEmpty()) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1).toLowerCase(Locale.ROOT));
            }
            return sb.toString();
        }
    }

    private static Class<?> cls(String n) throws ClassNotFoundException {
        try {
            return Class.forName(LEGACY + n, false, Thread.currentThread().getContextClassLoader());
        } catch (Throwable t) {
            return Class.forName(LEGACY + n);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static List<Entry> entries() {
        List<Entry> out = new ArrayList<>();
        try {
            var p = Minecraft.getInstance().player;
            if (p == null) return out;
            Object sup = cls("init.AttachmentsRegistry").getField("PLAYER_DATA").get(null);
            Object type = ((Supplier) sup).get();
            Object data = p.getData((AttachmentType) type);
            var gap = data.getClass().getMethod("getActivePower", int.class);
            for (int i = 0; i < 8; i++) {
                Object pw;
                try {
                    pw = gap.invoke(data, i);
                } catch (Throwable t) {
                    break;
                }
                if (pw == null) continue;
                String name = (String) pw.getClass().getMethod("getName").invoke(pw);
                if (name == null || name.equals("none") || name.isEmpty()) continue;
                out.add(new Entry(i, name));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    static void send(String phase, String name, int slot) {
        try {
            Object pkt = cls("network.packet.PowerHandlerPacket")
                    .getConstructor(String.class, String.class, int.class).newInstance(phase, name, slot);
            PacketDistributor.sendToServer((CustomPacketPayload) pkt);
        } catch (Throwable t) {
            UniversalSpaceNavigation.LOGGER.warn("Suit wheel could not trigger {}: {}", name, t.toString());
        }
    }

    static void use(Entry e) {
        send("press", e.name(), e.slot());
        releaseName = e.name();
        releaseSlot = e.slot();
        releaseIn = 8;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        if (releaseIn >= 0 && --releaseIn < 0) send("release", releaseName, releaseSlot);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        while (KEY.consumeClick()) {
            // with Stark Industries: Advanced Arsenal installed, its weapon wheel (G) already holds these abilities
            if (mc.screen == null && IronHud.wearingHelmet(mc.player)
                    && !net.neoforged.fml.ModList.get().isLoaded("starkarsenal")) mc.setScreen(new WheelScreen());
        }
    }

    static final class WheelScreen extends Screen {
        private final List<Entry> list = entries();
        private int hover = -1;

        WheelScreen() {
            super(Component.literal("Suit systems"));
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        @Override
        public void tick() {
            long win = Minecraft.getInstance().getWindow().getWindow();
            int code = KEY.getKey().getValue();
            if (!InputConstants.isKeyDown(win, code)) {
                if (hover >= 0 && hover < list.size()) use(list.get(hover));
                onClose();
            }
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            int cx = width / 2, cy = height / 2;
            int col = 0x45E6FF;
            int n = Math.max(1, list.size());
            int rIn = 34, rOut = 96;
            g.fill(0, 0, width, height, 0x66000000);
            hover = -1;
            double dx = mx - cx, dy = my - cy;
            double dist = Math.sqrt(dx * dx + dy * dy);
            if (dist > 16 && !list.isEmpty()) {
                double ang = Math.toDegrees(Math.atan2(dy, dx)) + 90.0;
                ang = ((ang % 360) + 360) % 360;
                hover = Math.min(n - 1, (int) (ang / (360.0 / n)));
            }
            for (int i = 0; i < list.size(); i++) {
                double mid = Math.toRadians((i + 0.5) * 360.0 / n - 90.0);
                int px = cx + (int) Math.round(Math.cos(mid) * 66), py = cy + (int) Math.round(Math.sin(mid) * 66);
                boolean h = i == hover;
                int bw = 56, bh = 22;
                g.fill(px - bw, py - bh / 2, px + bw, py + bh / 2, h ? 0xAA0B3A52 : 0x7703121E);
                int edge = IronHud.argb(col, h ? 255 : 120);
                g.fill(px - bw, py - bh / 2, px + bw, py - bh / 2 + 1, edge);
                g.fill(px - bw, py + bh / 2 - 1, px + bw, py + bh / 2, edge);
                g.drawCenteredString(font, list.get(i).label(), px, py - 4, h ? 0xFFFFFF : 0xA8E8F5);
            }
            // centre hub
            IronHud.ellipse(g, cx, cy, 22, 22, IronHud.argb(col, 220), 90);
            IronHud.ellipse(g, cx, cy, 8, 8, IronHud.argb(col, 140), 40);
            String c = list.isEmpty() ? "No suit abilities" : hover >= 0 ? list.get(hover).label() : "Suit systems";
            g.drawCenteredString(font, c, cx, cy + rOut + 12, 0xFFFFFF);
        }

        @Override
        public boolean mouseClicked(double x, double y, int b) {
            if (hover >= 0 && hover < list.size()) use(list.get(hover));
            onClose();
            return true;
        }
    }
}
