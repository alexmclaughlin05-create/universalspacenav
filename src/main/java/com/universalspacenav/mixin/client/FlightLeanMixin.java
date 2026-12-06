package com.universalspacenav.mixin.client;

import com.mojang.math.Axis;
import com.mojang.blaze3d.vertex.PoseStack;
import com.universalspacenav.client.IronFlight;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leans the flying Iron Man body into the direction of flight, about the hips, inside the renderer's own body rotation. */
@Mixin(PlayerRenderer.class)
public abstract class FlightLeanMixin {
    @Inject(method = "setupRotations(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V",
            at = @At("TAIL"), require = 0)
    private void usn$lean(AbstractClientPlayer player, PoseStack ps, float bob, float yBodyRot, float partial, float scale,
            CallbackInfo ci) {
        float l = IronFlight.leanFor(player, partial);
        float bk = IronFlight.bankFor(player, partial);
        if (l == 0.0F && bk == 0.0F) return;
        ps.translate(0.0D, 0.9D, 0.0D);
        ps.mulPose(Axis.XP.rotationDegrees(-l));
        ps.mulPose(Axis.ZP.rotationDegrees(-bk));
        ps.translate(0.0D, -0.9D, 0.0D);
    }
}
