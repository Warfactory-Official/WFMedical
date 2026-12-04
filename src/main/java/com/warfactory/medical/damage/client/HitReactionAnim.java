package com.warfactory.medical.damage.client;

import com.warfactory.medical.damage.HitReactionPacket;
import com.warfactory.medical.damage.Stagger;
import com.wf.wflib.xray.api.XrScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;

/**
 * The body half of {@link HitReactionPacket}: {@link HitReactionLayer} on every player model when PlayerAnimator is
 * loaded (optional; this class never links its API). The local player also gets the engine's camera clips.
 */
public final class HitReactionAnim {

    private HitReactionAnim() {
    }

    /** Client mod bus. */
    public static void register(IEventBus modBus) {
        if (ModList.get().isLoaded("playeranimator")) {
            HitReactionLayer.register(modBus);
        }
    }

    /** Client main thread. */
    public static void play(HitReactionPacket p) {
        Minecraft mc = Minecraft.getInstance();
        Entity e = mc.level == null ? null : mc.level.getEntity(p.entityId());
        if (!(e instanceof AbstractClientPlayer player)) {
            return;
        }
        if (ModList.get().isLoaded("playeranimator")) {
            HitReactionLayer.play(player, p);
        }
        if (p.stagger() && player == mc.player) {
            camera(p);
        }
    }

    /** The actor's own view: head shots {@code head_shot.anm}, else the {@code hit_*} clip of the side it came from. */
    private static void camera(HitReactionPacket p) {
        String name;
        if (p.zone() == Stagger.Zone.HEAD) {
            name = "head_shot";
        } else {
            String fb = p.front() > 0.4F ? "front" : p.front() < -0.4F ? "back" : "";
            String lr = p.side() > 0.4F ? "right" : p.side() < -0.4F ? "left" : "";
            name = "hit_" + (fb.isEmpty() ? lr.isEmpty() ? "front" : lr : lr.isEmpty() ? fb : fb + "_" + lr);
        }
        XrScreen.camera(XrScreen.anm("wflib", name), Math.max(0.4F, p.strength()));
    }
}
