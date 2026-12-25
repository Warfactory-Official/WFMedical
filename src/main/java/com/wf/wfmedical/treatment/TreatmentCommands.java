package com.wf.wfmedical.treatment;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.limb.LimbType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import java.util.*;
import com.wf.wfmedical.body.BodyHooks;
import com.wf.wflib.platform.ids.Ids;
import static com.wf.wfmedical.body.MedicalCommands.*;

/** {@code /wfmedical} treat. */
public final class TreatmentCommands {

    private TreatmentCommands() {
    }

    static void register() {
        BodyHooks.SUBCOMMANDS.register(Ids.of(WFMedical.MOD_ID, "treatment"), -300, root -> {
            root.then(Commands.literal("treat")
                    .then(Commands.argument("targets", EntityArgument.players())
                            .then(Commands.argument("item", ResourceLocationArgument.id())
                                    .then(Commands.argument("limb", StringArgumentType.word())
                                            .suggests(LIMB_SUGGESTIONS)
                                            .executes(ctx -> cmdTreat(ctx.getSource(), players(ctx),
                                                    ResourceLocationArgument.getId(ctx, "item"),
                                                    StringArgumentType.getString(ctx, "limb"), null))
                                            .then(Commands.argument("patient", EntityArgument.entity())
                                                    .executes(ctx -> cmdTreat(ctx.getSource(), players(ctx),
                                                            ResourceLocationArgument.getId(ctx, "item"),
                                                            StringArgumentType.getString(ctx, "limb"),
                                                            EntityArgument.getEntity(ctx, "patient"))))))));
        });
    }

    /**
     * Treatment with {@code item} from each target's hotbar, as the item-use flow starts it; {@code patient} null =>
     * self; item {@code wfmedical:resuscitate} => resuscitation.
     */
    private static int cmdTreat(CommandSourceStack src, Collection<ServerPlayer> targets, ResourceLocation item,
                                String limbName, @Nullable Entity patient) {
        LimbType limb = parseLimb(src, limbName);
        if (limb == null) {
            return 0;
        }
        int n = 0;
        for (ServerPlayer p : targets) {
            int id = patient == null ? -1 : patient.getId();
            if (item.toString().equals(MedicalActionService.RESUSCITATE_ID) ? MedicalActionService.startResuscitation(p, id)
                    : MedicalActionService.start(p, item, limb, id)) {
                n++;
            }
        }
        int started = n;
        src.sendSuccess(() -> Component.literal("[wfmedical] Treatment started on " + started + " player(s)."), true);
        return n;
    }
}
