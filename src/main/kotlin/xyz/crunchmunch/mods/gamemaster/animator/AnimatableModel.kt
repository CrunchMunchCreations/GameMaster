package xyz.crunchmunch.mods.gamemaster.animator

import com.google.common.collect.Queues
import com.mojang.math.Transformation
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec2
import net.minecraft.world.phys.Vec3
import org.joml.*
import xyz.crunchmunch.mods.gamemaster.animator.animation.Animation
import xyz.crunchmunch.mods.gamemaster.animator.animation.AnimationState
import xyz.crunchmunch.mods.gamemaster.animator.animation.LoopType
import xyz.crunchmunch.mods.gamemaster.animator.animation.MultiAnimationDefinition
import xyz.crunchmunch.mods.gamemaster.animator.util.InterpolatingTransforms
import xyz.crunchmunch.mods.gamemaster.animator.util.InterpolatingVector3f
import xyz.crunchmunch.mods.gamemaster.utils.*
import java.util.*

open class AnimatableModel(
    val model: ModelDefinition, val animations: MultiAnimationDefinition,
    val level: ServerLevel,
) {
    val modelKey: ResourceKey<ModelDefinition> = this.level.registryAccess().lookupOrThrow(AnimatableManager.MODEL_REGISTRY_KEY).getResourceKey(model).orElseThrow()
    val animationsKey: ResourceKey<MultiAnimationDefinition> = this.level.registryAccess().lookupOrThrow(AnimatableManager.ANIMATION_REGISTRY_KEY).getResourceKey(animations).orElseThrow()

    lateinit var rootDisplay: Display
        private set
    lateinit var idToDisplayMapping: Map<String, Display>
        private set
    val initialPositions: Map<String, Vector3f> = this.model.collectAllParts()
        .associate { it.id to it.origin.copy() }

    var currentState = AnimationState.STOPPED
        private set

    var currentAnimation: Animation? = null
        private set

    val queuedAnimations: Queue<Animation> = Queues.newArrayDeque()

    private var currentTick = 0

    private var cachedX = 0.0
    private var cachedY = 0.0
    private var cachedZ = 0.0
    private var cachedYaw = 0f
    private var cachedPitch = 0f

    var offsetPos: Vec3 = Vec3.ZERO

    open fun isEntityLoaded(): Boolean {
        return ::rootDisplay.isInitialized && !this.rootDisplay.isRemoved
    }

    open fun isEntityInitialized(): Boolean {
        return ::rootDisplay.isInitialized
    }

    fun getPartById(id: String): Display? {
        return this.idToDisplayMapping[id]
    }

    open fun createNew(pos: Vec3, rootDisplay: Display = EntityTypes.TEXT_DISPLAY.create(this.level, EntitySpawnReason.TRIGGERED)
        ?: throw IllegalStateException("Failed to load root display!")
    ) {
        this.loadFromRoot(rootDisplay)

        this.rootDisplay.absSnapTo(pos, this.rootDisplay.yRot, this.rootDisplay.xRot)
        this.rootDisplay.setAttached(AnimatorAttachments.MODEL_KEY, this.modelKey)
        this.rootDisplay.setAttached(AnimatorAttachments.ANIMATIONS_KEY, this.animationsKey)

        this.idToDisplayMapping = this.recursiveLoadParts(model.parts, this.rootDisplay).apply {
            this["root"] = this@AnimatableModel.rootDisplay
        }

        this.level.addFreshEntity(this.rootDisplay)
    }

    open fun loadFromExisting(root: Display) {
        this.loadFromRoot(root)

        this.idToDisplayMapping = this.recursiveLoadExistingParts(root).apply {
            this["root"] = root
        }
    }

    private fun loadFromRoot(root: Display) {
        root.width = 1f
        root.height = 1f
        root.shadowRadius = 0.5f
        this.rootDisplay = root

        this.cachedX = root.x
        this.cachedY = root.y
        this.cachedZ = root.z
        this.cachedYaw = root.yRot
        this.cachedPitch = root.xRot

//        println("${this.modelKey}: has rotations: ${root.hasAttached(AnimatorAttachments.ANIMATABLE_ROTATIONS)}, ${root.getAttached(AnimatorAttachments.ANIMATABLE_ROTATIONS)}")
//        if (root.hasAttached(AnimatorAttachments.ANIMATABLE_ROTATIONS)) {
//            val rotations = root.getAttachedOrCreate(AnimatorAttachments.ANIMATABLE_ROTATIONS)
//            root.yRot = rotations.y
//            root.xRot = rotations.x
//        }
    }

    fun queueAnimationIfNonePlaying(id: String) {
        if (this.currentAnimation == null)
            this.queueAnimation(id)
    }

    fun queueAnimation(id: String) {
        this.queueAnimation(this.animations.animations[id]!!)
    }

    fun queueAnimation(animation: Animation) {
        this.queuedAnimations.add(animation)
    }

    fun queueAnimationOnce(id: String) {
        this.queueAnimationOnce(this.animations.animations[id]!!)
    }

    fun queueAnimationOnce(animation: Animation) {
        if (!this.queuedAnimations.contains(animation) && this.currentAnimation != animation)
            this.queueAnimation(animation)
    }

    fun overrideAnimation(id: String) {
        this.overrideAnimation(this.animations.animations[id]!!)
    }

    fun overrideAnimation(animation: Animation) {
        if (this.currentAnimation != animation) {
            this.stopAnimation()
            this.queueAnimation(animation)
        }
    }

    fun stopAnimation() {
        this.currentState = AnimationState.STOPPED
    }

    open fun tick(forceUpdate: Boolean = false) {
        val animation = this.currentAnimation
        var hasChanged = forceUpdate

        // If the rotation was updated externally, make sure to handle that.
        if (this.cachedYaw != this.rootDisplay.yRot || cachedPitch != this.rootDisplay.xRot) {
            hasChanged = true
//            println("${this.modelKey}: we fucking updated, why? (original: ${this.cachedYaw}, ${this.cachedPitch}), (current: ${this.rootDisplay.yRot}, ${this.rootDisplay.xRot}), prev: ${this.rootDisplay.getAttached(AnimatorAttachments.ANIMATABLE_ROTATIONS)}")
            this.cachedYaw = this.rootDisplay.yRot
            this.cachedPitch = this.rootDisplay.xRot
            this.rootDisplay.setAttached(AnimatorAttachments.ANIMATABLE_ROTATIONS, Vec2(this.cachedPitch, this.cachedYaw))
        }

        if (animation != null) {
            // Animation playing
            when (this.currentState) {
                AnimationState.PLAYING -> {
                    if (this.currentTick <= animation.maxLength) {
                        val parts = animation.getPartsAfterTick(currentTick)

                        // First pass, calculate the initial animation transforms
                        for ((id, pair) in parts) {
                            val (endTick, posRotScale) = pair
                            val display = this.idToDisplayMapping[id] ?: continue

                            infix fun Optional<Vector3fc>.neq(attached: InterpolatingVector3f?): Boolean {
                                return this.isPresent && (this.orElseThrow() != attached?.current || endTick != attached?.endTick)
                            }

                            val transforms = display.getAttachedOrCreate(AnimatorAttachments.LOCAL_TRANSFORMS)
                            if (posRotScale.position neq transforms.translation
                                || posRotScale.rotation neq transforms.rotation
                                || posRotScale.scale neq transforms.scale
                            ) {
                                hasChanged = true
                                display.setAttached(AnimatorAttachments.LOCAL_TRANSFORMS, transforms.update(posRotScale, currentTick, endTick))
                            }
                        }
                    } else {
                        // Loop back the animation if we can.
                        when (animation.loop) {
                            LoopType.LOOP -> {
                                if (this.queuedAnimations.isEmpty()) {
                                    this.queueAnimation(animation)
                                }
                            }

                            LoopType.PLAY_ONCE -> {
                                this.resetTransforms()
                            }

                            LoopType.HOLD_ON_LAST_FRAME -> {}
                        }

                        this.currentState = AnimationState.TRANSITIONING
                        this.currentTick = 0

                        this.tick(true)
                        return
                    }
                }

                AnimationState.TRANSITIONING -> {
                    if (this.currentTick >= animation.loopDelay) {
                        if (this.queuedAnimations.isNotEmpty()) {
                            this.currentAnimation = this.queuedAnimations.poll()
                            this.currentState = AnimationState.PLAYING

                            this.currentTick = 0
                            this.tick()
                            return
                        } else {
                            this.currentAnimation = null
                            this.currentState = AnimationState.STOPPED
                        }

                        this.currentTick = 0
                    }
                }

                AnimationState.STOPPED -> {
                    this.currentAnimation = null
                    this.currentTick = 0

                    this.resetTransforms()
                }
            }
        } else {
            if (this.currentState != AnimationState.STOPPED) {
                this.currentState = AnimationState.STOPPED
                this.currentTick = 0
            }

            if (this.queuedAnimations.isNotEmpty()) {
                this.currentAnimation = this.queuedAnimations.poll()
                this.currentState = AnimationState.PLAYING
                this.currentTick = 0
            }
        }

        if (!hasChanged) {
            for (display in this.idToDisplayMapping.values) {
                if (InterpolatingVector3f.requiresUpdate(currentTick, display.getAttachedOrCreate(AnimatorAttachments.LOCAL_TRANSFORMS))) {
                    hasChanged = true
                    break
                }

                if (display.getAttachedOrCreate(AnimatorAttachments.OFFSET_ROTATIONS) != display.getAttachedOrCreate(AnimatorAttachments.PREV_OFFSET_ROTATIONS)) {
                    display.setAttached(AnimatorAttachments.PREV_OFFSET_ROTATIONS, display.getAttachedOrCreate(AnimatorAttachments.OFFSET_ROTATIONS))
                    hasChanged = true
                }
            }
        }

        // Handle passenger offset stuff, so these guys actually get placed correctly.
        if (this.rootDisplay.isPassenger) {
            val vehicle = this.rootDisplay.vehicle
            if (vehicle != null) {
                val offsetPos = vehicle.getPassengerRidingPosition(this.rootDisplay).subtract(vehicle.position())
                if (offsetPos != this.offsetPos) {
                    this.offsetPos = offsetPos
                    hasChanged = true
                }
            }
        } else if (this.offsetPos != Vec3.ZERO) {
            this.offsetPos = Vec3.ZERO
            hasChanged = true
        }

        // Second pass, apply to all things down the chain
        // Only actually handle this if anything did animate.
        if (hasChanged) {
            val rescale = this.rootDisplay.getAttachedOrCreate(AnimatorAttachments.RESCALE)

            val transforms = this.rootDisplay.getAttachedOrCreate(AnimatorAttachments.LOCAL_TRANSFORMS)
            val (translation, rotation, scale) = transforms

            val estimatedEndTick = transforms.estimateEndTick(currentTick)
            val remainingDuration = estimatedEndTick - currentTick

            val matrixStack = Matrix4fStack(this.idToDisplayMapping.size).apply {
                translate(-offsetPos.toVector3f())
                translate(translation.get(estimatedEndTick))
                scale(scale.get(estimatedEndTick))
                scale(rescale)
                rotateZYX((rotation.get(estimatedEndTick) + Vector3f(rootDisplay.xRot, -rootDisplay.yRot, 0f)) * Mth.DEG_TO_RAD)
            }

            recursiveAnimateHierarchy(this.rootDisplay, currentTick, matrixStack, estimatedEndTick)

            // We have to handle translation and rotation here slightly differently, because we're the root.
            this.rootDisplay.posRotInterpolationDuration = remainingDuration
            this.rootDisplay.transformationInterpolationDelay = 0
            this.rootDisplay.transformationInterpolationDuration = remainingDuration
            this.rootDisplay.translation = -offsetPos.toVector3f() + translation.get(estimatedEndTick)
            this.rootDisplay.yRot = cachedYaw + rotation.get(estimatedEndTick).y()
            this.rootDisplay.xRot = cachedPitch + rotation.get(estimatedEndTick).x()
        }

        if (this.currentState != AnimationState.STOPPED) {
            this.currentTick++
        }
    }

    open fun remove(includeRoot: Boolean = true) {
        if (!this::rootDisplay.isInitialized)
            return

        val list = collectEntitiesForRemoval(this.rootDisplay)
        for (entity in list) {
            if (includeRoot || entity != this.rootDisplay) {
                entity.stopRiding()
                entity.remove(Entity.RemovalReason.DISCARDED)
            }
        }
    }

    protected open fun collectEntitiesForRemoval(entity: Entity): MutableList<Entity> {
        val list = mutableListOf<Entity>()
        for (e in entity.passengers) {
            list.addAll(collectEntitiesForRemoval(e))
        }

        list.add(entity)
        return list
    }

    fun resetTransforms() {
        for ((id, display) in this.idToDisplayMapping) {
            display.transformationInterpolationDuration = 0
            display.transformationInterpolationDelay = 0
            display.translation = this.initialPositions[id] ?: Vector3f()
            if (id == "root")
                display.translation = -this.offsetPos.toVector3f() + display.translation
            display.leftRotation = Quaternionf()
            display.scale = Vector3f(display.getAttachedOrElse(AnimatorAttachments.RESCALE, 1f))

            display.removeAttached(AnimatorAttachments.LOCAL_TRANSFORMS)
        }
    }

    private fun estimateEndTick(currentTick: Int, current: InterpolatingTransforms, parentEstimatedEndTick: Int): Int {
        val currentEstimated = current.estimateEndTick(currentTick)
        if (currentEstimated != currentTick)
            return currentEstimated

        return parentEstimatedEndTick
    }

    protected open fun recursiveAnimateHierarchy(part: Display, currentTick: Int, matrixStack: Matrix4fStack, parentEstimatedEndTick: Int) {
        for (entity in part.passengers) {
            if (entity !is Display)
                continue

            if (!idToDisplayMapping.containsValue(entity))
                continue

            val partId = entity.getAttachedOrThrow(AnimatorAttachments.MODEL_PART_ID)

            val localTransforms = entity.getAttachedOrCreate(AnimatorAttachments.LOCAL_TRANSFORMS)
            val rescale = entity.getAttachedOrCreate(AnimatorAttachments.RESCALE)
            val offsetRotations = entity.getAttachedOrCreate(AnimatorAttachments.OFFSET_ROTATIONS)

            val estimatedEndTick = estimateEndTick(currentTick, localTransforms, parentEstimatedEndTick)
            val remainingDuration = estimatedEndTick - currentTick

            val (localTranslation, localRotation, localScale) = localTransforms

            matrixStack.pushMatrix()

            val translation = localTranslation.get(estimatedEndTick) * POS_INVERT

            matrixStack.translate((this.initialPositions[partId] ?: Vector3f()))
            matrixStack.scale(rescale)
            matrixStack.translate(translation / rescale)

            matrixStack.rotateZYX(localRotation.get(estimatedEndTick) * ROT_INVERT * Mth.DEG_TO_RAD)
            matrixStack.rotateZYX(offsetRotations * Mth.DEG_TO_RAD)
            matrixStack.scale(localScale.get(estimatedEndTick))

            /*Gizmos.billboardText("${localRotation.x()} ${localRotation.y()} ${localRotation.z()}", entity.position().add(Vec3(matrixStack.getTranslation(Vector3f()))), TextGizmo.Style.whiteAndCentered().withScale(0.25f))
                .persistForMillis(100)
                .setAlwaysOnTop()*/

            val transformation = Transformation(matrixStack.get(Matrix4f()))

            if (
                transformation.translation() != entity.translation || transformation.leftRotation() != entity.leftRotation
                || transformation.rightRotation() != entity.rightRotation || transformation.scale() != entity.scale
            ) {
                entity.transformationInterpolationDelay = 0
                entity.transformationInterpolationDuration = remainingDuration
                entity.setTransformation(transformation)
            }

            matrixStack.popMatrix()

            matrixStack.pushMatrix()
            matrixStack.translate((this.initialPositions[partId] ?: Vector3f()))
//            matrixStack.scale(rescale)
            matrixStack.translate(translation)
            matrixStack.rotateZYX(localRotation.get(estimatedEndTick) * ROT_INVERT * Mth.DEG_TO_RAD)
            matrixStack.rotateZYX(offsetRotations * Mth.DEG_TO_RAD)
            matrixStack.translate((this.initialPositions[partId] ?: Vector3f()) * -1f)
            matrixStack.scale(localScale.get(estimatedEndTick))
//            matrixStack.scale(1f / rescale)

            this.recursiveAnimateHierarchy(entity, currentTick, matrixStack, estimatedEndTick)

            matrixStack.popMatrix()
        }
    }

    protected open fun recursiveLoadParts(parts: List<ModelDefinition.ModelPart>, parent: Display): MutableMap<String, Display> {
        val displays = mutableMapOf<String, Display>()

        for (part in parts) {
            val display = EntityTypes.ITEM_DISPLAY.create(this.level, EntitySpawnReason.TRIGGERED)
                ?: throw IllegalStateException("Failed to load child display for ID ${part.id}!")
            display.snapTo(parent.position().add(part.origin.x.toDouble(), part.origin.y.toDouble(), part.origin.z.toDouble()))
            display.startRiding(parent, true, false)
            display.translation = part.origin.copy()
            display.scale = Vector3f(part.rescale)
            display.setAttached(AnimatorAttachments.MODEL_PART_ID, part.id)
            display.setAttached(AnimatorAttachments.MODEL_KEY, this.modelKey)
            display.setAttached(AnimatorAttachments.RESCALE, part.rescale)
            display.itemTransform = part.display

            val definition = model.definitions[part.id]
            if (definition != null) {
                display.itemStack = ItemStack(definition.item, 1).apply {
                    this.itemModel = definition.model.orElse(null)
                }
            }

            displays[part.id] = display
            displays.putAll(this.recursiveLoadParts(part.children, display))
            display.width = 1f
            display.height = 1f

            this.level.addFreshEntity(display)
        }

        return displays
    }

    protected open fun recursiveLoadExistingParts(parent: Display): MutableMap<String, Display> {
        val displays = mutableMapOf<String, Display>()

        for (entity in parent.passengers) {
            if (entity is Display && entity.hasAttached(AnimatorAttachments.MODEL_KEY) && entity.hasAttached(AnimatorAttachments.MODEL_PART_ID)) {
                if (entity.getAttached(AnimatorAttachments.MODEL_KEY) != modelKey)
                    continue

                val partId = entity.getAttachedOrThrow(AnimatorAttachments.MODEL_PART_ID)
                displays[partId] = entity
                displays.putAll(this.recursiveLoadExistingParts(entity))

                entity.width = 1f
                entity.height = 1f
            }
        }

        return displays
    }

    companion object {
        private val POS_INVERT = Vector3f(1f, 1f, -1f)
        private val ROT_INVERT = Vector3f(1f, -1f, -1f)
    }
}
