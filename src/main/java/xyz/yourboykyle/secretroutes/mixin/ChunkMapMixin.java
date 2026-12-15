package xyz.yourboykyle.secretroutes.mixin;

import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.yourboykyle.secretroutes.recorder.world.DungeonWorldLoader;

@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {

    @Shadow @Final
    private ServerLevel level;

    @Inject(method = "save", at = @At("HEAD"), cancellable = true)
    private void routetest$skipSave(ChunkAccess chunk, CallbackInfoReturnable<Boolean> cir) {
        if (level.dimension().equals(DungeonWorldLoader.ROUTE_DIMENSION)) {
            cir.setReturnValue(false);
        }
    }
}