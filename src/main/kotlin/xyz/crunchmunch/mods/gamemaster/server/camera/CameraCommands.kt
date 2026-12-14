package xyz.crunchmunch.mods.gamemaster.server.camera

import com.mojang.brigadier.context.CommandContext
import de.phyrone.brig.wrapper.DSLCommandNode
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.commands.arguments.ResourceArgument
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import xyz.crunchmunch.mods.gamemaster.GameMasterRegistryKeys

fun DSLCommandNode<CommandSourceStack>.cameraCommands() {
    literal("camera") {
        literal("start") {
            fun startCamera(context: CommandContext<CommandSourceStack>, scene: CameraScene, targets: Collection<Entity> = listOf(context.source.entityOrException)): Int {
                val targets = targets.filterIsInstance<ServerPlayer>()

                if (targets.isEmpty()) {
                    context.source.sendFailure(Component.literal(""))
                    return 0
                }

                CameraManager.beginScene(context.source.server, scene, targets)

                return 1
            }

            fun startCamera(context: CommandContext<CommandSourceStack>, targets: Collection<Entity> = listOf(context.source.entityOrException)): Int {
                val scene = ResourceArgument.getResource(context, "scene_id", GameMasterRegistryKeys.CAMERA_SCENE).value()

                return startCamera(context, scene, targets)
            }

            argument("scene_id", ResourceArgument.resource(GameMasterRegistryKeys.CAMERA_SCENE)) {
                argument("targets", EntityArgument.entities()) {
                    executes {
                        startCamera(it, EntityArgument.getEntities(it, "targets"))
                    }
                }

                executes {
                    startCamera(it)
                }
            }
        }

        literal("exit") {
            executes {
                if (player == null) {
                    sendFailure(Component.literal("You are not a player!"))
                    return@executes 0
                }

                if (!player!!.hasAttached(CameraManager.ACTIVE_SCENE_ATTACHMENT)) {
                    sendFailure(Component.literal("You are not currently in a scene!"))
                    return@executes 0
                }

                playerOrException.removeAttached(CameraManager.ACTIVE_SCENE_ATTACHMENT)
                playerOrException.setCamera(null)
                sendSystemMessage(Component.literal("Exited out of camera scene."))

                1
            }
        }
    }
}
