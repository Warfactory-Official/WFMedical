package com.wf.wfmedical.treatment.client;

import com.wf.wfmedical.body.trauma.TreatmentAction;
import com.wf.wfmedical.treatment.network.ActiveTreatmentPacket;
import com.wf.wflib.view.api.HandClip;
import com.wf.wflib.view.api.HandClipView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/** First person during a treatment: hand clips (wflib {@link HandClipView}) stretched over the treatment. */
public final class TreatmentHands {
    private static final Map<TreatmentHandKind, HandClip> CLIPS = new EnumMap<>(TreatmentHandKind.class);
    private static final Map<ResourceLocation, HandClipView.Prop[]> PROPS = new HashMap<>();
    private static final HandClipView.Prop[] NONE = {};

    private TreatmentHands() {
    }

    @Nullable
    private static TreatmentHandKind kind(LocalPlayer p) {
        if (!ClientTreatmentCache.hasActiveTreatment()) {
            return null;
        }
        return ClientTreatmentCache.activeTreatment().action() == TreatmentAction.RESUSCITATE
                ? TreatmentHandKind.RESUSCITATE : TreatmentHandKind.of(item(p));
    }

    private static ResourceLocation item(LocalPlayer p) {
        return BuiltInRegistries.ITEM.getKey(p.getMainHandItem().getItem());
    }

    private static HandClipView.Prop[] props(TreatmentHandKind kind, ResourceLocation item) {
        if (kind == TreatmentHandKind.RESUSCITATE) {
            return NONE;
        }
        return PROPS.computeIfAbsent(item, id -> {
            HandClipView.Prop model = new HandClipView.Prop(TreatmentHandKind.model(id.getPath()));
            return kind == TreatmentHandKind.BANDAGE
                    ? new HandClipView.Prop[]{model, new HandClipView.Prop(TreatmentHandKind.model("bandage_wrap"))}
                    : new HandClipView.Prop[]{model};
        });
    }

    private static HandClip clip(TreatmentHandKind kind) {
        return CLIPS.computeIfAbsent(kind,
                k -> HandClip.load(Minecraft.getInstance().getResourceManager(), k.clip));
    }

    /** Clip seconds: treatment progress x clip length, so the clip ends with the treatment. */
    private static float seconds(LocalPlayer p, HandClip clip, float partial) {
        ActiveTreatmentPacket a = ClientTreatmentCache.activeTreatment();
        float elapsed = p.level().getGameTime() - a.startGameTime() + partial;
        return Math.clamp(elapsed / Math.max(1, a.totalTicks()), 0.0f, 1.0f) * clip.duration;
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        TreatmentHandKind kind = player == null || mc.getCameraEntity() != player ? null : kind(player);
        if (kind == null) {
            return;
        }
        HandClip clip = clip(kind);
        HandClipView.render(event, player, clip, seconds(player, clip, event.getPartialTick()),
                props(kind, item(player)));
    }

    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        TreatmentHandKind kind = player == null || !mc.options.getCameraType().isFirstPerson() ? null : kind(player);
        if (kind != null) {
            HandClip clip = clip(kind);
            HandClipView.camera(event, clip, seconds(player, clip, (float) event.getPartialTick()));
        }
    }
}
