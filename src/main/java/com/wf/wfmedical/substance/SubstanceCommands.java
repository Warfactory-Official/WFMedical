package com.wf.wfmedical.substance;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.wf.wfmedical.substance.SubstanceSetup.DrugMode;
import com.wf.wfmedical.WFMedical;
import com.wf.wflib.core.api.command.CommandTargets;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;
import static com.wf.wfmedical.body.MedicalCommands.*;

/** {@code /wfmedical} drug, substance. */
public final class SubstanceCommands {

    private SubstanceCommands() {
    }

    static void register() {
        ROOT.contribute(ResourceLocation.fromNamespaceAndPath(WFMedical.MOD_ID, "substance"), -200, root -> {
            root.then(Commands.literal("drug")
                    .then(Commands.literal("set")
                            .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                                    .then(Commands.argument("load", FloatArgumentType.floatArg(0.0F))
                                            .executes(ctx -> cmdDrug(ctx.getSource(), CommandTargets.players(ctx),
                                                    FloatArgumentType.getFloat(ctx, "load"), DrugMode.SET)))))
                    .then(Commands.literal("add")
                            .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                                    .then(Commands.argument("load", FloatArgumentType.floatArg())
                                            .executes(ctx -> cmdDrug(ctx.getSource(), CommandTargets.players(ctx),
                                                    FloatArgumentType.getFloat(ctx, "load"), DrugMode.ADD)))))
                    .then(Commands.literal("clear")
                            .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                                    .executes(ctx -> cmdDrug(ctx.getSource(), CommandTargets.players(ctx), 0.0F, DrugMode.CLEAR)))));
            root.then(Commands.literal("substance")
                    .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                            .then(Commands.argument("substanceId", StringArgumentType.word())
                                    .suggests(SUBSTANCE_SUGGESTIONS)
                                    .executes(ctx -> cmdSubstance(ctx.getSource(), CommandTargets.players(ctx),
                                            StringArgumentType.getString(ctx, "substanceId"))))));
        });
    }

    private static final SuggestionProvider<CommandSourceStack> SUBSTANCE_SUGGESTIONS =
            (ctx, b) -> SharedSuggestionProvider.suggest(
                    Substances.SUBSTANCES.values().stream().map(Substance::id), b);

    private static int cmdDrug(CommandSourceStack src, Collection<ServerPlayer> targets, float load, DrugMode mode) {
        int n = forEach(src, targets, (s, p, data, profile) -> {
            SubstanceSetup.drug(p, profile, load, mode);
            return true;
        });
        ROOT.success(src, "Drug load " + mode.name().toLowerCase()
                + " -> applied for " + n + " player(s).");
        return n;
    }

    private static int cmdSubstance(CommandSourceStack src, Collection<ServerPlayer> targets, String substanceId) {
        Substance substance = resolveSubstance(substanceId);
        if (substance == null) {
            ROOT.failure(src, "Unknown substance id: " + substanceId);
            return 0;
        }
        int n = forEach(src, targets, (s, p, data, profile) -> {
            return SubstanceSetup.inject(p, substance);
        });
        ROOT.success(src, "Injected '" + substance.id() + "' into "
                + n + " player(s).");
        return n;
    }

    private static Substance resolveSubstance(String key) {
        Substance byItem = Substances.get(key);
        if (byItem != null) {
            return byItem;
        }
        for (Substance sub : Substances.SUBSTANCES.values()) {
            if (sub.id().equalsIgnoreCase(key) || sub.itemId().equalsIgnoreCase(key)) {
                return sub;
            }
        }
        return null;
    }
}
