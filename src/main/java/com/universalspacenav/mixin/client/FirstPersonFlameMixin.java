package com.universalspacenav.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Marvel's suit thruster flame is a big blocky sprite; in first person it sits in front of the camera. Drop it there. */
@Mixin(ParticleEngine.class)
public abstract class FirstPersonFlameMixin {
    @Inject(method = "createParticle", at = @At("HEAD"), cancellable = true, require = 0)
    private void usn$noCloseFlame(ParticleOptions options, double x, double y, double z, double vx, double vy,
            double vz, CallbackInfoReturnable<Particle> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.options.getCameraType().isFirstPerson()) return;
        var key = BuiltInRegistries.PARTICLE_TYPE.getKey(options.getType());
        if (key == null || !"marvel".equals(key.getNamespace()) || !key.getPath().contains("flame")) return;
        double dx = x - mc.player.getX(), dy = y - mc.player.getY(), dz = z - mc.player.getZ();
        if (dx * dx + dy * dy + dz * dz < 36.0D) cir.setReturnValue(null);
    }
}
