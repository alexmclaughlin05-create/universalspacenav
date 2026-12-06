package com.universalspacenav.mixin.client;

import com.universalspacenav.UsnConfig;
import com.universalspacenav.client.IronHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hides Marvel Legacy's own power/key list (Repulsor - R, Unibeam - G ...) while the Stark visor HUD is showing. */
@Pseudo
@Mixin(targets = "com.stxllarplanes.marvellegacy.client.gui.overlay.PowerOverlay", remap = false)
public abstract class MarvelLegacyPowerHudHideMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void usn$hide(net.minecraft.client.gui.GuiGraphics g, net.minecraft.client.DeltaTracker dt, CallbackInfo ci) {
        try {
            if (UsnConfig.CLIENT.hideMarvelHud.get() && IronHud.active()) ci.cancel();
        } catch (Throwable ignored) {
        }
    }
}
