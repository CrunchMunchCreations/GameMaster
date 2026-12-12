package xyz.crunchmunch.mods.gamemaster

import de.phyrone.brig.wrapper.literal
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.permissions.Permissions
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import xyz.crunchmunch.mods.gamemaster.animator.AnimatableManager
import xyz.crunchmunch.mods.gamemaster.animator.AnimatorAttachments
import xyz.crunchmunch.mods.gamemaster.commands.*
import xyz.crunchmunch.mods.gamemaster.game.CustomGameManager
import xyz.crunchmunch.mods.gamemaster.game.marker.GameMarkerManager
import xyz.crunchmunch.mods.gamemaster.game.timeline.TimelineManager
import xyz.crunchmunch.mods.gamemaster.game.timeline.keypoints.GameMasterKeypoints
import xyz.crunchmunch.mods.gamemaster.game.timeline.prerequisite.GameMasterPrerequisites
import xyz.crunchmunch.mods.gamemaster.server.GameMasterNotificationService
import xyz.crunchmunch.mods.gamemaster.server.camera.CameraManager
import xyz.crunchmunch.mods.gamemaster.server.camera.cameraCommands
import xyz.crunchmunch.mods.gamemaster.utils.ticks
import java.nio.file.Path
import java.util.concurrent.ConcurrentLinkedDeque
import kotlin.time.Duration

// A more common variant of the minigame system used in Chrunchy Christmas for being used
// with other projects, without forcing a "dependency" on Chrunchy Christmas' central management
// system.
class GameMaster : ModInitializer {
    override fun onInitialize() {
        ServerLifecycleEvents.SERVER_STARTING.register { server ->
            GameMaster.server = server

            server.notificationManager().registerService(GameMasterNotificationService())
        }

        AnimatableManager.init()
        AnimatorAttachments.init()
        GameMasterAttachments.init()
        CustomGameManager.init()
        GameMarkerManager.init()
        GameMasterRegistryKeys.init()
        GameMasterRegistries.init()
        CameraManager.init()
        TimelineManager.init()
        GameMasterKeypoints.init()
        GameMasterPrerequisites.init()

        CommandRegistrationCallback.EVENT.register { dispatcher, buildContext, environment ->
            dispatcher.literal("gamemaster") {
                require { permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) }

                gameMarkerCommands(buildContext)
                inventoryCommands()
                freezeCommands()
                animatorCommands(buildContext)
                cameraCommands()
                timelineCommands()
                visibilityCommands()
            }
        }

        ServerTickEvents.END_SERVER_TICK.register { server ->
            for (task in serverTickTasks) {
                if (task.ticks-- <= 0) {
                    task.onComplete()
                    serverTickTasks.remove(task)
                }
            }
        }
    }

    companion object {
        const val MOD_ID = "gamemaster"

        internal val logger: Logger = LoggerFactory.getLogger("GameMaster")
        lateinit var server: MinecraftServer

        private val rootPath = FabricLoader.getInstance().gameDir.resolve("crunchmunch/gamemaster")

        @JvmStatic
        fun resolvePath(name: String): Path {
            return rootPath.resolve(name)
        }

        @JvmStatic
        fun id(path: String): Identifier {
            return Identifier.fromNamespaceAndPath(MOD_ID, path)
        }

        private data class ServerTickTask(
            var ticks: Int, val onComplete: () -> Unit,
        )

        private val serverTickTasks = ConcurrentLinkedDeque<ServerTickTask>()

        suspend fun serverDelay(duration: Duration) {
            val channel = Channel<Unit>()

            this.serverTickTasks += ServerTickTask(duration.ticks) {
                runBlocking {
                    channel.send(Unit)
                }
            }

            channel.receive()
        }
    }
}
