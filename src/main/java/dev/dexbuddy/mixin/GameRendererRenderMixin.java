package dev.dexbuddy.mixin;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Before each frame: if the companion is filming and a video frame is due, the world is drawn once from
 * its eyes and grabbed, then the normal frame (from your eyes) is drawn over it. You keep your own view.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererRenderMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void dexbuddy$companionVideoFrame(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        if (renderLevel) dev.dexbuddy.client.photo.ClipRecorder.companionFrame((GameRenderer) (Object) this, deltaTracker);
    }

    /**
     * Right after the world is fully drawn, before your hand: grab a video frame (this runs for the companion's
     * extra view too). It has to be after LevelRenderer.renderLevel returns, because shader mods like Iris draw
     * the world into their own buffers and only copy the finished picture to the screen at the very end of it.
     * Grabbing any earlier gets an empty (black) screen. Before the hand, so the Dex you hold stays on screen
     * without being in the clip (Iris draws the hand inside the world pass, so it's hidden then instead).
     */
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V", shift = At.Shift.AFTER))
    private void dexbuddy$videoFrame(DeltaTracker deltaTracker, CallbackInfo ci) {
        dev.dexbuddy.client.photo.ClipRecorder.afterWorld();
    }
}
