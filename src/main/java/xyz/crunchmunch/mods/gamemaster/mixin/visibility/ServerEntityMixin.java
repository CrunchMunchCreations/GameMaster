package xyz.crunchmunch.mods.gamemaster.mixin.visibility;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.crunchmunch.mods.gamemaster.GameMasterAttachments;

import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

@Mixin(ServerEntity.class)
public abstract class ServerEntityMixin {
    @Shadow
    @Final
    private Entity entity;

    @Inject(method = "addPairing", at = @At("HEAD"), cancellable = true)
    private void gamemaster$checkIsEntityVisibleTo(ServerPlayer player, CallbackInfo ci) {
        var entitiesCanView = this.entity.getAttached(GameMasterAttachments.ENTITIES_CAN_VIEW);
        if (entitiesCanView != null && !entitiesCanView.isEmpty()) {
            if (!entitiesCanView.contains(player.getUUID()))
                ci.cancel();
        }
    }
}
