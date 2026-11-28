package xyz.crunchmunch.mods.gamemaster.mixin.events;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;
import xyz.crunchmunch.mods.gamemaster.events.PlayerEvents;

import net.minecraft.server.level.ServerPlayer;

@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {
    @WrapMethod(method = "tick")
    private void handlePlayerTickEvents(Operation<Void> original) {
        PlayerEvents.START_TICK.invoker().onGenericEvent((ServerPlayer) (Object) this);
        original.call();
        PlayerEvents.END_TICK.invoker().onGenericEvent((ServerPlayer) (Object) this);
    }
}
