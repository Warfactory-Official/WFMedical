package com.wf.wfmedical.persistence;

import com.wf.ahf.hook.AhfHooks;
import com.wf.wfmedical.MedicalSystem;
import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.BodyHooks;
import com.wf.wfmedical.body.MedicalConfig;
import com.wf.wflib.armor.api.ArmorResolution;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Set;

/** Open Persistence logout bodies carry the profile; no-op without that mod. */
public final class PersistenceSystem implements MedicalSystem {

    @Override
    public String id() {
        return "persistence";
    }

    @Override
    public Set<String> requires() {
        return Set.of("body", "damage");
    }

    @Override
    public void register(IEventBus modBus, ModContainer container) {
        if (!OpenPersistenceCompat.isLoaded()) {
            return;
        }
        BodyHooks.PERSISTENT_BODY.set(WFMedical.MOD_ID,
                e -> MedicalConfig.openPersistenceCompat() && OpenPersistenceCompat.isPersistentBody(e));
        ArmorResolution.BODY_CLAIMS.register(ResourceLocation.fromNamespaceAndPath(WFMedical.MOD_ID, "persistent_body"), 0,
                e -> BodyHooks.PERSISTENT_BODY.get().test(e));
        NeoForge.EVENT_BUS.register(PersistenceEvents.class);
        modBus.addListener(FMLCommonSetupEvent.class, event ->
                AhfHooks.addEnvelopeTarget(BodyHooks.PERSISTENT_BODY.get()));
    }
}
