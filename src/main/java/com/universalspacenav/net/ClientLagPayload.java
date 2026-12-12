package com.universalspacenav.net;

import com.universalspacenav.UniversalSpaceNavigation;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: my own frame rate has been low for a couple of seconds (fps is only a hint, the server rate-limits). */
public record ClientLagPayload(int fps) implements CustomPacketPayload {
    public static final Type<ClientLagPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(UniversalSpaceNavigation.MODID, "client_lag"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ClientLagPayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, ClientLagPayload::fps, ClientLagPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
