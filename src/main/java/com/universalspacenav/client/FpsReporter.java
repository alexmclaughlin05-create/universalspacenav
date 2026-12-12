package com.universalspacenav.client;

import com.universalspacenav.UniversalSpaceNavigation;
import com.universalspacenav.net.ClientLagPayload;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Counts this player's own frames once a second. When the frame rate stays under 15 for two seconds, tells the server
 * (at most once a second) so it can hold off damage while the game is struggling.
 */
@EventBusSubscriber(modid = UniversalSpaceNavigation.MODID, value = Dist.CLIENT)
public final class FpsReporter {
    private static long windowStart;
    private static int frames;
    private static int lowSeconds;
    private static long lastSent;

    private FpsReporter() {
    }

    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Pre e) {
        long now = System.currentTimeMillis();
        if (windowStart == 0L) windowStart = now;
        frames++;
        long span = now - windowStart;
        if (span < 1000L) return;
        int fps = (int) Math.round(frames * 1000.0 / span);
        windowStart = now;
        frames = 0;
        lowSeconds = fps < 15 ? lowSeconds + 1 : 0;
        if (lowSeconds >= 2 && now - lastSent >= 1000L && Minecraft.getInstance().getConnection() != null) {
            lastSent = now;
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(new ClientLagPayload(fps));
        }
    }
}
