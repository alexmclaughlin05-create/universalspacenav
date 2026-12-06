package com.universalspacenav.client;

import com.universalspacenav.UniversalSpaceNavigation;
import com.universalspacenav.UsnConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Free 360 degree flight for the Marvel Iron Man suits (client side, you must be flying already).
 * W flies exactly where you look, including straight up and down, S backs up, A/D strafe.
 * Letting go of the keys makes you hover. Your body leans into the flight direction and thrusters glow.
 */
@EventBusSubscriber(modid = UniversalSpaceNavigation.MODID, value = Dist.CLIENT)
public final class IronFlight {
    private static float lean, leanPrev;
    private static float bank, bankPrev;
    private static Vec3 vel = Vec3.ZERO;

    private IronFlight() {
    }

    private static boolean flying(LocalPlayer p) {
        if (!IronHud.wearingHelmet(p) || p.isPassenger() || p.isSpectator()) return false;
        return p.getAbilities().flying || marvelFlying(p);
    }

    private static net.minecraft.core.component.DataComponentType<?> flyingType;
    private static boolean flyingLooked;

    /** Marvel's suits fly with a "flying" flag on the chest piece, not the normal creative-flight flag. */
    private static boolean marvelFlying(LocalPlayer p) {
        try {
            if (!flyingLooked) {
                flyingLooked = true;
                flyingType = net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_TYPE
                        .get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("marvel", "flying"));
            }
            if (flyingType == null) return false;
            Object v = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).get(flyingType);
            return Boolean.TRUE.equals(v);
        } catch (Throwable t) {
            return false;
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        leanPrev = lean;
        bankPrev = bank;
        if (p == null || mc.isPaused() || !flying(p)) {
            lean *= 0.7F;
            bank *= 0.7F;
            vel = Vec3.ZERO;
            return;
        }
        var cfg = UsnConfig.CLIENT;
        double speed = cfg.ironFlightSpeed.get();
        if (p.isSprinting()) speed *= 1.8D;

        if (cfg.ironFlight360.get() && mc.screen == null) {
            Vec3 look = p.getLookAngle();
            Vec3 right = look.cross(new Vec3(0.0D, 1.0D, 0.0D));
            right = right.lengthSqr() < 1.0E-6D ? Vec3.ZERO : right.normalize();
            float fwd = p.input.forwardImpulse;
            float side = p.input.leftImpulse;
            Vec3 want = look.scale(fwd).add(right.scale(-side));
            // vertical keys keep working through the normal flying controls (jump / sneak)
            Vec3 target = want.lengthSqr() > 1.0E-4D ? want.normalize().scale(speed) : Vec3.ZERO;
            Vec3 cur = p.getDeltaMovement();
            vel = new Vec3(cur.x, cur.y, cur.z).lerp(target, target == Vec3.ZERO ? 0.12D : 0.2D);
            // keep vertical drift from jump / sneak when no flight keys are held
            if (target == Vec3.ZERO) vel = new Vec3(vel.x, cur.y * 0.85D, vel.z);
            p.setDeltaMovement(vel);
            p.fallDistance = 0.0F;
        }

        Vec3 v = p.getDeltaMovement();
        double sp = v.length();
        float frac = (float) Mth.clamp(sp / Math.max(0.2D, cfg.ironFlightSpeed.get()), 0.0D, 1.3D);
        float leanTarget = 0.0F;
        if (cfg.ironFlightLean.get() && sp > 0.08D) {
            double pitchDeg = Math.toDegrees(Math.asin(Mth.clamp(v.y / sp, -1.0D, 1.0D)));
            // moving forward (relative to where the body faces) leans in, backing up leans a little the other way
            double yaw = Math.toRadians(p.yBodyRot);
            double fwdDot = v.x * -Math.sin(yaw) + v.z * Math.cos(yaw);
            double dir = Mth.clamp(fwdDot / Math.max(0.05D, Math.hypot(v.x, v.z)), -1.0D, 1.0D);
            float lf = (float) Mth.clamp(80.0D - pitchDeg * 0.9D, 15.0D, 110.0D);
            leanTarget = (float) (dir >= 0.0D ? frac * lf * Math.max(dir, 0.25D) : frac * -20.0D);
            if (Math.hypot(v.x, v.z) < 0.05D) leanTarget = (float) Mth.clamp(-pitchDeg * 0.3D + 20.0D, 0.0D, 30.0D) * frac;
        }
        lean = Mth.lerp(0.25F, lean, leanTarget);
        // bank into turns, like an aircraft: roll follows how fast you are turning
        float yawRate = Mth.wrapDegrees(p.getYRot() - p.yRotO);
        float bankTarget = cfg.ironFlightLean.get() && sp > 0.15D ? Mth.clamp(yawRate * 2.2F * frac, -50.0F, 50.0F) : 0.0F;
        bank = Mth.lerp(0.18F, bank, bankTarget);

        if (cfg.ironFlightLean.get() && sp > 0.15D && p.level().isClientSide) {
            var r = p.getRandom();
            double x = p.getX();
            double y = p.getY();
            double z = p.getZ();
            for (int i = 0; i < 2; i++) {
                p.level().addParticle(ParticleTypes.SOUL_FIRE_FLAME, x + (r.nextDouble() - 0.5D) * 0.3D, y + 0.1D,
                        z + (r.nextDouble() - 0.5D) * 0.3D, -v.x * 0.2D, -0.08D - sp * 0.1D, -v.z * 0.2D);
            }
            if (r.nextInt(3) == 0) {
                p.level().addParticle(ParticleTypes.END_ROD, x, y + 0.2D, z, -v.x * 0.1D, -0.05D, -v.z * 0.1D);
            }
        }
    }

    /** Bank (roll) in degrees for the local player: positive leans into a right turn. */
    public static float bankFor(net.minecraft.world.entity.player.Player pl, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || pl != mc.player) return 0.0F;
        float b = Mth.lerp(partial, bankPrev, bank);
        return Math.abs(b) > 0.5F ? b : 0.0F;
    }

    /** Body lean in degrees for the local player (0 for anyone else), used by the player-renderer mixin. */
    public static float leanFor(net.minecraft.world.entity.player.Player pl, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || pl != mc.player) return 0.0F;
        float l = Mth.lerp(partial, leanPrev, lean);
        if (marvelFlying(mc.player)) l *= 0.6F; // Marvel adds some tilt of its own
        return Math.abs(l) > 0.5F ? l : 0.0F;
    }
}
