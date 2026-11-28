package xyz.crunchmunch.mods.gamemaster.mixin.events;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import xyz.crunchmunch.mods.gamemaster.events.PlayerEvents;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @ModifyReturnValue(
        method = "drop(Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/util/Prediction;)Lnet/minecraft/world/entity/item/ItemEntity;",
        at = @At("RETURN")
    )
    private ItemEntity drop(ItemEntity original) {
        if (original != null && (Object) this instanceof ServerPlayer player && PlayerEvents.DROP_ITEM.invoker().onDropItem(player, original)) {
            return null;
        }

        return original;
    }
}
