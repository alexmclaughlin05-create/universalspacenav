package com.universalspacenav.mixin.client;

import com.universalspacenav.client.IronFlight;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While leaning into flight: arms swept back along the body, legs together, head kept level with the horizon. */
@Mixin(PlayerModel.class)
public abstract class FlightPoseMixin<T extends LivingEntity> extends HumanoidModel<T> {
    protected FlightPoseMixin(ModelPart root) {
        super(root);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"), require = 0)
    private void usn$streamline(T entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw,
            float headPitch, CallbackInfo ci) {
        float l = IronFlight.leanFor(entity instanceof net.minecraft.world.entity.player.Player pl ? pl : null, 1.0F);
        if (l < 20.0F) return;
        float f = Math.min(1.0F, (l - 20.0F) / 40.0F);
        float rad = Math.min(l, 100.0F) * 0.017453292F;
        this.head.xRot -= rad * 0.85F * f;
        this.hat.xRot = this.head.xRot;
        this.rightArm.xRot += (0.25F - this.rightArm.xRot) * f;
        this.leftArm.xRot += (0.25F - this.leftArm.xRot) * f;
        this.rightArm.zRot += (0.12F - this.rightArm.zRot) * f;
        this.leftArm.zRot += (-0.12F - this.leftArm.zRot) * f;
        this.rightLeg.xRot += (0.05F - this.rightLeg.xRot) * f;
        this.leftLeg.xRot += (0.05F - this.leftLeg.xRot) * f;
        this.rightLeg.zRot += (0.03F - this.rightLeg.zRot) * f;
        this.leftLeg.zRot += (-0.03F - this.leftLeg.zRot) * f;
    }
}
