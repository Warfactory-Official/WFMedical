package com.wf.wfmedical.treatment.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.gemrender.asset.GemRenderModels;
import com.wf.gemrender.asset.ModelCache;
import com.wf.gemrender.direct.DirectPass;
import com.wf.gemrender.direct.DirectRenderer;
import com.wf.gemrender.direct.DrawLook;
import com.wf.gemrender.direct.GemRenderItemRenderer;
import com.wf.gemrender.direct.ItemAppearance;
import com.wf.gemrender.direct.TextureSlots;
import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.texture.VariantUv;
import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.treatment.MedicalItem;
import com.wf.wflib.platform.ids.Ids;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.HashMap;
import java.util.Map;

/** {@code models/treatment/<item>.glb} (tools/treatment/models.py, metres) in every item context. */
final class MedicalItemRenderer implements ItemAppearance {

    /** Held size over real size. */
    private static final float HELD = 1.25F;

    private static final MedicalItemRenderer ITEMS = new MedicalItemRenderer();
    private static GemRenderItemRenderer instance;

    private final Map<Item, ModelCache.Handle<GemRenderGltfModel>> models = new HashMap<>();
    private final Vector4f sphere = new Vector4f();

    private MedicalItemRenderer() {
    }

    static GemRenderItemRenderer get() {
        if (instance == null) {
            instance = new GemRenderItemRenderer(ITEMS);
        }
        return instance;
    }

    /** {@code at}: hand frame, +y away from the treated spot. */
    static void held(ItemStack stack, Matrix4f at, int light, DirectPass pass) {
        GemRenderGltfModel model = stack.getItem() instanceof MedicalItem ? ITEMS.model(stack, ItemDisplayContext.NONE) : null;
        if (model != null) {
            model.bounds().evaluate(model.restPalette(), ITEMS.sphere);
            DirectRenderer.submit(model, null, 0.0F, at.scale(HELD).translate(-ITEMS.sphere.x, -ITEMS.sphere.y, -ITEMS.sphere.z),
                    light, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF, pass, VariantUv.NONE, TextureSlots.NONE, DrawLook.BODY);
        }
    }

    @Nullable
    @Override
    public GemRenderGltfModel model(ItemStack stack, ItemDisplayContext context) {
        return models.computeIfAbsent(stack.getItem(), item -> GemRenderModels.handle(Ids.of(WFMedical.MOD_ID,
                "models/treatment/" + BuiltInRegistries.ITEM.getKey(item).getPath() + ".glb"))).get();
    }

    @Override
    public void transform(ItemStack stack, ItemDisplayContext context, PoseStack pose) {
        GemRenderGltfModel model = model(stack, context);
        model.bounds().evaluate(model.restPalette(), sphere);
        float s = switch (context) {
            case GUI, FIXED, GROUND -> 0.5F / sphere.w;
            default -> HELD;
        };
        pose.scale(s, s, s);
        pose.translate(-sphere.x, -sphere.y, -sphere.z);
    }
}
