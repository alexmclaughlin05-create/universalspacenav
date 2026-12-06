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
        usn$cancelMarvelTilt(player, ps, partial);
        float l = IronFlight.leanFor(player, partial);
        float bk = IronFlight.bankFor(player, partial);
        if (l == 0.0F && bk == 0.0F) return;
        ps.translate(0.0D, 0.9D, 0.0D);
        ps.mulPose(Axis.XP.rotationDegrees(-l));
        ps.mulPose(Axis.ZP.rotationDegrees(-bk));
        ps.translate(0.0D, -0.9D, 0.0D);
    }

    /**
     * The Marvel mod tilts a flying suit from its sideways/forward speed only, which stacks on top of our lean and made the
     * body point down when climbing. When our lean is active, undo Marvel's tilt exactly (same maths as its renderer) first.
     */
    private static void usn$cancelMarvelTilt(AbstractClientPlayer player, PoseStack ps, float pt) {
        if (!(player instanceof net.minecraft.client.player.LocalPlayer lp)) return;
        if (IronFlight.leanFor(player, pt) == 0.0F && IronFlight.bankFor(player, pt) == 0.0F) return;
        if (!IronFlight.marvelFlying(player)) return;
        try {
            boolean mk19 = false;
            for (var slot : net.minecraft.world.entity.EquipmentSlot.values()) {
                if (slot.getType() != net.minecraft.world.entity.EquipmentSlot.Type.HUMANOID_ARMOR) continue;
                var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(player.getItemBySlot(slot).getItem());
                if (id.getPath().contains("mark_19")) mk19 = true;
            }
            double d = 0.05D / (player.getAbilities().getFlyingSpeed() * (mk19 ? 2.0D : 1.0D));
            float yaw = net.minecraft.util.Mth.lerp(pt, player.yRotO, player.getYRot());
            net.minecraft.world.phys.Vec3 v = lp.getDeltaMovementLerped(pt).yRot((yaw + 90.0F) * 0.017453292F)
                    .multiply(d, d, d);
            float ax = (float) (Math.max(-1.0D, Math.min(1.0D, v.x)) * 90.0D)
                    - (float) (v.y * Math.max(0.0D, Math.min(1.0D, v.x)) * 90.0D);
            float az = (float) (Math.max(-1.0D, Math.min(1.0D, v.z)) * 90.0D) / 3.0F;
            org.joml.Quaternionf q = new org.joml.Quaternionf().rotateX(ax * 0.017453292F).rotateZ(-az * 0.017453292F);
            q.invert();
            var last = ps.last();
            org.joml.Matrix4f m = last.pose();
            float tx = m.m30(), ty = m.m31(), tz = m.m32();
            m.rotateLocal(q);
            m.m30(tx).m31(ty).m32(tz);
            last.normal().rotateLocal(q);
        } catch (Throwable ignored) {
        }
    }
}
