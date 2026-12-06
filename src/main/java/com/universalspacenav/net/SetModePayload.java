package com.universalspacenav.net;

import com.universalspacenav.NavMode;
import com.universalspacenav.UniversalSpaceNavigation;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: please set my destination to this one. The server checks the value and the cooldown. */
public record SetModePayload(int mode) implements CustomPacketPayload {
    public static final Type<SetModePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(UniversalSpaceNavigation.MODID, "set_mode"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SetModePayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, SetModePayload::mode, SetModePayload::new);

    public SetModePayload(NavMode m) {
        this(m.ordinal());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
