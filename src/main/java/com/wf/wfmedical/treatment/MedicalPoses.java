package com.wf.wfmedical.treatment;

import com.wf.ahf.hook.AhfHooks;
import com.wf.ahf.pose.PoseLibrary;
import com.wf.ahf.stance.AhfStance;
import com.wf.ahf.stance.Posture;
import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.trauma.TreatmentAction;
import com.wf.wflib.platform.ids.Ids;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Third-person treatment body: AHF pose set (tools/treatment/poses.py) + hands solved onto the treated limb
 * ({@link TreatmentReach}). Server from the actor's active treatment ({@code TreatmentNetwork.sendActiveTreatment}),
 * clients from {@code TreatmentPosePacket}.
 */
public final class MedicalPoses {

    public enum Kind {
        WRAP, TWIST, PRESS, INJECT, RUB, DAB, TRANSFUSE, SWALLOW, KIT, COMPRESS
    }

    /** {@code targetId} &lt; 0 => self; {@code low}: patient on the ground. */
    public record Active(Kind kind, @Nullable LimbType limb, int targetId, boolean low, int ticks, long start) {

        public boolean self() {
            return targetId < 0;
        }

        ResourceLocation set() {
            if (!self()) {
                return low ? KNEEL : STAND;
            }
            return limb != null && limb.isLeg() && kind != Kind.SWALLOW ? LEAN : STAND;
        }
    }

    public static final ResourceLocation STAND = Ids.of(WFMedical.MOD_ID, "treat_stand");
    public static final ResourceLocation LEAN = Ids.of(WFMedical.MOD_ID, "treat_lean");
    public static final ResourceLocation KNEEL = Ids.of(WFMedical.MOD_ID, "treat_kneel");
    /** Blocks, = poses.py. */
    private static final float KNEEL_DROP = 0.233F;
    private static final float MODEL_SCALE = 0.9375F;
    private static final float MODEL_FEET = 1.501F;

    /** Read cross-thread by pose queries; removed on logout/clone. */
    private static final Map<Player, Active> SERVER = new ConcurrentHashMap<>();
    /** Entity id; client main thread. */
    private static final Int2ObjectOpenHashMap<Active> CLIENT = new Int2ObjectOpenHashMap<>();

    private MedicalPoses() {
    }

    /** Mod construction, both sides. */
    public static void register() {
        for (ResourceLocation id : new ResourceLocation[]{STAND, LEAN, KNEEL}) {
            String path = "/assets/" + id.getNamespace() + "/animations/" + id.getPath() + ".glb";
            try (InputStream in = MedicalPoses.class.getResourceAsStream(path)) {
                if (in == null) {
                    throw new IllegalStateException("missing " + path);
                }
                PoseLibrary.register(id, in);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        NeoForge.EVENT_BUS.register(MedicalPoses.class);
        AhfHooks.addPoseSet(e -> {
            Active a = of(e);
            return a == null ? null : a.set();
        });
        AhfHooks.addHandTargets(MedicalPoses::hands);
    }

    public static Kind kind(TreatmentAction action, String itemId) {
        if (action == TreatmentAction.RESUSCITATE) {
            return Kind.COMPRESS;
        }
        ResourceLocation id = Ids.tryParse(itemId);
        return switch (id == null ? "" : id.getPath()) {
            case "bandage" -> Kind.WRAP;
            case "tourniquet" -> Kind.TWIST;
            case "splint" -> Kind.PRESS;
            case "burn_ointment" -> Kind.RUB;
            case "blood_bag" -> Kind.TRANSFUSE;
            case "painkillers" -> Kind.SWALLOW;
            case "medkit" -> Kind.KIT;
            case "antirad_shot", "combat_stimulant_i", "morphine_syringe", "naloxone_syringe", "local_anesthetic" ->
                    Kind.INJECT;
            default -> Kind.DAB;
        };
    }

    public static boolean low(@Nullable LivingEntity patient) {
        return patient instanceof Player p && AhfStance.posture(p) == Posture.DOWNED
                || patient != null && patient.getBbHeight() < 1.0F;
    }

    public static void server(ServerPlayer p, @Nullable Active a) {
        if (a == null) {
            SERVER.remove(p);
        } else {
            SERVER.put(p, a);
        }
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        SERVER.remove(event.getEntity());
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        SERVER.remove(event.getOriginal());
    }

    public static void client(int entityId, @Nullable Active a) {
        if (a == null) {
            CLIENT.remove(entityId);
        } else {
            CLIENT.put(entityId, a);
        }
    }

    public static void clearClient() {
        CLIENT.clear();
    }

    @Nullable
    public static Active of(LivingEntity e) {
        if (!(e instanceof Player p)) {
            return null;
        }
        return p.level().isClientSide() ? CLIENT.get(p.getId()) : SERVER.get(p);
    }

    public static boolean rightHanded(Player p) {
        return p.getMainArm() == HumanoidArm.RIGHT;
    }

    private static int hands(LivingEntity e, AhfHooks.HandFrame frame, long tick, Vector3f right, Vector3f left) {
        Active a = of(e);
        if (a == null) {
            return 0;
        }
        Vector3f patient = null;
        if (!a.self()) {
            Vec3 at = TreatmentReach.patientPoint(e.level(), a, 1.0F);
            if (at == null) {
                return 0;
            }
            patient = frame.toModel(at.subtract(e.position()).toVector3f()).div(MODEL_SCALE);
            patient.y += MODEL_FEET - (a.low() ? KNEEL_DROP / MODEL_SCALE : 0.0F);
        }
        TreatmentReach reach = new TreatmentReach();
        int mask = reach.solve(a, rightHanded((Player) e), tick - a.start(),
                frame.upper(new Matrix4f()), patient);
        right.set(reach.right);
        left.set(reach.left);
        return mask;
    }
}
