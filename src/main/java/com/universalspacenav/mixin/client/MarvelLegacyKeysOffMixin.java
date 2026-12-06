package com.universalspacenav.mixin.client;

import com.universalspacenav.UsnConfig;
import com.universalspacenav.client.IronHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Switches off Marvel Legacy's per-ability keys while an Iron Man helmet is worn; the suit wheel is used instead. */
@Pseudo
@Mixin(targets = "com.stxllarplanes.marvellegacy.init.ModKeyMappings$KeyHandler", remap = false)
public abstract class MarvelLegacyKeysOffMixin {
    @Inject(method = "onKeyInput", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void usn$keysOff(net.neoforged.neoforge.client.event.InputEvent.Key e, CallbackInfo ci) {
        try {
            if (UsnConfig.CLIENT.suitKeysToWheel.get() && IronHud.wearingHelmet(net.minecraft.client.Minecraft.getInstance().player)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
        }
    }
}
