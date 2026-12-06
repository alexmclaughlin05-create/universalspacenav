package com.universalspacenav.mixin.client;

import com.universalspacenav.UsnConfig;
import com.universalspacenav.client.IronHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stops the Marvel mod drawing its own helmet HUD underneath the Stark visor HUD. */
@Pseudo
@Mixin(targets = "net.tintankgames.marvel.client.gui.MarvelGui", remap = false)
public abstract class MarvelHudHideMixin {
    @Inject(method = "renderOverlays", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void usn$hideOwnHud(net.neoforged.neoforge.client.event.RenderGuiLayerEvent.Post e, CallbackInfo ci) {
        try {
            if (UsnConfig.CLIENT.hideMarvelHud.get() && IronHud.active()) ci.cancel();
        } catch (Throwable ignored) {
        }
    }
}
