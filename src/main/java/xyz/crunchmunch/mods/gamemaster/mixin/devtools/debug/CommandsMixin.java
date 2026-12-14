package xyz.crunchmunch.mods.gamemaster.mixin.devtools.debug;

import org.spongepowered.asm.mixin.Mixin;

import net.minecraft.commands.Commands;

@Mixin(Commands.class)
public class CommandsMixin {
//    @ModifyExpressionValue(method = "performCommand", at = @At(value = "FIELD", target = "Lnet/minecraft/SharedConstants;IS_RUNNING_IN_IDE:Z"))
//    private boolean alwaysPrintCommandErrors(boolean original) {
//        return true;
//    }
}
