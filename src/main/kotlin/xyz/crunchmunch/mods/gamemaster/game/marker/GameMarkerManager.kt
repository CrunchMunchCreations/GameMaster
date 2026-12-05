package xyz.crunchmunch.mods.gamemaster.game.marker

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.event.registry.FabricRegistryBuilder
import net.fabricmc.fabric.api.event.registry.RegistryAttribute
import net.minecraft.core.Registry
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.Marker
import net.minecraft.world.phys.Vec3
import xyz.crunchmunch.mods.gamemaster.GameMaster
import xyz.crunchmunch.mods.gamemaster.utils.customData
import java.util.*
import java.util.function.Predicate

object GameMarkerManager {
    @JvmField val TYPE_REGISTRY_KEY: ResourceKey<Registry<GameMarkerType<*, *>>> = ResourceKey.createRegistryKey(GameMaster.id("game_marker_types"))
    @JvmField val TYPE_REGISTRY: Registry<GameMarkerType<*, *>> = FabricRegistryBuilder.create(TYPE_REGISTRY_KEY)
        .attribute(RegistryAttribute.OPTIONAL)
        .buildAndRegister()

    /**
     * Handles determining whether this is, in fact, a game marker.
     */
    var gameMarkerEntityPredicate: Predicate<Entity> = Predicate { it is Marker }
    private val trackedGameMarkers = Collections.synchronizedList<GameMarker<*>>(mutableListOf())

    private val queuedForRemoval = Collections.synchronizedList(mutableListOf<GameMarker<*>>())

    /**
     * A list of all the game markers that are currently loaded and tracked.
     */
    val gameMarkers: List<GameMarker<*>> = Collections.unmodifiableList(trackedGameMarkers)

    init {
        ServerEntityEvents.ENTITY_LOAD.register { entity, world ->
            if (gameMarkerEntityPredicate.test(entity)) {
                // Make sure to reclaim the game marker entity, because if the entity
                // was unloaded, our entity object would no longer synchronize correctly.
                synchronized(gameMarkers) {
                    for (gameMarker in gameMarkers) {
                        if (gameMarker.entity.uuid == entity.uuid) {
                            gameMarker.entity = entity
                            gameMarker.entityLoaded()

                            return@register
                        }
                    }
                }

                // If the reclaiming didn't happen, let's go through the entity and try to
                // create a new game marker.
                tryLoadMarker<GameMarker<Any>, Any>(entity, world)
            }
        }

        ServerEntityEvents.ENTITY_UNLOAD.register { entity, world ->
            if (entity is Marker) {
                // Make sure to notify the game marker that the marker has unloaded.
                synchronized(gameMarkers) {
                    for (gameMarker in gameMarkers) {
                        if (gameMarker.entity.uuid == entity.uuid) {
                            gameMarker.entityUnloaded()

                            // If the entity was actually deleted, we need to handle that.
                            if (entity.removalReason != null && entity.removalReason != Entity.RemovalReason.UNLOADED_TO_CHUNK && entity.removalReason != Entity.RemovalReason.UNLOADED_WITH_PLAYER) {
                                remove(gameMarker)
                            }

                            return@register
                        }
                    }
                }
            }
        }

        ServerTickEvents.END_LEVEL_TICK.register { level ->
            synchronized(queuedForRemoval) {
                for (gameMarker in queuedForRemoval) {
                    gameMarker.remove()
                    this.trackedGameMarkers.remove(gameMarker)
                }

                queuedForRemoval.clear()
            }

            synchronized(gameMarkers) {
                for (gameMarker in gameMarkers) {
                    if (gameMarker.entity.level() == level) {
                        // Forcefully mark the game marker as unloaded if the entity is removed
                        if (!gameMarker.isUnloaded && gameMarker.entity.isRemoved) {
                            gameMarker.entityUnloaded()
                            continue
                        }

                        gameMarker.tick()
                    }
                }
            }
        }
    }

    /**
     * Creates a game marker at the specified position with the data provided.
     */
    fun <M : GameMarker<D>, D : Any> create(type: GameMarkerType<M, D>, data: D, level: ServerLevel, pos: Vec3): M {
        val marker = EntityTypes.MARKER.create(level, EntitySpawnReason.TRIGGERED)
            ?: throw IllegalStateException("Failed to load marker at ${level.dimension()}/$pos!")

        marker.snapTo(pos)
        marker.customData = marker.customData.update { tag ->
            tag.store("type", TYPE_REGISTRY.byNameCodec(), type)
            tag.store(type.dataCodec, data)
        }

        level.addFreshEntity(marker)

        val gameMarker = type.initializer.invoke(type, marker, data)
        trackedGameMarkers.add(gameMarker)

        return gameMarker
    }

    /**
     * Used for when we want to remove a game marker.
     */
    fun remove(gameMarker: GameMarker<*>) {
        this.queuedForRemoval.add(gameMarker)
    }

    /**
     * Refreshes all game markers, first removing them from the backing list, then reloading any loaded marker entities as a game marker.
     */
    fun refreshGameMarkers(level: ServerLevel? = null) {
        val markersToUnload = synchronized(this.gameMarkers) { this.gameMarkers.filter { (level != null && it.entity.level() == level) || level == null } }

        for (marker in markersToUnload) {
            marker.entityUnloaded()
        }

        this.trackedGameMarkers.removeAll(markersToUnload)

        if (level != null) {
            loadNewGameMarkers(level)
        } else {
            loadNewGameMarkers()
        }
    }

    fun refreshGameMarker(entity: Entity) {
        val markerToUnload = this.getMarkerOfEntity(entity) ?: return
        markerToUnload.entityUnloaded()
        this.trackedGameMarkers.remove(markerToUnload)

        if (gameMarkerEntityPredicate.test(entity) && !entity.customData.isEmpty) {
            synchronized(gameMarkers) {
                if (gameMarkers.any { it.entity.uuid == entity.uuid })
                    return
            }

            tryLoadMarker<GameMarker<Any>, Any>(entity, entity.level() as ServerLevel)
        }
    }

    fun loadNewGameMarkers(): Pair<List<GameMarker<*>>, Int> {
        val loadedMarkers = mutableListOf<GameMarker<*>>()
        var totalUnloaded = 0

        for (level in GameMaster.server.allLevels) {
            val loaded = this.loadNewGameMarkers(level)
            loadedMarkers += loaded.first
            totalUnloaded += loaded.second
        }

        return loadedMarkers to totalUnloaded
    }

    fun loadNewGameMarkers(level: ServerLevel): Pair<List<GameMarker<*>>, Int> {
        val loadedMarkers = mutableListOf<GameMarker<*>>()
        var totalUnloaded = 0

        for (entity in level.allEntities) {
            if (gameMarkerEntityPredicate.test(entity) && !entity.customData.isEmpty) {
                synchronized(gameMarkers) {
                    if (gameMarkers.any { it.entity.uuid == entity.uuid })
                        continue
                }

                val loaded = tryLoadMarker<GameMarker<Any>, Any>(entity, level)

                if (loaded != null) {
                    loadedMarkers += loaded
                } else {
                    totalUnloaded++
                }
            }
        }

        return loadedMarkers to totalUnloaded
    }

    /**
     * Gets all game markers that match a specific type.
     */
    fun <M : GameMarker<D>, D : Any> getMarkersByType(type: GameMarkerType<M, D>): Collection<M> {
        synchronized(this.gameMarkers) {
            return this.gameMarkers.filter { it.type === type } as Collection<M>
        }
    }

    fun <M : GameMarker<D>, D : Any> getMarkersByClass(clazz: Class<out M>): Collection<M> {
        synchronized(this.gameMarkers) {
            return this.gameMarkers.filter { clazz.isAssignableFrom(it.javaClass) } as Collection<M>
        }
    }

    fun isGameMarker(entity: Entity): Boolean {
        return synchronized(this.gameMarkers) {
            this.gameMarkers.any { it.entity.uuid == entity.uuid }
        }
    }

    fun getMarkerByUUID(uuid: UUID): GameMarker<*>? {
        return synchronized(this.gameMarkers) {
            this.gameMarkers.firstOrNull { it.entity.uuid == uuid }
        }
    }

    fun getMarkerOfEntity(entity: Entity): GameMarker<*>? {
        return synchronized(this.gameMarkers) {
            this.gameMarkers.firstOrNull { it.entity.uuid == entity.uuid }
        }
    }

    private fun <M : GameMarker<D>, D : Any> tryLoadMarker(marker: Entity, level: ServerLevel): M? {
        synchronized(gameMarkers) {
            if (gameMarkers.any { it.entity.uuid == marker.uuid })
                return gameMarkers.first { it.entity.uuid == marker.uuid } as M
        }

        val data = marker.customData.copyTag()

        val type = (data.read("type", TYPE_REGISTRY.byNameCodec()).orElse(null)) as? GameMarkerType<M, D>
        if (type == null) {
            GameMaster.logger.error("Failed to load game marker located at ${level.dimension().identifier()}/${marker.position()}!")

            return null
        }

        val typeId = TYPE_REGISTRY.getKey(type)

        // Now to load the game marker.
        try {
            val data = data.read(type.dataCodec).orElseThrow()

            val gameMarker = type.initializer.invoke(type, marker, data)
            gameMarker.entityLoaded()
            trackedGameMarkers.add(gameMarker)

            return gameMarker
        } catch (e: Throwable) {
            GameMaster.logger.error("Failed to initialize game marker with type $typeId, located at ${level.dimension().identifier()}/${marker.position()}!")
            e.printStackTrace()
        }

        return null
    }

    fun init() {}
}
