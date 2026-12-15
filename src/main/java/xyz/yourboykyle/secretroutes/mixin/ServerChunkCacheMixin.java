package xyz.yourboykyle.secretroutes.mixin;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.yourboykyle.secretroutes.recorder.world.DungeonWorldLoader;

@Mixin(ServerChunkCache.class)
public abstract class ServerChunkCacheMixin {

    @Shadow @Final
    private ServerLevel level;

    @Inject(method = "save", at = @At("HEAD"), cancellable = true)
    private void routetest$blockSave(boolean flush, CallbackInfo ci) {
        if (level.dimension().equals(DungeonWorldLoader.ROUTE_DIMENSION)) {
            ci.cancel();
        }
    }
}