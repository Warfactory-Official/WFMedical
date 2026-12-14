package com.wf.wfmedical.body;

import com.wf.wfmedical.WFMedical;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageType;
import com.wf.wflib.platform.ids.Ids;

public class DamageTypes {
    public static final ResourceKey<DamageType> BLEEDING_OUT = ResourceKey.create(
        Registries.DAMAGE_TYPE,
        Ids.of(WFMedical.MOD_ID, "bleeding_out")
    );

    public static final ResourceKey<DamageType> GIVING_UP = ResourceKey.create(
        Registries.DAMAGE_TYPE,
        Ids.of(WFMedical.MOD_ID, "giving_up")
    );

    public static final ResourceKey<DamageType> ASPHYXIATION = ResourceKey.create(
        Registries.DAMAGE_TYPE,
        Ids.of(WFMedical.MOD_ID, "asphyxiation")
    );

    public static final ResourceKey<DamageType> OVERDOSE = ResourceKey.create(
        Registries.DAMAGE_TYPE,
        Ids.of(WFMedical.MOD_ID, "overdose")
    );
}
