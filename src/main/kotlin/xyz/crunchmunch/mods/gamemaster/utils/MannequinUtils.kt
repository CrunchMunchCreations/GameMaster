package xyz.crunchmunch.mods.gamemaster.utils

import com.mojang.authlib.GameProfile
import com.mojang.datafixers.util.Either
import net.minecraft.core.ClientAsset
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.Avatar
import net.minecraft.world.entity.decoration.Mannequin
import net.minecraft.world.entity.player.PlayerModelPart
import net.minecraft.world.entity.player.PlayerModelType
import net.minecraft.world.entity.player.PlayerSkin
import net.minecraft.world.item.component.ResolvableProfile
import xyz.crunchmunch.mods.gamemaster.mixin.accessors.AvatarAccessor
import java.util.*
import kotlin.experimental.and
import kotlin.experimental.inv
import kotlin.experimental.or

fun Mannequin.doesSkinMatch(texture: Identifier): Boolean {
    return this.profile.skinPatch().body.isPresent && this.profile.skinPatch().body.get().id == texture
}

fun Mannequin.applySkin(profile: GameProfile) {
    this.profile = ResolvableProfile.createResolved(profile)
}

fun Mannequin.applySkin(texture: Identifier, type: PlayerModelType) {
    this.profile = ResolvableProfile.create(Either.left(this.profile.partialProfile()),
        PlayerSkin.Patch.create(
            Optional.of(ClientAsset.ResourceTexture(texture)),
            Optional.empty(),
            Optional.empty(),
            Optional.of(type)
        ))
}

fun Avatar.setPartVisibility(part: PlayerModelPart, isVisible: Boolean) {
    val current = this.entityData.get(AvatarAccessor.`gamemaster$getDataPlayerModeCustomisation`())

    this.entityData.set(AvatarAccessor.`gamemaster$getDataPlayerModeCustomisation`(),
        if (isVisible)
            current or part.mask.toByte()
        else
            current and part.mask.toByte().inv()
    )
}
