package com.wf.wfmedical.body.client;

import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.BodyHooks;
import com.wf.wfmedical.body.DerivedStats;
import com.wf.wflib.corpse.api.client.OwnSight;
import com.wf.wflib.ui.api.UiHud;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import com.wf.wflib.platform.ids.Ids;

/** Client half of {@code body}. */
public final class BodyClient {

    private BodyClient() {
    }

    public static void register(IEventBus modBus) {
        BodyHooks.CLIENT.set(WFMedical.MOD_ID, new BodyHooks.ClientView() {
            @Override
            public DerivedStats localStats() {
                return ClientMedicalCache.stats();
            }

            @Override
            public boolean isDowned(int entityId) {
                return ClientDownedTracker.isDowned(entityId);
            }
        });
        NeoForge.EVENT_BUS.register(BodyClientEvents.class);
        OwnSight.downed(() -> ClientMedicalCache.passedOut() && MedicalDebug.screenEffectsEnabled()
                ? ClientMedicalCache.deathProgress() : OwnSight.AWAKE);
        OwnSight.overlay(PainVignetteOverlay.INSTANCE);
        OwnSight.overlay(GiveUpOverlay.INSTANCE);
        NeoForge.EVENT_BUS.register(DamageOutlineOverlay.class);
        modBus.addListener(RegisterKeyMappingsEvent.class, BodyKeys::register);
        modBus.addListener(FMLClientSetupEvent.class, event -> event.enqueueWork(HealthBarOverlay::registerSignals));
        modBus.addListener(RegisterGuiLayersEvent.class, event -> {
            UiHud.layer(event, Ids.of(WFMedical.MOD_ID, "health"), UiHud.Position.ABOVE,
                    VanillaGuiLayers.PLAYER_HEALTH, HealthBarOverlay.INSTANCE);
            event.registerAboveAll(Ids.of(WFMedical.MOD_ID, "damage_outline"),
                    DamageOutlineOverlay.INSTANCE);
            event.registerAboveAll(PainVignetteOverlay.OVERLAY_ID, PainVignetteOverlay.INSTANCE);
        });
    }
}
