package xyz.crunchmunch.mods.gamemaster.utils

import com.google.common.collect.HashMultimap
import com.google.common.collect.Multimap
import com.mojang.brigadier.context.CommandContext
import de.phyrone.brig.wrapper.DSLCommandNode
import net.minecraft.ChatFormatting
import net.minecraft.commands.CommandSourceStack
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.PositionAndRotation
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.TextColor
import net.minecraft.network.protocol.common.ClientboundClearDialogPacket
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.dialog.Dialog
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.ai.attributes.AttributeInstance
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.item.component.CustomModelData
import net.minecraft.world.item.component.ItemLore
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf
import org.joml.Quaternionfc
import org.joml.Vector3f
import org.joml.Vector3fc
import xyz.crunchmunch.mods.gamemaster.mixin.accessors.DisplayAccessor
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

fun Long.zeroPad(): String {
    return if (this <= 9)
        "0$this"
    else
        "$this"
}

fun Int.toThString(): String {
    return "$this" + when (this) {
        1 -> "st"
        2 -> "nd"
        3 -> "rd"
        else -> "th"
    }
}

fun Collection<Duration>.sum(): Duration {
    var current = 0.seconds
    if (this.isEmpty())
        return current

    for (duration in this) {
        current += duration
    }

    return current
}

public inline val Duration.ticks: Int get() = (this.inWholeMilliseconds / 50).toInt()
public inline val Int.ticks: Duration get() = ((this * 50).milliseconds)
public inline val Long.ticks: Duration get() = ((this * 50).milliseconds)

fun Vector3fc.copy(): Vector3f {
    return Vector3f(this)
}

fun Quaternionfc.copy(): Quaternionf {
    return Quaternionf(this)
}

fun Duration.getTimeString(withMilliseconds: Boolean = true): String {
    val hours = this.inWholeHours
    val minutes = this.inWholeMinutes - (this.inWholeHours * 60)
    val seconds = this.inWholeSeconds - (this.inWholeMinutes * 60)
    val milliseconds = this.inWholeMilliseconds - (this.inWholeSeconds * 1000)

    var string = ""

    if (hours > 0) {
        string += hours.zeroPad()
    }

    if (string.isNotBlank())
        string += ":"

    string += "${minutes.zeroPad()}:${seconds.zeroPad()}"

    if (withMilliseconds) {
        string += ".${milliseconds.toString().padStart(3, '0')}"
    }

    return string
}

fun ChatFormatting.toTextColor(): TextColor {
    return TextColor.fromLegacyFormat(this)!!
}

fun Vec3.copy(): Vec3 {
    return Vec3(this.x, this.y, this.z)
}

fun range(first: Int, second: Int): IntRange {
    return if (first <= second)
        first..second
    else
        second..first
}

// Display entity helpers
var Display.translation: Vector3fc
    get() {
        return this.entityData.get(DisplayAccessor.getDataTranslationId())
    }
    set(value) {
        this.entityData.set(DisplayAccessor.getDataTranslationId(), value)
    }

var Display.leftRotation: Quaternionfc
    get() {
        return this.entityData.get(DisplayAccessor.getDataLeftRotationId())
    }
    set(value) {
        this.entityData.set(DisplayAccessor.getDataLeftRotationId(), value)
    }

var Display.rightRotation: Quaternionfc
    get() {
        return this.entityData.get(DisplayAccessor.getDataRightRotationId())
    }
    set(value) {
        this.entityData.set(DisplayAccessor.getDataRightRotationId(), value)
    }

var Display.scale: Vector3fc
    get() {
        return this.entityData.get(DisplayAccessor.getDataScaleId())
    }
    set(value) {
        this.entityData.set(DisplayAccessor.getDataScaleId(), value)
    }

// Incredibly shortened variant of Entity#teleportTo
fun Entity.teleportTo(level: ServerLevel, x: Double, y: Double, z: Double, yaw: Float, pitch: Float, resetCamera: Boolean = true) {
    this.teleportTo(level, x, y, z, mutableSetOf(), yaw, pitch, resetCamera)
}

// Easier command DSL structures
fun <T : CommandSourceStack> CommandContext<T>.handle(function: CommandContext<T>.() -> Component): Int {
    try {
        val component = function.invoke(this)
        this.source.sendSuccess({ component }, false)

        return 1
    } catch (e: ComponentException) {
        this.source.sendFailure(e.text.copy().withStyle(ChatFormatting.RED))
        return 0
    } catch (e: Throwable) {
        this.source.sendFailure(textComponent(e.message ?: e.localizedMessage, color = ChatFormatting.RED))
        return 0
    }
}

fun <T : CommandSourceStack> DSLCommandNode<T>.execute(function: CommandContext<T>.() -> Component) {
    executes e@{ ctx ->
        try {
            val component = function.invoke(ctx)
            this.sendSuccess({ component }, false)

            return@e 1
        } catch (e: ComponentException) {
            this.sendFailure(e.text.copy().withStyle(ChatFormatting.RED))
            return@e 0
        } catch (e: Throwable) {
            this.sendFailure(textComponent(e.message ?: e.localizedMessage, color = ChatFormatting.RED))
            return@e 0
        }
    }
}

// This was annoying me, so I simplified it
fun CommandSourceStack.sendSuccess(text: Component, allowLogging: Boolean = true) {
    this.sendSuccess({ text }, allowLogging)
}

fun createItemLore(lines: List<Component>): ItemLore {
    return ItemLore(lines.map {
        Component.empty()
            .append(it.copy().withStyle { s -> s.withColor(ChatFormatting.GRAY).withItalic(false) })
    })
}

var ItemStack.customModelData: Int
    get() {
        if (!this.has(DataComponents.CUSTOM_MODEL_DATA))
            return 0

        return this.get(DataComponents.CUSTOM_MODEL_DATA)!!.floats[0].toInt()
    }
    set(value) {
        this.set(DataComponents.CUSTOM_MODEL_DATA, CustomModelData(listOf(value.toFloat()), emptyList(), emptyList(), emptyList()))
    }

var ItemStack.itemModel: Identifier?
    get() {
        if (!this.has(DataComponents.ITEM_MODEL))
            return null

        return this.get(DataComponents.ITEM_MODEL)
    }
    set(value) {
        if (value == null)
            this.remove(DataComponents.ITEM_MODEL)
        else
            this.set(DataComponents.ITEM_MODEL, value)
    }

fun ServerPlayer.openDialog(dialog: ResourceKey<Dialog>) {
    this.openDialog(this.registryAccess().lookupOrThrow(Registries.DIALOG).getOrThrow(dialog))
}

fun ServerPlayer.closeDialog() {
    this.connection.send(ClientboundClearDialogPacket.INSTANCE)
}

fun ServerPlayer.setTitleAnimationTimes(fadeIn: Int = 10, stay: Int = 70, fadeOut: Int = 20) {
    this.connection.send(ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut))
}

fun ServerPlayer.sendTitle(title: Component = Component.empty(), subtitle: Component = Component.empty()) {
    this.connection.send(ClientboundSetTitleTextPacket(title))
    this.connection.send(ClientboundSetSubtitleTextPacket(subtitle))
}

var Entity.customData: CustomData
    get() {
        return this.get(DataComponents.CUSTOM_DATA) ?: CustomData.EMPTY
    }
    set(value) {
        this.setComponent(DataComponents.CUSTOM_DATA, value)
    }

fun ServerPlayer.playNotifySound(sound: SoundEvent, source: SoundSource, volume: Float = 1f, pitch: Float = 1f) {
    this.playNotifySound(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), source, volume, pitch)
}

fun ServerPlayer.playNotifySound(sound: Holder<SoundEvent>, source: SoundSource, volume: Float = 1f, pitch: Float = 1f) {
    this.connection.send(ClientboundSoundPacket(sound, source, this.x, this.y, this.z, volume, pitch, this.random.nextLong()))
}

fun AttributeInstance.addTransientModifierSafe(modifier: AttributeModifier) {
    if (!this.hasModifier(modifier.id))
        this.addTransientModifier(modifier)
}

fun AttributeInstance.addPermanentModifierSafe(modifier: AttributeModifier) {
    if (!this.hasModifier(modifier.id))
        this.addPermanentModifier(modifier)
}

fun Entity.absSnapTo(position: Vec3, yRot: Float = 0f, xRot: Float = 0f) {
    this.absSnapTo(position.x, position.y, position.z, yRot, xRot)
}

fun Entity.absSnapTo(posRot: PositionAndRotation) {
    this.absSnapTo(posRot.position(), posRot.yRot(), posRot.xRot())
}

fun <K, V> multiMapOf(vararg pairs: Pair<K, V>): Multimap<K, V> {
    val map = HashMultimap.create<K, V>()

    for ((key, value) in pairs) {
        map.put(key, value)
    }

    return map
}

val BlockPos.center: Vec3
    get() = Vec3.atCenterOf(this)

val BlockPos.bottomCenter: Vec3
    get() = Vec3.atBottomCenterOf(this)
