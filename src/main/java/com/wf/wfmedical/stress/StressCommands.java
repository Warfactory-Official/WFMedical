package com.wf.wfmedical.stress;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.wf.wfmedical.WFMedical;
import com.wf.wflib.core.api.command.CommandTargets;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;
import static com.wf.wfmedical.body.MedicalCommands.*;

/** {@code /wfmedical} suppression, stress. */
public final class StressCommands {

    private StressCommands() {
    }

    static void register() {
        ROOT.contribute(ResourceLocation.fromNamespaceAndPath(WFMedical.MOD_ID, "stress"), -100, root -> {
            root.then(Commands.literal("suppression")
                    .then(Commands.literal("set")
                            .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                                    .then(Commands.argument("value", FloatArgumentType.floatArg(0.0F, 1.0F))
                                            .executes(ctx -> cmdSuppression(ctx.getSource(), CommandTargets.players(ctx),
                                                    FloatArgumentType.getFloat(ctx, "value"))))))
                    .then(Commands.literal("clear")
                            .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                                    .executes(ctx -> cmdSuppression(ctx.getSource(), CommandTargets.players(ctx), 0.0F)))));
            root.then(Commands.literal("stress")
                    .then(Commands.literal("set")
                            .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                                    .then(Commands.argument("value", FloatArgumentType.floatArg(0.0F, 1.0F))
                                            .executes(ctx -> cmdStress(ctx.getSource(), CommandTargets.players(ctx),
                                                    FloatArgumentType.getFloat(ctx, "value"), false)))))
                    .then(Commands.literal("add")
                            .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                                    .then(Commands.argument("value", FloatArgumentType.floatArg(-1.0F, 1.0F))
                                            .executes(ctx -> cmdStress(ctx.getSource(), CommandTargets.players(ctx),
                                                    FloatArgumentType.getFloat(ctx, "value"), true))))));
        });
    }

    private static int cmdSuppression(CommandSourceStack src, Collection<ServerPlayer> targets, float value) {
        int n = forEach(src, targets, (s, p, data, profile) -> {
            StressSetup.suppression(p, profile, value);
            return true;
        });
        ROOT.success(src, "Set pain suppression to " + fmt(value)
                + " for " + n + " player(s).");
        return n;
    }

    private static int cmdStress(CommandSourceStack src, Collection<ServerPlayer> targets, float value, boolean add) {
        int n = forEach(src, targets, (s, p, data, profile) -> {
            StressSetup.stress(p, profile, value, add);
            return true;
        });
        ROOT.success(src, (add ? "Added " : "Set stress to ") + fmt(value)
                + " for " + n + " player(s).");
        return n;
    }
}
