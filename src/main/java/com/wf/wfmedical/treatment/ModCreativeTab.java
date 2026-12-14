package com.wf.wfmedical.treatment;

import com.wf.wfmedical.WFMedical;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import com.wf.wflib.platform.ids.Ids;

public final class ModCreativeTab {

    public static final ResourceKey<CreativeModeTab> MEDICAL = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
            Ids.of(WFMedical.MOD_ID, "medical"));

    private ModCreativeTab() {
    }

    static void register(IEventBus modBus) {
        DeferredRegister<CreativeModeTab> tabs = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, WFMedical.MOD_ID);
        tabs.register(MEDICAL.location().getPath(), () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup." + WFMedical.MOD_ID + ".medical"))
                .icon(() -> new ItemStack(TreatmentContent.MEDKIT.get()))
                .displayItems((params, output) -> TreatmentContent.ITEMS.forEach(item -> output.accept(item.get())))
                .build());
        tabs.register(modBus);
    }
}
