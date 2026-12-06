package com.universalspacenav.client;

import com.universalspacenav.UniversalSpaceNavigation;
import com.universalspacenav.UsnConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Iron Man suit flight, a dedicated subsystem.
 *
 * The flight model is a clean-room reproduction of how Create: Lanterns flies its ring bearer (no code copied; the
 * behaviour was measured from the mod and re-implemented with our own structure):
 *  - W thrusts along where you look. Acceleration falls off towards the gear's speed limit and is boosted when
 *    sprinting. Letting go of W coasts, S brakes, holding S halts you to a hover.
 *  - A / D strafe at low speed. Once you are cruising (about 45 blocks per second along your view) they steer instead,
 *    turning you smoothly.
 *  - Your velocity bends towards your view direction at a limited rate, so you carve turns instead of snapping.
 *  - Jump / sneak climb and sink gently, most strongly while hovering.
 *  - Speed gears: double tap W to shift up, tap S to shift down.
 *  - Body pose follows the real velocity (climbing leans you up, diving leans you down), banking follows turn rate.
 *
 * Marvel's own flying is still what switches flight on and off (its chest "flying" flag / creative flight). While this
 * system is active it owns the velocity: it clears the jump/sneak keys, which is the only thing Marvel's own flight
 * movement reacts to, and it cancels Marvel's body tilt in the renderer (see FlightLeanMixin).
 */
@EventBusSubscriber(modid = UniversalSpaceNavigation.MODID, value = Dist.CLIENT)
public final class IronFlight {
    // ---- model constants (blocks per tick unless noted) ----
    private static final double TOP_LIMIT = 50.0D;
    private static final double CRUISE = 2.5D;
    private static final double BUILD = 0.06D;
    private static final double ACCEL_FLOOR = 0.004D;
    private static final double SPRINT_ACCEL = 1.6D;
    private static final double OVERSPEED = 0.92D;
    private static final double STOPPED = 0.05D;
    private static final double GLIDE_FROM = 0.7D;
    private static final double GLIDE_FULL = 1.5D;
    private static final double THRUST = 0.048D;
    private static final double SLIDE = 0.9D;
    private static final double BRAKE = 0.84D;
    private static final double HOLD = 0.86D;
    private static final double COAST = 0.985D;
    private static final double MAX_BACKWARD = 0.45D;
    private static final double STEER = 0.1D;
    private static final double CLIMB = 0.6D;
    private static final double WATER_LIMIT = 1.25D;
    private static final int DOUBLE_TAP = 7;
    private static final int TAP = 5;

    private record Keys(double forward, double left, int vertical, boolean sprint, boolean halt) {
    }

    // ---- state ----
    private static Vec3 intended;
    private static Vec3 prePos = Vec3.ZERO;
    private static Vec3 vel = Vec3.ZERO;
    private static int gear;
    private static boolean wasActive;
    private static boolean halted;
    private static boolean rising;
    private static int ticks;
    private static int lastForwardPress = -1000;
    private static int lastJumpPress = -1000;
    private static boolean forwardWasDown;
    private static boolean jumpWasDown;
    private static int backHeld;
    private static float turnRate;
    private static float turned;

    // pose
    private static float lean, leanPrev;
    private static float bank, bankPrev;
    private static float pitchSmooth;
    private static float soar;

    private IronFlight() {
    }

    // =====================================================================================================
    // activation (Marvel decides when you fly, we decide how)
    // =====================================================================================================

    private static net.minecraft.core.component.DataComponentType<?> flyingType;
    private static boolean flyingLooked;

    /** Marvel's suits keep a "flying" flag on the chest piece. */
    public static boolean marvelFlying(net.minecraft.world.entity.player.Player p) {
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

    private static boolean suitFlying(LocalPlayer p) {
        if (!IronHud.wearingHelmet(p) || p.isPassenger() || p.isSpectator()) return false;
        return p.getAbilities().flying || marvelFlying(p);
    }

    /** True while our flight model owns the player's velocity. */
    private static boolean active(LocalPlayer p) {
        if (!UsnConfig.CLIENT.ironFlight360.get()) return false;
        if (!suitFlying(p)) return false;
        return !p.isFallFlying() && !p.isInLava() && !p.hasEffect(MobEffects.LEVITATION)
                && p.level().hasChunkAt(p.blockPosition());
    }

    // =====================================================================================================
    // gears
    // =====================================================================================================

    private static double[] gearSpeeds() {
        List<Integer> in = new ArrayList<>(UsnConfig.CLIENT.ironFlightGears.get());
        in.removeIf(i -> i == null || i < 5);
        if (in.isEmpty()) in.add(25);
        in.sort(Integer::compare);
        double[] out = new double[in.size()];
        for (int i = 0; i < out.length; i++) out[i] = Math.min(TOP_LIMIT, in.get(i) / 20.0D);
        return out;
    }

    private static int topGear() {
        return gearSpeeds().length - 1;
    }

    /** Speed limit of the current gear in blocks per tick. */
    private static double limit() {
        double[] g = gearSpeeds();
        return g[Mth.clamp(gear, 0, g.length - 1)];
    }

    public static int gear() {
        return gear;
    }

    private static boolean shift(LocalPlayer p, int target) {
        if (!active(p) || target < 0 || target > topGear() || target == gear) return false;
        gear = target;
        p.displayClientMessage(Component.literal(String.format("Thrusters  %d / %d   %d blocks/s", gear + 1,
                topGear() + 1, Math.round(limit() * 20.0D))), true);
        return true;
    }

    private static boolean halting() {
        return backHeld > TAP && !halted;
    }

    // =====================================================================================================
    // the model
    // =====================================================================================================

    private static double smooth(double t) {
        t = Mth.clamp(t, 0.0D, 1.0D);
        return t * t * (3.0D - 2.0D * t);
    }

    /** 0 while slow, 1 once you are flying properly; gates steering and thrust-vectoring. */
    private static double glide(double speed) {
        return smooth((speed - GLIDE_FROM) / (GLIDE_FULL - GLIDE_FROM));
    }

    /** 0 below ~45 blocks per second along your view, 1 at cruising speed: A/D steer instead of strafe. */
    private static double turning(double ahead) {
        return smooth((ahead - 0.9D * CRUISE) / (0.1D * CRUISE));
    }

    private static double ahead(Vec3 v, float yaw, float pitch) {
        return Math.max(0.0D, v.dot(Vec3.directionFromRotation(pitch, yaw)));
    }

    /** Degrees per tick to turn the view with A / D. */
    private static double turn(Vec3 v, float yaw, float pitch, Keys k) {
        double a = ahead(v, yaw, pitch);
        double rate = UsnConfig.CLIENT.ironFlightTurnRate.get();
        return -Mth.clamp(k.left(), -1.0D, 1.0D) * rate * glide(a) * turning(a);
    }

    private static double build(double along, boolean sprint, double top) {
        if (along >= top) return 0.0D;
        double accel = Math.max(1.0D, along / CRUISE)
                * (ACCEL_FLOOR + BUILD * (1.0D - along / Math.max(top, 1.0E-6D)))
                * (sprint ? SPRINT_ACCEL : 1.0D)
                * UsnConfig.CLIENT.ironFlightAcceleration.get();
        return Math.min(accel, top - along);
    }

    private static Vec3 turnToward(Vec3 from, Vec3 to, double max) {
        double d = Mth.clamp(from.dot(to), -1.0D, 1.0D);
        if (Math.acos(d) <= max) return to;
        Vec3 axis = from.cross(to);
        if (axis.lengthSqr() < 1.0E-12D) {
            axis = from.cross(new Vec3(0.0D, 1.0D, 0.0D));
            if (axis.lengthSqr() < 1.0E-12D) axis = from.cross(new Vec3(1.0D, 0.0D, 0.0D));
        }
        axis = axis.normalize();
        return from.scale(Math.cos(max)).add(axis.cross(from).scale(Math.sin(max))).normalize();
    }

    private static Vec3 step(Vec3 v, float yaw, float pitch, Keys k, double topIn, boolean water) {
        double top = Mth.clamp(topIn, STOPPED, TOP_LIMIT);
        if (water) top = Math.min(top, WATER_LIMIT);
        double speed = v.length();
        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
        boolean backing = v.dot(look) < 0.0D && speed <= MAX_BACKWARD + 1.0E-6D;
        double fwd = Mth.clamp(k.forward(), -1.0D, 1.0D);

        // hold S: brake to a hover
        if (k.halt() && fwd < 0.0D && speed > STOPPED && !backing) {
            Vec3 h = v.scale(UsnConfig.CLIENT.ironFlightBraking.get());
            return h.length() < STOPPED ? Vec3.ZERO : h;
        }

        double g = glide(speed);
        double t = turning(ahead(v, yaw, pitch));
        Vec3 dir = (k.vertical() != 0 && g > 0.0D)
                ? look.add(0.0D, k.vertical() * CLIMB * Math.min(2.0D, UsnConfig.CLIENT.ironFlightVertical.get()) * g, 0.0D).normalize() : look;
        float yr = yaw * 0.017453292F;
        Vec3 left = new Vec3(Mth.cos(yr), 0.0D, Mth.sin(yr));

        // bend the velocity towards the view (keeping any strafe component)
        Vec3 bent = v;
        if (g > 0.0D) {
            double along = k.left() != 0.0D ? v.dot(left) * (1.0D - t) : 0.0D;
            Vec3 rem = v.subtract(left.scale(along));
            double len = rem.length();
            if (len > 1.0E-6D) {
                bent = turnToward(rem.scale(1.0D / len), dir, STEER * g).scale(len).add(left.scale(along));
            }
        }

        // thrust axis: where you look (flat when hovering with no input)
        Vec3 axis = (g <= 0.0D && fwd == 0.0D) ? Vec3.directionFromRotation(0.0F, yaw) : dir;
        double along = bent.dot(axis);
        Vec3 perp = bent.subtract(axis.scale(along));

        if (fwd > 0.0D) {
            along += build(along, k.sprint(), top) * fwd;
        } else if (fwd < 0.0D) {
            along = Math.max(-MAX_BACKWARD, (along > 0.0D ? along * BRAKE : along) - THRUST * -fwd);
        } else {
            along *= Mth.lerp(g, HOLD, COAST);
        }

        Vec3 side = left.scale(Mth.clamp(k.left(), -1.0D, 1.0D) * (1.0D - 0.75D * g * t));
        double vert = k.vertical() * (1.0D - g);
        boolean input = side.lengthSqr() > 1.0E-6D || Math.abs(vert) > 1.0E-6D;
        double slide = input ? SLIDE : Mth.lerp(g, HOLD, SLIDE);
        perp = perp.scale(slide).add(side.scale(THRUST)).add(0.0D, vert * THRUST * UsnConfig.CLIENT.ironFlightVertical.get(), 0.0D);

        Vec3 result = axis.scale(along).add(perp);
        double len = result.length();
        if (len <= top) return result;
        double over = Math.min(speed, len) - top;
        double cap = Math.min(TOP_LIMIT, Math.max(top, top + over * (water ? 0.8D / (1.0D + 0.02D * Math.max(0.0D, over)) : OVERSPEED)));
        return result.scale(cap / len);
    }

    // =====================================================================================================
    // Minecraft hooks
    // =====================================================================================================

    /** Vanilla adds its own small air acceleration right after this event; we subtract it so ours is exact. */
    private static Vec3 airControl(LocalPlayer p, Input in) {
        float use = p.isUsingItem() && !p.isPassenger() ? 0.2F : 1.0F;
        Vec3 inp = new Vec3(in.leftImpulse * use * 0.98F, 0.0D, in.forwardImpulse * use * 0.98F);
        if (inp.lengthSqr() < 1.0E-7D) return Vec3.ZERO;
        float s = p.getAbilities().flying
                ? p.getAbilities().getFlyingSpeed() * (p.isSprinting() ? 2.0F : 1.0F)
                : (p.isSprinting() ? 0.026F : 0.02F);
        Vec3 m = (inp.lengthSqr() > 1.0D ? inp.normalize() : inp).scale(s);
        float sin = Mth.sin(p.getYRot() * 0.017453292F);
        float cos = Mth.cos(p.getYRot() * 0.017453292F);
        return new Vec3(m.x * cos - m.z * sin, m.y, m.z * cos + m.x * sin);
    }

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent e) {
        if (!(e.getEntity() instanceof LocalPlayer p)) return;
        turnBy(p, 1.0F);
        turnRate = 0.0F;
        intended = null;
        if (!active(p)) {
            rising = false;
            return;
        }
        Input in = e.getInput();
        rising = in.jumping;
        int vertical = (in.jumping ? 1 : 0) - (in.shiftKeyDown ? 1 : 0);
        // Marvel's own flight movement only reacts to these two keys, we use them for climbing instead
        in.jumping = false;
        in.shiftKeyDown = false;
        Vec3 cur = p.getDeltaMovement();
        if (p.onGround()) {
            if (vertical > 0) p.setDeltaMovement(cur.x, Math.max(cur.y, THRUST), cur.z);
            return;
        }
        Keys k = new Keys(in.forwardImpulse, in.leftImpulse, vertical, p.isSprinting(), halting());
        turnRate = (float) turn(cur, p.getYRot(), p.getXRot(), k);
        turned = 0.0F;
        Vec3 out = step(cur, p.getYRot() + turnRate, p.getXRot(), k, limit(), p.isInWater());
        intended = out;
        prePos = p.position();
        p.setDeltaMovement(out.subtract(airControl(p, in)));
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof LocalPlayer p) || p != Minecraft.getInstance().player) return;
        if (intended == null || !active(p)) return;
        Vec3 moved = p.position().subtract(prePos);
        Vec3 v = intended;
        // anything we flew into takes the speed out of that direction, so momentum is honest
        double vx = Math.abs(moved.x) + 1.0E-4D < Math.abs(v.x) ? moved.x : v.x;
        double vy = Math.abs(moved.y) + 1.0E-4D < Math.abs(v.y) ? moved.y : v.y;
        double vz = Math.abs(moved.z) + 1.0E-4D < Math.abs(v.z) ? moved.z : v.z;
        vel = new Vec3(vx, vy, vz);
        p.setDeltaMovement(vel);
        p.fallDistance = 0.0F;
        if (halting() && vel.length() < STOPPED) halted = true;
        intended = null;
    }

    /** Smoothly spread this tick's A/D turn over the rendered frames. */
    private static void turnBy(LocalPlayer p, float f) {
        float target = turnRate * Mth.clamp(f, 0.0F, 1.0F);
        float d = target - turned;
        turned = target;
        if (d == 0.0F) return;
        p.setYRot(p.getYRot() + d);
        p.yRotO += d;
        p.setYHeadRot(p.getYHeadRot() + d);
    }

    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Pre e) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || turnRate == 0.0F || Minecraft.getInstance().isPaused()) return;
        turnBy(p, e.getPartialTick().getGameTimeDeltaPartialTick(false));
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        ticks++;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        leanPrev = lean;
        bankPrev = bank;
        if (p == null || mc.isPaused()) return;
        boolean on = active(p);
        // fast flight outruns the per-tick bounding box the renderer culls with, which can hide the body
        p.noCulling = on;
        if (on != wasActive) {
            wasActive = on;
            gear = 0;
            halted = false;
            backHeld = 0;
            lastForwardPress = -1000;
            if (on && p.onGround()) {
                Vec3 d = p.getDeltaMovement();
                if (d.y < 0.42D) p.setDeltaMovement(d.x, 0.42D, d.z);
            }
        }
        if (!on) {
            turnRate = 0.0F;
            soar *= 0.8F;
            pitchSmooth *= 0.8F;
            lean = lean * 0.7F;
            bank = bank * 0.7F;
            forwardWasDown = false;
            backHeld = 0;
            jumpWasDown = mc.options.keyJump.isDown();
            return;
        }
        if (gear > topGear()) gear = topGear();

        // speed gears: double tap W up, tap S down, hold S to brake to a hover
        boolean noScreen = mc.screen == null;
        boolean fwdDown = noScreen && mc.options.keyUp.isDown();
        boolean backDown = noScreen && mc.options.keyDown.isDown();
        if (fwdDown && !forwardWasDown) {
            if (ticks - lastForwardPress <= DOUBLE_TAP && shift(p, gear + 1)) lastForwardPress = -1000;
            else lastForwardPress = ticks;
        }
        forwardWasDown = fwdDown;
        if (backDown) {
            backHeld++;
        } else {
            if (backHeld > 0 && backHeld <= TAP) shift(p, gear - 1);
            backHeld = 0;
            halted = false;
        }
        // double tap jump still lands you, like normal Marvel / creative flight
        boolean jumpDown = noScreen && mc.options.keyJump.isDown();
        if (jumpDown && !jumpWasDown) {
            if (ticks - lastJumpPress <= DOUBLE_TAP && p.getAbilities().flying) {
                p.getAbilities().flying = false;
                p.onUpdateAbilities();
                lastJumpPress = -1000;
            } else {
                lastJumpPress = ticks;
            }
        }
        jumpWasDown = jumpDown;

        poseAndEffects(p, mc);
    }

    // =====================================================================================================
    // body orientation (follows the real velocity) and effects
    // =====================================================================================================

    private static void poseAndEffects(LocalPlayer p, Minecraft mc) {
        var cfg = UsnConfig.CLIENT;
        Vec3 v = p.getDeltaMovement();
        double sp = v.length();
        double vh = Math.hypot(v.x, v.z);
        float k = cfg.ironFlightLeanSmoothing.get().floatValue();

        if (cfg.ironFlightLean.get()) {
            // pitch of the velocity measured against the way the body faces: moving backwards gives +-180, so the
            // body leans head-first the way it is actually travelling instead of lying face-down while drifting back
            double yawF = Math.toRadians(p.getYRot());
            double alongF = v.x * -Math.sin(yawF) + v.z * Math.cos(yawF);
            float pitchTarget = sp > 0.3D ? (float) Math.toDegrees(Math.atan2(v.y, alongF)) : 0.0F;
            pitchSmooth += Mth.wrapDegrees(pitchTarget - pitchSmooth) * k;
            pitchSmooth = Mth.wrapDegrees(pitchSmooth);
            float soarTarget = (float) smooth((sp - 0.85D) / (1.6D - 0.85D));
            soar += (soarTarget - soar) * 0.2F;
            // slow flight: a little lean into the way you are drifting, upright when hovering
            double yaw = Math.toRadians(p.getYRot());
            double along = v.x * -Math.sin(yaw) + v.z * Math.cos(yaw);
            float slow = (float) Mth.clamp(along * 40.0D, -15.0D, 28.0D);
            // fast flight: body axis lined up with the velocity, so climbing means head up and diving means head down
            float fast = Mth.clamp(90.0F - pitchSmooth, -100.0F, 170.0F);
            float target = Mth.lerp(soar, slow, fast);
            lean += (target - lean) * k;
            double frac = Mth.clamp(sp / CRUISE, 0.0D, 1.0D);
            float yawRate = Mth.wrapDegrees(p.getYRot() - p.yRotO);
            float bankTarget = (float) Mth.clamp(yawRate * 3.0F * frac * cfg.ironFlightBank.get(), -45.0D, 45.0D);
            bank += (bankTarget - bank) * 0.25F;

            // no flame particles in first person: they sit at the feet and fill the view when looking down
            if (sp > 0.15D && p.level().isClientSide && !Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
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
        } else {
            lean *= 0.7F;
            bank *= 0.7F;
        }
    }

    /** Bank (roll) in degrees for the local player: positive leans into a right turn. */
    public static float bankFor(net.minecraft.world.entity.player.Player pl, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || pl != mc.player) return 0.0F;
        float b = Mth.lerp(partial, bankPrev, bank);
        return Math.abs(b) > 0.5F ? b : 0.0F;
    }

    /** Body lean in degrees from upright for the local player (0 for anyone else), used by the renderer mixin. */
    public static float leanFor(net.minecraft.world.entity.player.Player pl, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || pl != mc.player) return 0.0F;
        float l = Mth.lerp(partial, leanPrev, lean);
        return Math.abs(l) > 0.5F ? l : 0.0F;
    }
}
