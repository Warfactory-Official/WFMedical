package com.wf.wfmedical.body;

import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.substance.SubstanceContent;
import com.wf.wfmedical.treatment.TreatmentContent;
import java.util.stream.Stream;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.data.PackOutput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.neoforge.client.model.generators.ItemModelProvider;
import net.neoforged.neoforge.client.model.generators.ModelFile;
import net.neoforged.neoforge.common.data.ExistingFileHelper;
import net.neoforged.neoforge.data.event.GatherDataEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.DeferredHolder;

@EventBusSubscriber(modid = WFMedical.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class DataGenerators {

    private DataGenerators() {
    }

    @SubscribeEvent
    public static void gatherData(GatherDataEvent event) {
        event.getGenerator().addProvider(event.includeClient(),
                new MedicalItemModels(event.getGenerator().getPackOutput(), event.getExistingFileHelper()));
    }

    private static final class MedicalItemModels extends ItemModelProvider {

        MedicalItemModels(PackOutput output, ExistingFileHelper existingFileHelper) {
            super(output, WFMedical.MOD_ID, existingFileHelper);
        }

        @Override
        protected void registerModels() {
            for (DeferredHolder<Item, ? extends Item> item : Stream.concat(
                    TreatmentContent.ITEMS.stream(), SubstanceContent.ITEMS.stream()).toList()) {
                String name = item.getId().getPath();
                switch (name) {
                    case "medkit" -> glbItem(name, 32, -38, 0);
                    case "tourniquet" -> glbItem(name, 18, -48, 0);
                    case "morphine_syringe", "naloxone_syringe", "local_anesthetic", "combat_stimulant_i",
                         "antirad_shot", "splint" -> glbItem(name, 0, 0, -45);
                    default -> glbItem(name, 12, -24, 0);
                }
            }
        }

        /** Model front = +Z; rotation = GUI / item frame, degrees. */
        private void glbItem(String name, float x, float y, float z) {
            getBuilder(name)
                    .parent(new ModelFile.UncheckedModelFile("builtin/entity"))
                    .guiLight(BlockModel.GuiLight.SIDE)
                    .texture("particle", modLoc("item/" + name))
                    .transforms()
                    .transform(ItemDisplayContext.GUI).rotation(x, y, z).end()
                    .transform(ItemDisplayContext.FIXED).rotation(x, y + 180, z).end()
                    .transform(ItemDisplayContext.GROUND).translation(0, 3, 0).scale(0.45F).end()
                    .transform(ItemDisplayContext.THIRD_PERSON_RIGHT_HAND).rotation(90, 180, 0).translation(0, 1, 1).end()
                    .transform(ItemDisplayContext.THIRD_PERSON_LEFT_HAND).rotation(90, 180, 0).translation(0, 1, 1).end()
                    .transform(ItemDisplayContext.FIRST_PERSON_RIGHT_HAND).rotation(0, -20, 0).translation(0, 3, 0).end()
                    .transform(ItemDisplayContext.FIRST_PERSON_LEFT_HAND).rotation(0, 20, 0).translation(0, 3, 0).end()
                    .end();
        }
    }
}
