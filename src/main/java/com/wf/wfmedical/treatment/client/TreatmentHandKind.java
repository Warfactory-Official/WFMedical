package com.wf.wfmedical.treatment.client;

import com.wf.wfmedical.WFMedical;
import com.wf.wflib.platform.ids.Ids;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/** First-person treatment clip: {@code assets/wfmedical/treatment/<name>.json} (tools/treatment/clips.py). */
public enum TreatmentHandKind {
    BANDAGE,
    TOURNIQUET,
    SPLINT,
    SUTURE_KIT,
    BLOOD_BAG,
    BURN_OINTMENT,
    HEMOSTATIC,
    PAINKILLERS,
    MEDKIT,
    SYRINGE,
    INJECTOR,
    RESUSCITATE;

    public final ResourceLocation clip =
            Ids.of(WFMedical.MOD_ID, "treatment/" + name().toLowerCase(Locale.ROOT) + ".json");

    public static ResourceLocation model(String name) {
        return Ids.of(WFMedical.MOD_ID, "models/treatment/" + name + ".glb");
    }

    /** Null => vanilla hands. */
    @Nullable
    public static TreatmentHandKind of(ResourceLocation item) {
        if (!item.getNamespace().equals(WFMedical.MOD_ID)) {
            return null;
        }
        return switch (item.getPath()) {
            case "bandage" -> BANDAGE;
            case "tourniquet" -> TOURNIQUET;
            case "splint" -> SPLINT;
            case "suture_kit" -> SUTURE_KIT;
            case "blood_bag" -> BLOOD_BAG;
            case "burn_ointment" -> BURN_OINTMENT;
            case "hemostatic" -> HEMOSTATIC;
            case "painkillers" -> PAINKILLERS;
            case "medkit" -> MEDKIT;
            case "antirad_shot", "combat_stimulant_i" -> INJECTOR;
            case "morphine_syringe", "naloxone_syringe", "local_anesthetic" -> SYRINGE;
            default -> null;
        };
    }
}
