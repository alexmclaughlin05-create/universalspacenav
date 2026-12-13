package com.universalspacenav.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.Tag;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Some mods (Stellar Gauntlet's "Spectral" effect) hand Minecraft their own Holder wrapper instead of the registry's
 * Holder.Reference. Networking copes, but saving the effect (MobEffectInstance.save, used for player data and by
 * Relics on every effect change) fails with "Unregistered holder", which kicks the player ("Internal server error").
 * Only while an effect is being saved, swap such a holder for the registry's own reference to the same effect.
 * Everything else still sees the mod's original holder.
 */
@Mixin(MobEffectInstance.class)
public abstract class MobEffectSaveFixMixin {
    @Unique
    private static final ThreadLocal<Boolean> usn$saving = ThreadLocal.withInitial(() -> Boolean.FALSE);

    @WrapMethod(method = "save")
    private Tag usn$wrapSave(Operation<Tag> original) {
        Boolean prev = usn$saving.get();
        usn$saving.set(Boolean.TRUE);
        try {
            return original.call();
        } finally {
            usn$saving.set(prev);
        }
    }

    @Inject(method = "getEffect", at = @At("RETURN"), cancellable = true)
    private void usn$registryHolder(CallbackInfoReturnable<Holder<MobEffect>> cir) {
        if (!usn$saving.get()) return;
        Holder<MobEffect> h = cir.getReturnValue();
        if (h == null || h instanceof Holder.Reference<MobEffect>) return;
        h.unwrapKey().flatMap(BuiltInRegistries.MOB_EFFECT::getHolder).ifPresent(cir::setReturnValue);
    }
}
