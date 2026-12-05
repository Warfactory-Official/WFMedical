package com.wf.wfmedical.body;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.attachment.IMedicalData;
import com.wf.wfmedical.body.attachment.MedicalAttachments;
import com.wf.wfmedical.body.limb.Limb;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.trauma.Trauma;
import com.wf.wfmedical.body.trauma.TraumaCategory;
import com.wf.wfmedical.body.trauma.TraumaTypes;
import com.wf.wfmedical.body.trauma.TraumaType;
import java.util.Locale;
import com.wf.wflib.core.api.command.CommandGates;
import com.wf.wflib.core.api.command.CommandRoot;
import com.wf.wflib.core.api.command.CommandTargets;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import java.util.*;

/** {@code /wfmedical} (alias {@code /wfmed}): {@link #ROOT}, body subcommands, shared helpers. */
public final class MedicalCommands {

    public static final SuggestionProvider<CommandSourceStack> LIMB_SUGGESTIONS =
            (ctx, b) -> SharedSuggestionProvider.suggest(Arrays.stream(LimbType.VALUES).map(Enum::name), b);

    private static final SuggestionProvider<CommandSourceStack> TRAUMA_SUGGESTIONS =
            (ctx, b) -> SharedSuggestionProvider.suggest(
                    TraumaTypes.LIVE.all().stream().map(TraumaType::getId), b);

    private static final SuggestionProvider<CommandSourceStack> STATE_SUGGESTIONS =
            (ctx, b) -> SharedSuggestionProvider.suggest(Arrays.stream(HealthState.values()).map(Enum::name), b);

    public static final CommandRoot ROOT = CommandRoot.create("wfmedical", CommandGates.OPS, "wfmed");

    private MedicalCommands() {
    }

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        ROOT.register(dispatcher);
    }

    static void registerOwn() {
        ROOT.contribute(ResourceLocation.fromNamespaceAndPath(WFMedical.MOD_ID, "body"), 0, root -> {
            root.then(Commands.literal("query")
                    .executes(ctx -> cmdQuery(ctx.getSource(), CommandTargets.self(ctx)))
                    .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                            .executes(ctx -> cmdQuery(ctx.getSource(), CommandTargets.players(ctx)))));
            root.then(Commands.literal("heal")
                    .executes(ctx -> cmdHeal(ctx.getSource(), CommandTargets.self(ctx)))
                    .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                            .executes(ctx -> cmdHeal(ctx.getSource(), CommandTargets.players(ctx)))));
            root.then(Commands.literal("reset")
                    .executes(ctx -> cmdReset(ctx.getSource(), CommandTargets.self(ctx)))
                    .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                            .executes(ctx -> cmdReset(ctx.getSource(), CommandTargets.players(ctx)))));
            root.then(Commands.literal("kill")
                    .executes(ctx -> cmdKill(ctx.getSource(), CommandTargets.self(ctx)))
                    .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                            .executes(ctx -> cmdKill(ctx.getSource(), CommandTargets.players(ctx)))));
            root.then(Commands.literal("revive")
                    .executes(ctx -> cmdRevive(ctx.getSource(), CommandTargets.self(ctx)))
                    .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                            .executes(ctx -> cmdRevive(ctx.getSource(), CommandTargets.players(ctx)))));
            root.then(Commands.literal("trauma")
                    .then(Commands.literal("add")
                            .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                                    .then(Commands.argument("limb", StringArgumentType.word())
                                            .suggests(LIMB_SUGGESTIONS)
                                            .then(Commands.argument("traumaId", StringArgumentType.word())
                                                    .suggests(TRAUMA_SUGGESTIONS)
                                                    .executes(ctx -> cmdTraumaAdd(ctx.getSource(), CommandTargets.players(ctx),
                                                            StringArgumentType.getString(ctx, "limb"),
                                                            StringArgumentType.getString(ctx, "traumaId"),
                                                            Float.NaN))
                                                    .then(Commands.argument("severity", FloatArgumentType.floatArg(0.0F))
                                                            .executes(ctx -> cmdTraumaAdd(ctx.getSource(), CommandTargets.players(ctx),
                                                                    StringArgumentType.getString(ctx, "limb"),
                                                                    StringArgumentType.getString(ctx, "traumaId"),
                                                                    FloatArgumentType.getFloat(ctx, "severity"))))))))
                    .then(Commands.literal("remove")
                            .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                                    .then(Commands.argument("limb", StringArgumentType.word())
                                            .suggests(LIMB_SUGGESTIONS)
                                            .then(Commands.argument("traumaId", StringArgumentType.word())
                                                    .suggests(TRAUMA_SUGGESTIONS)
                                                    .executes(ctx -> cmdTraumaRemove(ctx.getSource(), CommandTargets.players(ctx),
                                                            StringArgumentType.getString(ctx, "limb"),
                                                            StringArgumentType.getString(ctx, "traumaId")))))))
                    .then(Commands.literal("clear")
                            .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                                    .executes(ctx -> cmdTraumaClear(ctx.getSource(), CommandTargets.players(ctx), null))
                                    .then(Commands.argument("limb", StringArgumentType.word())
                                            .suggests(LIMB_SUGGESTIONS)
                                            .executes(ctx -> cmdTraumaClear(ctx.getSource(), CommandTargets.players(ctx),
                                                    StringArgumentType.getString(ctx, "limb")))))));
            root.then(Commands.literal("blood")
                    .then(Commands.literal("set")
                            .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                                    .then(Commands.argument("ml", DoubleArgumentType.doubleArg(0.0D))
                                            .executes(ctx -> cmdBlood(ctx.getSource(), CommandTargets.players(ctx),
                                                    DoubleArgumentType.getDouble(ctx, "ml"), false)))))
                    .then(Commands.literal("add")
                            .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                                    .then(Commands.argument("ml", DoubleArgumentType.doubleArg())
                                            .executes(ctx -> cmdBlood(ctx.getSource(), CommandTargets.players(ctx),
                                                    DoubleArgumentType.getDouble(ctx, "ml"), true))))));
            root.then(Commands.literal("unconscious")
                    .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                            .executes(ctx -> cmdUnconscious(ctx.getSource(), CommandTargets.players(ctx), -1))
                            .then(Commands.argument("ticks", IntegerArgumentType.integer(1))
                                    .executes(ctx -> cmdUnconscious(ctx.getSource(), CommandTargets.players(ctx),
                                            IntegerArgumentType.getInteger(ctx, "ticks"))))));
            root.then(Commands.literal("asphyxia")
                    .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                            .executes(ctx -> cmdAsphyxia(ctx.getSource(), CommandTargets.players(ctx)))));
            root.then(Commands.literal("state")
                    .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                            .then(Commands.argument("state", StringArgumentType.word())
                                    .suggests(STATE_SUGGESTIONS)
                                    .executes(ctx -> cmdState(ctx.getSource(), CommandTargets.players(ctx),
                                            StringArgumentType.getString(ctx, "state"))))));
            root.then(Commands.literal("fracture")
                    .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                            .then(Commands.argument("limb", StringArgumentType.word())
                                    .suggests(LIMB_SUGGESTIONS)
                                    .executes(ctx -> cmdFracture(ctx.getSource(), CommandTargets.players(ctx),
                                            StringArgumentType.getString(ctx, "limb"))))));
            root.then(Commands.literal("bleed")
                    .then(Commands.argument(CommandTargets.ARG, EntityArgument.players())
                            .then(Commands.argument("limb", StringArgumentType.word())
                                    .suggests(LIMB_SUGGESTIONS)
                                    .executes(ctx -> cmdBleed(ctx.getSource(), CommandTargets.players(ctx),
                                            StringArgumentType.getString(ctx, "limb"), Float.NaN))
                                    .then(Commands.argument("severity", FloatArgumentType.floatArg(0.0F))
                                            .executes(ctx -> cmdBleed(ctx.getSource(), CommandTargets.players(ctx),
                                                    StringArgumentType.getString(ctx, "limb"),
                                                    FloatArgumentType.getFloat(ctx, "severity")))))));
        });
    }

    private static int cmdQuery(CommandSourceStack src, Collection<ServerPlayer> targets) {
        int count = 0;
        for (ServerPlayer p : targets) {
            IMedicalData data = MedicalAttachments.get(p);
            if (data == null) {
                warnNoCap(src, p);
                continue;
            }
            MedicalProfile profile = data.getProfile();
            DerivedStats stats = profile.recompute(MedicalConfig.toPhysiologyParams());
            String dump = buildDump(p, profile, stats);
            src.sendSuccess(() -> Component.literal(dump), false);
            count++;
        }
        return count;
    }

    private static int cmdHeal(CommandSourceStack src, Collection<ServerPlayer> targets) {
        int n = forEach(src, targets, (s, p, data, profile) -> {
            MedicalSetup.heal(p, profile);
            return true;
        });
        ROOT.success(src, "Fully healed " + n + " player(s).");
        return n;
    }

    private static int cmdReset(CommandSourceStack src, Collection<ServerPlayer> targets) {
        int n = forEach(src, targets, (s, p, data, profile) -> {
            MedicalSetup.reset(p, data);
            return true;
        });
        ROOT.success(src, "Reset " + n + " player(s) to a pristine profile.");
        return n;
    }

    private static int cmdKill(CommandSourceStack src, Collection<ServerPlayer> targets) {
        int n = forEach(src, targets, (s, p, data, profile) -> {
            MedicalSetup.kill(p, data);
            return true;
        });
        ROOT.success(src, "Killed " + n + " player(s).");
        return n;
    }

    private static int cmdRevive(CommandSourceStack src, Collection<ServerPlayer> targets) {
        int n = forEach(src, targets, (s, p, data, profile) -> {
            if (!MedicalSetup.revive(p, profile)) {
                ROOT.failure(src, name(p) + " is not alive; cannot revive.");
                return false;
            }
            return true;
        });
        ROOT.success(src, "Revived " + n + " player(s).");
        return n;
    }

    private static int cmdTraumaAdd(CommandSourceStack src, Collection<ServerPlayer> targets,
                                    String limbName, String traumaId, float severity) {
        LimbType limb = parseLimb(src, limbName);
        if (limb == null) {
            return 0;
        }
        TraumaType type = TraumaTypes.LIVE.get(traumaId);
        if (type == null) {
            ROOT.failure(src, "Unknown trauma id: " + traumaId);
            return 0;
        }
        float sev = Float.isNaN(severity) ? type.getSeverityContribution() : severity;
        int n = forEach(src, targets, (s, p, data, profile) -> {
            MedicalSetup.addTrauma(p, profile, limb, type, sev);
            return true;
        });
        ROOT.success(src, "Added trauma '" + type.getId() + "' (sev "
                + fmt(sev) + ") to " + limb.name() + " on " + n + " player(s).");
        return n;
    }

    private static int cmdTraumaRemove(CommandSourceStack src, Collection<ServerPlayer> targets,
                                       String limbName, String traumaId) {
        LimbType limb = parseLimb(src, limbName);
        if (limb == null) {
            return 0;
        }
        int n = forEach(src, targets, (s, p, data, profile) -> MedicalSetup.removeTrauma(p, profile, limb, traumaId));
        ROOT.success(src, "Removed trauma '" + traumaId + "' from "
                + limb.name() + " on " + n + " player(s).");
        return n;
    }

    private static int cmdTraumaClear(CommandSourceStack src, Collection<ServerPlayer> targets, String limbName) {
        final LimbType only;
        if (limbName != null) {
            only = parseLimb(src, limbName);
            if (only == null) {
                return 0;
            }
        } else {
            only = null;
        }
        int n = forEach(src, targets, (s, p, data, profile) -> {
            MedicalSetup.clearTrauma(p, profile, only);
            return true;
        });
        ROOT.success(src, "Cleared trauma on "
                + (only == null ? "all limbs" : only.name()) + " for " + n + " player(s).");
        return n;
    }

    private static int cmdBlood(CommandSourceStack src, Collection<ServerPlayer> targets, double ml, boolean add) {
        int n = forEach(src, targets, (s, p, data, profile) -> {
            MedicalSetup.blood(p, profile, ml, add);
            return true;
        });
        ROOT.success(src, (add ? "Added " : "Set ") + fmt(ml)
                + " ml blood for " + n + " player(s).");
        return n;
    }

    private static int cmdUnconscious(CommandSourceStack src, Collection<ServerPlayer> targets, int ticks) {
        boolean timed = ticks >= 1;
        int n = forEach(src, targets, (s, p, data, profile) -> {
            MedicalSetup.unconscious(p, profile, timed);
            return true;
        });
        ROOT.success(src, "Rendered " + n + " player(s) unconscious"
                + (timed ? " (overdose cause; comes to via the wake roll once stable)." : " (bleed-out death timer)."));
        return n;
    }

    private static int cmdAsphyxia(CommandSourceStack src, Collection<ServerPlayer> targets) {
        int n = forEach(src, targets, (s, p, data, profile) -> {
            if (!MedicalConfig.asphyxiaEnabled()) {
                ROOT.failure(src, "Asphyxia is disabled in the config.");
                return false;
            }
            MedicalSetup.asphyxia(p, profile);
            return true;
        });
        ROOT.success(src, "Triggered asphyxia on " + n + " player(s).");
        return n;
    }

    private static int cmdState(CommandSourceStack src, Collection<ServerPlayer> targets, String stateName) {
        HealthState state = parseState(src, stateName);
        if (state == null) {
            return 0;
        }
        if (state == HealthState.DEAD) {
            return cmdKill(src, targets);
        }
        final HealthState target = state;
        int n = forEach(src, targets, (s, p, data, profile) -> {
            MedicalSetup.state(p, profile, target);
            return true;
        });
        ROOT.success(src, "Set state " + target.name() + " on "
                + n + " player(s).");
        return n;
    }

    private static int cmdFracture(CommandSourceStack src, Collection<ServerPlayer> targets, String limbName) {
        if (!MedicalConfig.enableFractures()) {
            ROOT.failure(src, "Fractures are disabled in the config.");
            return 0;
        }
        TraumaType type = resolveTrauma("fracture", TraumaCategory.FRACTURE);
        if (type == null) {
            ROOT.failure(src, "No fracture trauma type is registered.");
            return 0;
        }
        return addTraumaConvenience(src, targets, limbName, type, "Fractured");
    }

    private static int cmdBleed(CommandSourceStack src, Collection<ServerPlayer> targets,
                                String limbName, float severity) {
        TraumaType type = resolveTrauma("laceration", TraumaCategory.LACERATION);
        if (type == null) {
            ROOT.failure(src, "No laceration/bleeding trauma type is registered.");
            return 0;
        }
        LimbType limb = parseLimb(src, limbName);
        if (limb == null) {
            return 0;
        }
        float sev = Float.isNaN(severity) ? type.getSeverityContribution() : severity;
        int n = forEach(src, targets, (s, p, data, profile) -> {
            MedicalSetup.addTrauma(p, profile, limb, type, sev);
            return true;
        });
        ROOT.success(src, "Applied bleeding '" + type.getId() + "' to "
                + limb.name() + " on " + n + " player(s).");
        return n;
    }

    public static int forEach(CommandSourceStack src, Collection<ServerPlayer> targets, ProfileAction action) {
        int count = 0;
        for (ServerPlayer p : targets) {
            IMedicalData data = MedicalAttachments.get(p);
            if (data == null) {
                warnNoCap(src, p);
                continue;
            }
            try {
                if (action.apply(src, p, data, data.getProfile())) {
                    count++;
                }
            } catch (RuntimeException ex) {
                ROOT.failure(src, "Error on " + name(p) + ": " + ex.getMessage());
            }
        }
        return count;
    }

    private static int addTraumaConvenience(CommandSourceStack src, Collection<ServerPlayer> targets,
                                            String limbName, TraumaType type, String verb) {
        LimbType limb = parseLimb(src, limbName);
        if (limb == null) {
            return 0;
        }
        int n = forEach(src, targets, (s, p, data, profile) -> {
            MedicalSetup.addTrauma(p, profile, limb, type, type.getSeverityContribution());
            return true;
        });
        ROOT.success(src, verb + " " + limb.name() + " on "
                + n + " player(s).");
        return n;
    }

    public static LimbType parseLimb(CommandSourceStack src, String name) {
        for (LimbType lt : LimbType.VALUES) {
            if (lt.name().equalsIgnoreCase(name)) {
                return lt;
            }
        }
        ROOT.failure(src, "Unknown limb: " + name
                + " (expected one of " + Arrays.toString(LimbType.VALUES) + ")");
        return null;
    }

    private static HealthState parseState(CommandSourceStack src, String name) {
        for (HealthState st : HealthState.values()) {
            if (st.name().equalsIgnoreCase(name)) {
                return st;
            }
        }
        ROOT.failure(src, "Unknown state: " + name);
        return null;
    }

    private static TraumaType resolveTrauma(String preferredId, TraumaCategory fallbackCategory) {
        TraumaType byId = TraumaTypes.LIVE.get(preferredId);
        if (byId != null) {
            return byId;
        }
        return TraumaTypes.LIVE.firstOfCategory(fallbackCategory);
    }

    public static void warnNoCap(CommandSourceStack src, ServerPlayer p) {
        ROOT.failure(src, name(p) + " has no medical capability; skipped.");
    }

    public static String name(ServerPlayer p) {
        return p.getGameProfile().getName();
    }

    public static String fmt(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static String buildDump(ServerPlayer p, MedicalProfile profile, DerivedStats stats) {
        long now = p.level().getGameTime();
        StringBuilder sb = new StringBuilder();
        sb.append("=== wfmedical: ").append(name(p)).append(" ===");
        sb.append("\n health(derived): ").append(fmt(stats.effectiveCurrentHealth()))
                .append(" / ").append(fmt(stats.effectiveMaxHealth()))
                .append("  |  vanilla: ").append(fmt(p.getHealth())).append(" / ").append(fmt(p.getMaxHealth()));
        sb.append("\n blood: ").append(fmt(profile.getBloodMl())).append(" / ").append(fmt(profile.getMaxBloodMl())).append(" ml");
        sb.append("\n pain: perceived=").append(fmt(stats.totalPain()))
                .append("  systemic=").append(fmt(stats.systemicPain()))
                .append("  analgesia=").append(fmt(profile.getPainSuppression()))
                .append("  drugLoad=").append(fmt(profile.getDrugLoad()));
        sb.append("\n drugs: stimulant=").append(fmt(profile.getStimulant()))
                .append("  clotting=").append(fmt(profile.getClottingBoost()));
        sb.append("\n adrenaline: painKoPending=").append(stats.painKoPending())
                .append("  exhausted=").append(profile.isAdrenalineExhausted())
                .append("  since=").append(profile.getPainKoSince() > 0L ? (now - profile.getPainKoSince()) + "t" : "-");
        sb.append("\n state: ").append(profile.getState())
                .append("  isDowned: ").append(profile.isDowned());
        if (profile.getState() == HealthState.UNCONSCIOUS) {
            double wake = MedicalTick.wakeupScore(profile, stats);
            double thr = MedicalConfig.wakeupScoreThreshold();
            String wakeInfo = "  wakeupScore=" + fmt(wake) + "/" + fmt(thr)
                    + (wake <= thr ? " (rolling " + fmt(MedicalConfig.wakeChance()) + " per recompute)" : " (too high to wake)")
                    + "  latched=" + profile.isUnconsciousLatched();
            if (profile.isAsphyxiaUnconscious()) {
                long dieIn = Math.max(0L, profile.getAsphyxiaDeadlineTick() - now);
                sb.append("\n unconscious: cause=asphyxia  death in ").append(dieIn).append("t (unless cause cleared)");
            } else if (profile.isOverdoseUnconscious()) {
                sb.append("\n unconscious: cause=overdose").append(wakeInfo);
            } else {
                sb.append("\n unconscious: cause=bleed-out").append(wakeInfo);
            }
        } else if (profile.getBlackoutGraceUntil() > 0L) {
            sb.append("\n blackout grace: ").append(Math.max(0L, profile.getBlackoutGraceUntil() - now))
                    .append("t until KO (sealed – antidote no longer prevents it)");
        } else if (profile.isAsphyxiating()) {
            long outIn = Math.max(0L, (profile.getAsphyxiaSince()
                    + MedicalConfig.asphyxiaStruggleTicks() + MedicalConfig.blackoutGraceTicks()) - now);
            sb.append("\n asphyxia: struggling  air ").append(p.getAirSupply()).append(" / ")
                    .append(p.getMaxAirSupply()).append("  passout in ").append(outIn).append("t");
        }
        sb.append("\n movement x").append(fmt(stats.movementMultiplier()))
                .append("  sprintBlocked=").append(stats.sprintBlocked())
                .append("  jump x").append(fmt(stats.jumpMultiplier()));
        sb.append("\n fractures: leg=").append(stats.anyLegFracture())
                .append(" arm=").append(stats.anyArmFracture());
        for (LimbType lt : LimbType.VALUES) {
            Limb limb = profile.limb(lt);
            float maxH = limb.getMaxHealth();
            float pct = maxH > 0.0F ? Math.max(0.0F, 1.0F - limb.getCachedHealthReduction() / maxH) * 100.0F : 0.0F;
            sb.append("\n [").append(lt.name()).append("] hp~").append(fmt(pct)).append("%")
                    .append(" bleed=").append(fmt(limb.getCachedBleeding()))
                    .append(" pain=").append(fmt(limb.getCachedPain()))
                    .append(" anesthetic=").append(fmt(limb.getLocalNumbing()))
                    .append(" fracture=").append(limb.hasCachedFracture());
            List<Trauma> traumas = limb.getTraumas();
            if (traumas.isEmpty()) {
                sb.append(" (no trauma)");
            } else {
                for (Trauma t : traumas) {
                    sb.append("\n    - ").append(t.getType().getId())
                            .append(" sev=").append(fmt(t.getSeverity()))
                            .append(t.isMinor() ? " [minor]" : " [major]")
                            .append(" treated=").append(t.isTreated())
                            .append(" stabilized=").append(t.isStabilized())
                            .append(" closed=").append(t.isClosed())
                            .append(" bleedFactor=").append(fmt(t.getBleedFactor()));
                }
            }
        }
        return sb.toString();
    }

    @FunctionalInterface
    public interface ProfileAction {
        boolean apply(CommandSourceStack src, ServerPlayer player, IMedicalData data, MedicalProfile profile);
    }
}
