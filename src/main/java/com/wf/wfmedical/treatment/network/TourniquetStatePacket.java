package com.wf.wfmedical.treatment.network;

import com.wf.wfmedical.WFMedical;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.FriendlyByteBuf;
import com.wf.wflib.platform.ids.Ids;

public record TourniquetStatePacket(int entityId, int mask) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<TourniquetStatePacket> TYPE =
            new CustomPacketPayload.Type<>(Ids.of(WFMedical.MOD_ID, "tourniquet_state"));

    public static final StreamCodec<FriendlyByteBuf, TourniquetStatePacket> STREAM_CODEC =
            CustomPacketPayload.codec(TourniquetStatePacket::encode, TourniquetStatePacket::decode);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static TourniquetStatePacket decode(FriendlyByteBuf buf) {
        return new TourniquetStatePacket(buf.readVarInt(), buf.readVarInt());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeVarInt(mask);
    }
}
