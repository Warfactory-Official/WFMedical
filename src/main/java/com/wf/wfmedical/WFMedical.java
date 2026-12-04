package com.wf.wfmedical;

import com.mojang.logging.LogUtils;
import com.wf.wfmedical.body.BodySystem;
import com.wf.wfmedical.damage.DamageSystem;
import com.wf.wfmedical.damage.gametest.WfLibRounds;
import com.wf.wfmedical.fx.FxSystem;
import com.wf.wfmedical.persistence.PersistenceSystem;
import com.wf.wfmedical.ragdoll.RagdollSystem;
import com.wf.wfmedical.stress.StressSystem;
import com.wf.wfmedical.substance.SubstanceSystem;
import com.wf.wfmedical.treatment.TreatmentSystem;
import com.wf.wflib.core.api.WFSystems;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

import java.util.List;

@Mod(WFMedical.MOD_ID)
public final class WFMedical {

    public static final String MOD_ID = "wfmedical";
    public static final Logger LOGGER = LogUtils.getLogger();
    /** Registration order: body before damage before persistence keeps same-priority hurt listeners in order. */
    public static final List<MedicalSystem> SYSTEMS = List.of(
            new BodySystem(),
            new DamageSystem(),
            new TreatmentSystem(),
            new SubstanceSystem(),
            new StressSystem(),
            new FxSystem(),
            new PersistenceSystem(),
            new RagdollSystem());

    public WFMedical(IEventBus modBus, ModContainer modContainer) {
        WfLibRounds.request();
        WFSystems.define(MOD_ID, modBus, modContainer, SYSTEMS);
    }
}
