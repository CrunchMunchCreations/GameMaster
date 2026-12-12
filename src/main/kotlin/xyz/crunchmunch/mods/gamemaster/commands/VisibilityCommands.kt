package xyz.crunchmunch.mods.gamemaster.commands

import de.phyrone.brig.wrapper.DSLCommandNode
import de.phyrone.brig.wrapper.executesNoResult
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import xyz.crunchmunch.mods.gamemaster.GameMasterAttachments
import xyz.crunchmunch.mods.gamemaster.mixin.visibility.ChunkMapAccessor
import xyz.crunchmunch.mods.gamemaster.mixin.visibility.TrackedEntityAccessor

fun DSLCommandNode<CommandSourceStack>.visibilityCommands() {
    literal("visibility") {
        argument("entity", EntityArgument.entities()) {
            literal("add") {
                argument("player", EntityArgument.players()) {
                    executesNoResult { ctx ->
                        val entity = EntityArgument.getEntity(ctx, "entity")
                        val players = EntityArgument.getPlayers(ctx, "player")

                        val originalSet = entity.getAttachedOrElse(GameMasterAttachments.ENTITIES_CAN_VIEW, emptySet())
                        val addedSet = originalSet + players.map { it.uuid }.toSet()

                        val chunkMap = (entity.level() as ServerLevel).chunkSource.chunkMap
                        val serverEntity = ((chunkMap as ChunkMapAccessor).`gamemaster$getEntityMap`().get(entity.id) as TrackedEntityAccessor).`gamemaster$getServerEntity`()

                        entity.setAttached(GameMasterAttachments.ENTITIES_CAN_VIEW, addedSet)

                        if (originalSet.isEmpty() && addedSet.isNotEmpty()) {
                            for (player in ctx.source.server.playerList.players) {
                                serverEntity.removePairing(player)
                            }
                        }

                        for (player in players) {
                            serverEntity.addPairing(player)
                        }

                        ctx.source.sendSystemMessage(Component.literal("Made entity ").append(entity.displayName).append(" visible to only ${addedSet.size} players."))
                    }
                }
            }

            literal("remove") {
                argument("player", EntityArgument.players()) {
                    executesNoResult { ctx ->
                        val entity = EntityArgument.getEntity(ctx, "entity")
                        val players = EntityArgument.getPlayers(ctx, "player")

                        val originalSet = entity.getAttachedOrElse(GameMasterAttachments.ENTITIES_CAN_VIEW, emptySet())
                        val removedSet = originalSet - players.map { it.uuid }.toSet()

                        val chunkMap = (entity.level() as ServerLevel).chunkSource.chunkMap
                        val serverEntity = ((chunkMap as ChunkMapAccessor).`gamemaster$getEntityMap`().get(entity.id) as TrackedEntityAccessor).`gamemaster$getServerEntity`()

                        entity.setAttached(GameMasterAttachments.ENTITIES_CAN_VIEW, removedSet)

                        if (players.isNotEmpty()) {
                            for (player in players) {
                                serverEntity.removePairing(player)
                            }

                            ctx.source.sendSystemMessage(Component.literal("Made entity ").append(entity.displayName).append(" invisible to ${players.size} players."))
                        } else {
                            for (player in ctx.source.server.playerList.players) {
                                serverEntity.addPairing(player)
                            }

                            ctx.source.sendSystemMessage(Component.literal("Made entity ").append(entity.displayName).append(" visible to everyone again."))
                        }
                    }
                }
            }

            literal("clear") {
                executesNoResult { ctx ->
                    val entity = EntityArgument.getEntity(ctx, "entity")
                    entity.removeAttached(GameMasterAttachments.ENTITIES_CAN_VIEW)
                    ctx.source.sendSystemMessage(Component.literal("Made entity ").append(entity.displayName).append(" visible to everyone again."))
                }
            }
        }
    }
}
