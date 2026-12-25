package com.wf.wfmedical.treatment.network;

import com.wf.wfmedical.body.MedicalProfile;
import com.wf.wfmedical.body.attachment.IMedicalData;
import com.wf.wfmedical.body.attachment.MedicalAttachments;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.treatment.MedicalPoses;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;

public final class TreatmentNetwork {

    private TreatmentNetwork() {
    }

    public static int tourniquetMask(MedicalProfile profile) {
        int mask = 0;
        for (LimbType lt : LimbType.VALUES) {
            if (profile.limb(lt).hasTourniquet()) {
                mask |= (1 << lt.ordinal());
            }
        }
        return mask;
    }

    public static void broadcastTourniquets(LivingEntity entity, MedicalProfile profile) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity,
                new TourniquetStatePacket(entity.getId(), tourniquetMask(profile)));
    }

    public static void sendTourniquetsTo(ServerPlayer viewer, int entityId, int mask) {
        PacketDistributor.sendToPlayer(viewer, new TourniquetStatePacket(entityId, mask));
    }

    /** Also the actor's third-person pose ({@link MedicalPoses}) to it and its trackers. */
    public static void sendActiveTreatment(ServerPlayer player, ActiveTreatmentPacket packet) {
        PacketDistributor.sendToPlayer(player, packet);
        IMedicalData data = MedicalAttachments.get(player);
        MedicalPoses.Active a = packet.active() && data != null ? new MedicalPoses.Active(
                MedicalPoses.kind(packet.action(), data.getProfile().getActiveItemId()), packet.limb(),
                packet.targetEntityId(),
                player.level().getEntity(packet.targetEntityId()) instanceof LivingEntity patient && MedicalPoses.low(patient),
                packet.totalTicks(), packet.startGameTime()) : null;
        MedicalPoses.server(player, a);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new TreatmentPosePacket(player.getId(), a));
    }

    public static void sendTreatmentPoseTo(ServerPlayer viewer, ServerPlayer target) {
        MedicalPoses.Active a = MedicalPoses.of(target);
        if (a != null) {
            PacketDistributor.sendToPlayer(viewer, new TreatmentPosePacket(target.getId(), a));
        }
    }

    public static void sendTargetInfo(ServerPlayer medic, TreatmentTargetInfoPacket packet) {
        PacketDistributor.sendToPlayer(medic, packet);
    }

    public static void sendTargetSheet(ServerPlayer medic, TargetSheetInfoPacket packet) {
        PacketDistributor.sendToPlayer(medic, packet);
    }

}
