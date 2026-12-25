package com.wf.wfmedical.treatment.network;

import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.treatment.MedicalPoses;
import com.wf.wflib.platform.ids.Ids;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.Nullable;

/** Third-person treatment of player {@code entityId} to its trackers and itself; null => none. */
public record TreatmentPosePacket(int entityId, @Nullable MedicalPoses.Active active) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<TreatmentPosePacket> TYPE =
            new CustomPacketPayload.Type<>(Ids.of(WFMedical.MOD_ID, "treatment_pose"));

    public static final StreamCodec<FriendlyByteBuf, TreatmentPosePacket> STREAM_CODEC =
            CustomPacketPayload.codec(TreatmentPosePacket::encode, TreatmentPosePacket::decode);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static TreatmentPosePacket decode(FriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        int kind = buf.readVarInt() - 1;
        if (kind < 0) {
            return new TreatmentPosePacket(entityId, null);
        }
        int limb = buf.readVarInt() - 1;
        return new TreatmentPosePacket(entityId, new MedicalPoses.Active(MedicalPoses.Kind.values()[kind],
                limb < 0 ? null : LimbType.byOrdinal(limb), buf.readVarInt() - 1, buf.readVarInt() != 0,
                buf.readVarInt(), buf.readVarLong()));
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        if (active == null) {
            buf.writeVarInt(0);
            return;
        }
        buf.writeVarInt(active.kind().ordinal() + 1);
        buf.writeVarInt(active.limb() == null ? 0 : active.limb().ordinal() + 1);
        buf.writeVarInt(active.targetId() + 1);
        buf.writeVarInt(active.low() ? 1 : 0);
        buf.writeVarInt(active.ticks());
        buf.writeVarLong(active.start());
    }
}
