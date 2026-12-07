package xyz.crunchmunch.mods.gamemaster.game.timeline.keypoints

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import xyz.crunchmunch.mods.gamemaster.GameMasterRegistries
import xyz.crunchmunch.mods.gamemaster.game.timeline.TimelineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

abstract class TimelineKeypoint<T : TimelineKeypoint<T>>(val type: Type<T>) {
    class Type<T : TimelineKeypoint<T>>(val codec: MapCodec<T>)

    abstract suspend fun execute(context: TimelineContext)
    open val estimatedRuntime: Duration = 0.seconds

    companion object {
        val CODEC: Codec<TimelineKeypoint<*>> = GameMasterRegistries.KEYPOINT_TYPE.byNameCodec()
            .dispatch("type", TimelineKeypoint<*>::type, Type<*>::codec)
    }
}
