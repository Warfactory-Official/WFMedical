package com.wf.wfmedical.treatment;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wflib.core.api.command.CommandTargets;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;
import static com.wf.wfmedical.body.MedicalCommands.*;

/** {@code /wfmedical} treat. */
public final class TreatmentCommands {

    private TreatmentCommands() {
    }

    static void register() {
        ROOT.contribute(ResourceLocation.fromNamespaceAndPath(WFMedical.MOD_ID, "treatment"), -300, root -> {
            root.then(Commands.literal("treat")
                    .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                            .then(Commands.argument("item", ResourceLocationArgument.id())
                                    .then(Commands.argument("limb", StringArgumentType.word())
                                            .suggests(LIMB_SUGGESTIONS)
                                            .executes(ctx -> cmdTreat(ctx.getSource(), CommandTargets.players(ctx),
                                                    ResourceLocationArgument.getId(ctx, "item"),
                                                    StringArgumentType.getString(ctx, "limb")))))));
        });
    }

    /** Self-treatment with {@code item} from each target's hotbar, as the item-use flow starts it. */
    private static int cmdTreat(CommandSourceStack src, Collection<ServerPlayer> targets, ResourceLocation item,
                                String limbName) {
        LimbType limb = parseLimb(src, limbName);
        if (limb == null) {
            return 0;
        }
        int n = 0;
        for (ServerPlayer p : targets) {
            if (MedicalActionService.start(p, item, limb, -1)) {
                n++;
            }
        }
        int started = n;
        ROOT.success(src, "Treatment started on " + started + " player(s).");
        return n;
    }
}
