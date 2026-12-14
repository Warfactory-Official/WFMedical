package com.wf.wfmedical.body.network;

import com.wf.wfmedical.WFMedical;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.FriendlyByteBuf;
import com.wf.wflib.platform.ids.Ids;

public record DownedStatePacket(int entityId, boolean downed) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<DownedStatePacket> TYPE =
            new CustomPacketPayload.Type<>(Ids.of(WFMedical.MOD_ID, "downed_state"));

    public static final StreamCodec<FriendlyByteBuf, DownedStatePacket> STREAM_CODEC =
            CustomPacketPayload.codec(DownedStatePacket::encode, DownedStatePacket::decode);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static DownedStatePacket decode(FriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        boolean downed = buf.readBoolean();
        return new DownedStatePacket(entityId, downed);
    }

    @Override
    public int entityId() {
        return entityId;
    }

    @Override
    public boolean downed() {
        return downed;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeBoolean(downed);
    }
}
