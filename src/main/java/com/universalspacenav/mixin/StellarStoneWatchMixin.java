package com.universalspacenav.mixin;

import com.universalspacenav.StoneWatch;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Stellar Gauntlet keeps a world-wide "found" mask so each of the six stones exists once. Just Enough Stuff rolls
 * every loot table (with global loot modifiers) whenever a player joins, to build its JEI loot pages; those preview
 * rolls went through Stellar Gauntlet's filter and marked all six stones found before anyone played.
 * Fix: a markFound call that comes from Just Enough Stuff's loot preview is skipped. Real finds are unchanged.
 * Also logs every change to the mask with its call stack. If either mod is absent or changes, require=0 makes this
 * inert.
 */
@Pseudo
@Mixin(targets = "com.stellargauntlet.world.UniqueStones", remap = false)
public abstract class StellarStoneWatchMixin {
    @Inject(method = "markFound(Lnet/minecraft/server/MinecraftServer;Lcom/stellargauntlet/item/StellarStone;)V",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void usn$markFound(MinecraftServer server, @Coerce Object stone, CallbackInfo ci) {
        if (StoneWatch.blockMark(server, stone)) {
            ci.cancel(); // a JEI loot preview roll, not a real find
            return;
        }
        StoneWatch.onMaskChange("markFound", server, stone);
    }

    @Inject(method = "release(Lnet/minecraft/server/MinecraftServer;Lcom/stellargauntlet/item/StellarStone;)V",
            at = @At("HEAD"), remap = false, require = 0)
    private static void usn$release(MinecraftServer server, @Coerce Object stone, CallbackInfo ci) {
        StoneWatch.onMaskChange("release", server, stone);
    }

    @Inject(method = "setFound(Lnet/minecraft/server/MinecraftServer;I)V",
            at = @At("HEAD"), remap = false, require = 0)
    private static void usn$setFound(MinecraftServer server, int value, CallbackInfo ci) {
        StoneWatch.onMaskChange("setFound=" + value, server, null);
    }

    @Inject(method = "filter(Lnet/minecraft/server/MinecraftServer;Lit/unimi/dsi/fastutil/objects/ObjectArrayList;Lnet/minecraft/resources/ResourceLocation;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;",
            at = @At("HEAD"), remap = false, require = 0)
    private static void usn$filterIn(MinecraftServer server, ObjectArrayList<ItemStack> items, ResourceLocation table,
            CallbackInfoReturnable<ObjectArrayList<ItemStack>> cir) {
        StoneWatch.onFilter("in", server, items, table);
    }

    @Inject(method = "filter(Lnet/minecraft/server/MinecraftServer;Lit/unimi/dsi/fastutil/objects/ObjectArrayList;Lnet/minecraft/resources/ResourceLocation;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;",
            at = @At("RETURN"), remap = false, require = 0)
    private static void usn$filterOut(MinecraftServer server, ObjectArrayList<ItemStack> items, ResourceLocation table,
            CallbackInfoReturnable<ObjectArrayList<ItemStack>> cir) {
        StoneWatch.onFilter("out", server, cir.getReturnValue(), table);
    }
}
