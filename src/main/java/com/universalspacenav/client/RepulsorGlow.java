package com.universalspacenav.client;

import com.universalspacenav.UniversalSpaceNavigation;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.joml.Vector3f;

/**
 * Marvel's repulsor blast is a tiny model that is not drawn at all within 2.5 blocks of you (and some shader packs hide it),
 * so it looks invisible. This gives every Marvel repulsor blast a bright glowing core and trail you can always see.
 */
@EventBusSubscriber(modid = UniversalSpaceNavigation.MODID, value = Dist.CLIENT)
public final class RepulsorGlow {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("marvel", "repulsor");
    private static final DustParticleOptions CORE = new DustParticleOptions(new Vector3f(0.55f, 0.9f, 1f), 1.6f);

    private RepulsorGlow() {
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        for (Entity en : mc.level.entitiesForRendering()) {
            if (!ID.equals(BuiltInRegistries.ENTITY_TYPE.getKey(en.getType()))) continue;
            double x = en.getX(), y = en.getY(), z = en.getZ();
            var v = en.getDeltaMovement();
            for (int i = 0; i < 3; i++) {
                double t = i / 3.0D;
                mc.level.addParticle(CORE, true, x - v.x * t, y - v.y * t, z - v.z * t, 0, 0, 0);
            }
            mc.level.addParticle(ParticleTypes.END_ROD, true, x, y, z, -v.x * 0.05D, -v.y * 0.05D, -v.z * 0.05D);
        }
    }
}
