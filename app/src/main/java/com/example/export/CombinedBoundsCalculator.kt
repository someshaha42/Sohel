package com.example.export

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import com.example.data.LayerEffectsHelper
import com.example.data.LayerTransformMatrix
import com.example.fonts.FontRenderEngine
import com.example.model.EditorLayer
import com.example.model.EmbossStyleType
import com.example.model.GlowStyleType
import com.example.model.GroupLayer
import com.example.model.ImageCropShape
import com.example.model.ImageLayer
import com.example.model.LayerAccentMode
import com.example.model.LayerBlendMode
import com.example.model.LayerEffectStyle
import com.example.model.ProjectDocument
import com.example.model.ShadowStyleType
import com.example.model.TextLayer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class WorldRect(
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float
) {
    val width: Float get() = (maxX - minX).coerceAtLeast(0f)
    val height: Float get() = (maxY - minY).coerceAtLeast(0f)
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerY: Float get() = (minY + maxY) * 0.5f
    val isValid: Boolean get() = maxX > minX && maxY > minY

    fun union(other: WorldRect): WorldRect {
        if (!other.isValid) return this
        if (!isValid) return other
        return WorldRect(
            minX = min(minX, other.minX),
            minY = min(minY, other.minY),
            maxX = max(maxX, other.maxX),
            maxY = max(maxY, other.maxY)
        )
    }

    fun expand(pad: Float): WorldRect = if (!isValid || pad <= 0f) this else WorldRect(
        minX = minX - pad,
        minY = minY - pad,
        maxX = maxX + pad,
        maxY = maxY + pad
    )

    fun expand(padL: Float, padT: Float, padR: Float, padB: Float): WorldRect = if (!isValid) this else WorldRect(
        minX = minX - padL.coerceAtLeast(0f),
        minY = minY - padT.coerceAtLeast(0f),
        maxX = maxX + padR.coerceAtLeast(0f),
        maxY = maxY + padB.coerceAtLeast(0f)
    )

    fun intersects(other: WorldRect): Boolean {
        if (!isValid || !other.isValid) return false
        return minX < other.maxX && maxX > other.minX && minY < other.maxY && maxY > other.minY
    }

    companion object {
        val EMPTY = WorldRect(0f, 0f, 0f, 0f)
    }
}

data class WorldReferenceSpace(
    val worldW: Float,
    val worldH: Float,
    val baseUnit: Float,
    val resolutionFactor: Float
) {
    companion object {
        fun fromAspectRatio(viewportAspectRatio: Float): WorldReferenceSpace {
            val vpRatio = viewportAspectRatio.coerceIn(0.2f, 5f)
            val worldW = if (vpRatio >= 1f) 360f * vpRatio else 360f
            val worldH = if (vpRatio >= 1f) 360f else 360f / vpRatio
            return WorldReferenceSpace(
                worldW = worldW,
                worldH = worldH,
                baseUnit = min(worldW, worldH),
                resolutionFactor = worldW / 360f
            )
        }
    }
}

data class TopLevelLayerBounds(
    val layer: EditorLayer,
    val worldBounds: WorldRect
)

data class CombinedBoundsResult(
    val worldSpace: WorldReferenceSpace,
    val combinedBounds: WorldRect,
    val topLevelBounds: List<TopLevelLayerBounds>
)

/**
 * Computes the exact canvas-independent union bounding box across all visible objects
 * in a [ProjectDocument] by transforming each object's selection area & visual effect bounds
 * through its full affine, crop, 3D, corner-pin, puppet-mesh, and group hierarchy.
 *
 * Workspace margins and canvas borders are never used to clamp or pad output coordinates.
 */
object CombinedBoundsCalculator {

    data class EffectPadding(
        val left: Float = 0f,
        val top: Float = 0f,
        val right: Float = 0f,
        val bottom: Float = 0f
    ) {
        val hasPadding: Boolean get() = left > 0f || top > 0f || right > 0f || bottom > 0f
    }

    fun calculate(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        viewportAspectRatio: Float,
        imageSizeProvider: (ImageLayer) -> Pair<Int, Int>,
        opaqueScanProvider: (ImageLayer) -> RectF? = { null }
    ): CombinedBoundsResult {
        val world = WorldReferenceSpace.fromAspectRatio(viewportAspectRatio)
        val entries = mutableListOf<TopLevelLayerBounds>()
        var combined = WorldRect.EMPTY

        for (layer in document.layers) {
            if (!layer.visible) continue
            val layerBounds = computeLayerWorldBounds(
                layer = layer,
                document = document,
                fontRenderEngine = fontRenderEngine,
                world = world,
                parentMatrix = Matrix(),
                isNestedInGroup = false,
                parentScale = 1f,
                imageSizeProvider = imageSizeProvider,
                opaqueScanProvider = opaqueScanProvider
            )
            if (layerBounds.isValid) {
                entries.add(TopLevelLayerBounds(layer, layerBounds))
                combined = combined.union(layerBounds)
            }
        }

        return CombinedBoundsResult(
            worldSpace = world,
            combinedBounds = combined,
            topLevelBounds = entries
        )
    }

    fun computeLayerWorldBounds(
        layer: EditorLayer,
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        world: WorldReferenceSpace,
        parentMatrix: Matrix,
        isNestedInGroup: Boolean,
        parentScale: Float,
        imageSizeProvider: (ImageLayer) -> Pair<Int, Int>,
        opaqueScanProvider: (ImageLayer) -> RectF?
    ): WorldRect {
        if (!layer.visible) return WorldRect.EMPTY

        val layerMatrix = Matrix(parentMatrix)
        val cx = if (isNestedInGroup) world.worldW * layer.offsetXNorm else world.worldW * (0.5f + layer.offsetXNorm)
        val cy = if (isNestedInGroup) world.worldH * layer.offsetYNorm else world.worldH * (0.5f + layer.offsetYNorm)
        layerMatrix.preTranslate(cx, cy)
        layerMatrix.preRotate(layer.rotationDeg)
        layerMatrix.preScale(
            layer.scale * layer.stretchX * if (layer.flipHorizontal) -1f else 1f,
            layer.scale * layer.stretchY * if (layer.flipVertical) -1f else 1f
        )

        val cumulativeScale = (layer.scale * parentScale).coerceAtLeast(0.05f)

        return when (layer) {
            is GroupLayer -> {
                if (!hasVisibleLeafDescendant(layer)) return WorldRect.EMPTY
                val requiresOffscreen = !layer.effectiveCornerPin.isIdentity() ||
                    !layer.transform3D.isIdentity() ||
                    !layer.effectiveLiveCrop.isFull() ||
                    layer.blendMode != LayerBlendMode.NORMAL ||
                    layer.fillStyle.hasFill() ||
                    layer.effectStyle.hasEffects()

                if (!requiresOffscreen) {
                    var groupUnion = WorldRect.EMPTY
                    for (child in layer.children) {
                        val cb = computeLayerWorldBounds(
                            layer = child,
                            document = document,
                            fontRenderEngine = fontRenderEngine,
                            world = world,
                            parentMatrix = layerMatrix,
                            isNestedInGroup = true,
                            parentScale = cumulativeScale,
                            imageSizeProvider = imageSizeProvider,
                            opaqueScanProvider = opaqueScanProvider
                        )
                        groupUnion = groupUnion.union(cb)
                    }
                    groupUnion
                } else {
                    val boxPx = (world.baseUnit * 0.64f).coerceAtLeast(24f)
                    val halfOffscreenCap = boxPx * 1.1f
                    // Compute children bounds in group-local coordinates (centered at 0,0)
                    var localChildren = WorldRect.EMPTY
                    val identityM = Matrix()
                    for (child in layer.children) {
                        val cb = computeLayerWorldBounds(
                            layer = child,
                            document = document,
                            fontRenderEngine = fontRenderEngine,
                            world = world,
                            parentMatrix = identityM,
                            isNestedInGroup = true,
                            parentScale = cumulativeScale,
                            imageSizeProvider = imageSizeProvider,
                            opaqueScanProvider = opaqueScanProvider
                        )
                        localChildren = localChildren.union(cb)
                    }
                    val nomRect = WorldRect(-boxPx * 0.5f, -boxPx * 0.5f, boxPx * 0.5f, boxPx * 0.5f)
                    val clampedChild = if (localChildren.isValid) {
                        WorldRect(
                            minX = localChildren.minX.coerceIn(-halfOffscreenCap, halfOffscreenCap),
                            minY = localChildren.minY.coerceIn(-halfOffscreenCap, halfOffscreenCap),
                            maxX = localChildren.maxX.coerceIn(-halfOffscreenCap, halfOffscreenCap),
                            maxY = localChildren.maxY.coerceIn(-halfOffscreenCap, halfOffscreenCap)
                        )
                    } else nomRect

                    val activeLocal = nomRect.union(clampedChild)
                    val bleed = computeRasterEffectPadding(layer.effectStyle, world.resolutionFactor)
                    val paddedLocal = if (layer.effectiveLiveCrop.isFull()) {
                        activeLocal.expand(bleed.left, bleed.top, bleed.right, bleed.bottom)
                    } else {
                        activeLocal
                    }

                    mapLocalRectThroughWarpAndMatrix(
                        localCenterRect = paddedLocal,
                        boxW = boxPx,
                        boxH = boxPx,
                        transform3D = layer.transform3D,
                        cornerPin = layer.effectiveCornerPin,
                        liveCrop = layer.effectiveLiveCrop,
                        worldMatrix = layerMatrix
                    )
                }
            }

            is ImageLayer -> {
                val (rawW, rawH) = imageSizeProvider(layer)
                if (rawW <= 0 || rawH <= 0) return WorldRect.EMPTY
                val cropNorm = layer.crop.normalized()
                val srcW = ((cropNorm.right - cropNorm.left) * rawW).roundToInt().coerceAtLeast(1)
                val srcH = ((cropNorm.bottom - cropNorm.top) * rawH).roundToInt().coerceAtLeast(1)
                val imgRatio = srcW.toFloat() / srcH.toFloat()
                val drawW = if (imgRatio >= 1f) world.baseUnit * 0.85f else world.baseUnit * 0.85f * imgRatio
                val drawH = if (imgRatio >= 1f) world.baseUnit * 0.85f / imgRatio else world.baseUnit * 0.85f

                val tightNorm = opaqueScanProvider(layer) ?: RectF(0f, 0f, 1f, 1f)
                val effNorm = intersectContentWithLiveCrop(tightNorm, layer.effectiveLiveCrop)
                val localCenterRect = WorldRect(
                    minX = (effNorm.left - 0.5f) * drawW,
                    minY = (effNorm.top - 0.5f) * drawH,
                    maxX = (effNorm.right - 0.5f) * drawW,
                    maxY = (effNorm.bottom - 0.5f) * drawH
                )
                val bleed = computeRasterEffectPadding(layer.effectStyle, world.resolutionFactor)
                val withEffects = if (layer.effectiveLiveCrop.isFull()) {
                    localCenterRect.expand(bleed.left, bleed.top, bleed.right, bleed.bottom)
                } else {
                    localCenterRect
                }

                mapLocalRectThroughWarpAndMatrix(
                    localCenterRect = withEffects,
                    boxW = drawW,
                    boxH = drawH,
                    transform3D = layer.transform3D,
                    cornerPin = layer.effectiveCornerPin,
                    liveCrop = layer.effectiveLiveCrop,
                    worldMatrix = layerMatrix
                )
            }

            is TextLayer -> {
                if (layer.text.isEmpty()) return WorldRect.EMPTY
                val effPx = layer.fontSizeSp * world.resolutionFactor
                val maxBoxW = (world.worldW * 0.92f).coerceAtLeast(64f)
                val exactWrapWpx = layer.wrapWidthNorm?.let { (it * world.worldW).coerceIn(24f, maxBoxW) }
                val measured = fontRenderEngine.measureTextLayerBounds(
                    layer = layer,
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    emojiSourceMode = document.emojiSourceMode,
                    appEmojiFontId = document.appEmojiFontId,
                    exactWrapWidthPx = exactWrapWpx
                )
                val boxW = measured.widthPx.coerceAtLeast(24f)
                val boxH = measured.heightPx.coerceAtLeast(24f)

                val effNorm = intersectContentWithLiveCrop(RectF(0f, 0f, 1f, 1f), layer.effectiveLiveCrop)
                val baseLocal = WorldRect(
                    minX = (effNorm.left - 0.5f) * boxW,
                    minY = (effNorm.top - 0.5f) * boxH,
                    maxX = (effNorm.right - 0.5f) * boxW,
                    maxY = (effNorm.bottom - 0.5f) * boxH
                )
                val textBleed = computeTextExtraEffectPadding(layer, effPx)
                val withEffects = if (layer.effectiveLiveCrop.isFull()) {
                    baseLocal.expand(textBleed.left, textBleed.top, textBleed.right, textBleed.bottom)
                } else {
                    baseLocal
                }

                mapLocalRectThroughWarpAndMatrix(
                    localCenterRect = withEffects,
                    boxW = boxW,
                    boxH = boxH,
                    transform3D = layer.transform3D,
                    cornerPin = layer.effectiveCornerPin,
                    liveCrop = layer.effectiveLiveCrop,
                    worldMatrix = layerMatrix
                )
            }
        }
    }

    private fun hasVisibleLeafDescendant(layer: EditorLayer): Boolean {
        if (!layer.visible) return false
        return when (layer) {
            is GroupLayer -> layer.children.any { hasVisibleLeafDescendant(it) }
            is TextLayer -> layer.text.isNotEmpty()
            is ImageLayer -> true
        }
    }

    private fun intersectContentWithLiveCrop(
        contentNorm: RectF,
        liveCrop: com.example.model.ImageCropRect
    ): RectF {
        if (liveCrop.isFull()) return contentNorm
        val lc = liveCrop.normalized()
        val l = max(contentNorm.left, lc.left)
        val t = max(contentNorm.top, lc.top)
        val r = min(contentNorm.right, lc.right)
        val b = min(contentNorm.bottom, lc.bottom)
        return if (r > l + 0.01f && b > t + 0.01f) {
            RectF(l, t, r, b)
        } else {
            RectF(lc.left, lc.top, lc.right, lc.bottom)
        }
    }

    private fun computeRasterEffectPadding(
        effectStyle: LayerEffectStyle,
        effectScale: Float
    ): EffectPadding {
        if (!effectStyle.hasEffects()) return EffectPadding()
        val s = effectScale.coerceAtLeast(0.5f)
        val strokePad = if (effectStyle.strokeWidth > 0.05f) (effectStyle.strokeWidth * s * 1.35f) else 0f
        val glowPad = if (effectStyle.glowEnabled && android.graphics.Color.alpha(effectStyle.glowColorArgb.toInt()) > 0) {
            val spreadRatio = effectStyle.glowSpread.coerceIn(0f, 100f) / 100f
            val sizeBase = effectStyle.glowSize.coerceIn(0f, 100f) * 0.72f * s
            val spread = spreadRatio * (max(sizeBase, 12f * s) * 0.65f + 10f * s)
            val blur = (sizeBase * (1f - spreadRatio * 0.25f) + 4f * s).coerceIn(1.5f, 110f)
            spread + blur * 1.45f + 6f
        } else 0f

        val accent = effectStyle.accent
        var l = max(strokePad, glowPad)
        var t = l
        var r = l
        var b = l

        if (accent.isEnabled()) {
            when (accent.mode) {
                LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE -> {
                    val p = accent.outlineWidth * s * 1.45f + 4f
                    l = max(l, p); t = max(t, p); r = max(r, p); b = max(b, p)
                }
                LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> {
                    val p = accent.bgPadding.coerceAtLeast(0f) * s + 6f
                    l = max(l, p); t = max(t, p); r = max(r, p); b = max(b, p)
                }
                LayerAccentMode.SHADOW -> {
                    val dist = (accent.shadowDistance.coerceIn(0f, 200f) / 100f) * 28f * s
                    val blur = when (accent.shadowStyleType) {
                        ShadowStyleType.SOFT_SHADOW -> (accent.shadowBlur.coerceIn(1f, 90f) * 1.8f + 4f) * s
                        else -> accent.shadowBlur.coerceIn(1f, 90f) * s
                    }
                    val rad = Math.toRadians(accent.shadowAngleDeg.toDouble())
                    val stretch = when (accent.shadowStyleType) {
                        ShadowStyleType.LONG_SHADOW -> 2.1f
                        ShadowStyleType.PERSPECTIVE -> 1.35f
                        else -> 1f
                    }
                    val dx = cos(rad).toFloat() * dist * stretch
                    val dy = sin(rad).toFloat() * dist * stretch
                    val blurPad = blur * 1.45f + 6f
                    l = max(l, (-dx).coerceAtLeast(0f) + blurPad)
                    r = max(r, dx.coerceAtLeast(0f) + blurPad)
                    t = max(t, (-dy).coerceAtLeast(0f) + blurPad)
                    b = max(b, dy.coerceAtLeast(0f) + blurPad)
                }
                LayerAccentMode.EMBOSS -> {
                    val isInner = accent.embossStyleType == EmbossStyleType.INNER_EMBOSS ||
                        accent.embossStyleType == EmbossStyleType.INNER_DEBOSS
                    if (!isInner) {
                        val depth = (accent.embossDepth.coerceIn(0f, 200f) / 100f) * 14f * s
                        val p = depth * 1.5f + accent.embossSmoothness.coerceIn(0f, 50f) * s * 1.5f + 6f
                        l = max(l, p); t = max(t, p); r = max(r, p); b = max(b, p)
                    }
                }
                LayerAccentMode.GLOW -> {
                    if (accent.glowStyleType != GlowStyleType.INNER_GLOW) {
                        val intensity = (accent.glowTabIntensity.coerceIn(0f, 200f) / 100f)
                        val blurBase = accent.glowTabBlur.coerceIn(1f, 100f) * s * (0.65f + intensity * 0.6f)
                        val styleMult = when (accent.glowStyleType) {
                            GlowStyleType.NEON_GLOW -> 1.45f
                            GlowStyleType.SOFT_GLOW -> 1.25f
                            else -> 1.0f
                        }
                        val p = blurBase * styleMult * 1.6f + 8f
                        l = max(l, p); t = max(t, p); r = max(r, p); b = max(b, p)
                    }
                }
                LayerAccentMode.THREE_D -> {
                    val depth = accent.threeDDepth.coerceAtLeast(0f) * s
                    val blur = accent.threeDBlur.coerceAtLeast(0f) * s * 1.45f
                    val rad = Math.toRadians(accent.threeDAngleDeg.toDouble())
                    val dx = cos(rad).toFloat() * depth
                    val dy = sin(rad).toFloat() * depth
                    l = max(l, (-dx).coerceAtLeast(0f) + blur + 4f)
                    r = max(r, dx.coerceAtLeast(0f) + blur + 4f)
                    t = max(t, (-dy).coerceAtLeast(0f) + blur + 4f)
                    b = max(b, dy.coerceAtLeast(0f) + blur + 4f)
                }
                LayerAccentMode.NONE -> Unit
            }
        }
        return EffectPadding(l, t, r, b)
    }

    private fun computeTextExtraEffectPadding(
        layer: TextLayer,
        effectiveFontSizePx: Float
    ): EffectPadding {
        val scaleRatio = (effectiveFontSizePx / 36f).coerceAtLeast(0.25f)
        // Outer glow on TextLayer is drawn around glyphs in FontRenderEngine without inflating measureTextLayerBounds
        val glowExtra = if (layer.glowEnabled && android.graphics.Color.alpha(layer.glowColorArgb.toInt()) > 0) {
            val spreadRatio = layer.glowSpread.coerceIn(0f, 100f) / 100f
            val spreadW = spreadRatio * 22f * scaleRatio * 0.5f
            val blurRad = (layer.glowSize.coerceIn(0f, 100f) * 0.55f * scaleRatio + 2f * scaleRatio).coerceIn(1.5f, 110f)
            spreadW + blurRad * 1.35f + 2f
        } else 0f

        var l = glowExtra
        var t = glowExtra
        var r = glowExtra
        var b = glowExtra

        val accent = layer.accent
        if (accent.isEnabled()) {
            when (accent.mode) {
                LayerAccentMode.SHADOW -> {
                    val dist = (accent.shadowDistance.coerceIn(0f, 200f) / 100f) * 28f * scaleRatio
                    val blur = when (accent.shadowStyleType) {
                        ShadowStyleType.SOFT_SHADOW -> (accent.shadowBlur.coerceIn(0f, 90f) * 1.6f + 3f) * scaleRatio
                        else -> accent.shadowBlur.coerceIn(0f, 90f) * scaleRatio
                    }
                    val rad = Math.toRadians(accent.shadowAngleDeg.toDouble())
                    val stretch = when (accent.shadowStyleType) {
                        ShadowStyleType.LONG_SHADOW -> 2.1f
                        ShadowStyleType.PERSPECTIVE -> 1.35f
                        else -> 1f
                    }
                    val dx = cos(rad).toFloat() * dist * stretch
                    val dy = sin(rad).toFloat() * dist * stretch
                    val extraSym = blur * 0.8f
                    l = max(l, (-dx).coerceAtLeast(0f) + extraSym)
                    r = max(r, dx.coerceAtLeast(0f) + extraSym)
                    t = max(t, (-dy).coerceAtLeast(0f) + extraSym)
                    b = max(b, dy.coerceAtLeast(0f) + extraSym)
                }
                LayerAccentMode.GLOW -> {
                    if (accent.glowStyleType != GlowStyleType.INNER_GLOW) {
                        val intensity = (accent.glowTabIntensity.coerceIn(0f, 200f) / 100f)
                        val blur = accent.glowTabBlur.coerceIn(1f, 100f) * scaleRatio * (0.65f + intensity * 0.6f)
                        val mult = when (accent.glowStyleType) {
                            GlowStyleType.NEON_GLOW -> 1.45f
                            GlowStyleType.SOFT_GLOW -> 1.25f
                            else -> 1f
                        }
                        val extraSym = blur * mult * 1.2f
                        l = max(l, extraSym)
                        r = max(r, extraSym)
                        t = max(t, extraSym)
                        b = max(b, extraSym)
                    }
                }
                LayerAccentMode.THREE_D -> {
                    val depth = accent.threeDDepth.coerceIn(0f, 160f) * scaleRatio
                    val rad = Math.toRadians(accent.threeDAngleDeg.toDouble())
                    val dx = cos(rad).toFloat() * depth
                    val dy = sin(rad).toFloat() * depth
                    l = max(l, (-dx).coerceAtLeast(0f))
                    r = max(r, dx.coerceAtLeast(0f))
                    t = max(t, (-dy).coerceAtLeast(0f))
                    b = max(b, dy.coerceAtLeast(0f))
                }
                else -> Unit
            }
        }
        return EffectPadding(l, t, r, b)
    }

    private fun mapLocalRectThroughWarpAndMatrix(
        localCenterRect: WorldRect,
        boxW: Float,
        boxH: Float,
        transform3D: com.example.model.Layer3DTransform,
        cornerPin: com.example.model.CornerPinOffsets,
        liveCrop: com.example.model.ImageCropRect,
        worldMatrix: Matrix
    ): WorldRect {
        val safeW = boxW.coerceAtLeast(1f)
        val safeH = boxH.coerceAtLeast(1f)
        val hasWarp = !transform3D.isIdentity() || !cornerPin.isIdentity()

        val pts: FloatArray = if (!hasWarp) {
            floatArrayOf(
                localCenterRect.minX, localCenterRect.minY,
                localCenterRect.maxX, localCenterRect.minY,
                localCenterRect.maxX, localCenterRect.maxY,
                localCenterRect.minX, localCenterRect.maxY
            )
        } else if (cornerPin.puppetPins.isEmpty()) {
            // Map rect expressed in [0..boxW] x [0..boxH] through 3D & cornerPin, then shift back by (-boxW/2, -boxH/2)
            val quad = LayerTransformMatrix.mapQuadForRect(
                left = localCenterRect.minX + safeW * 0.5f,
                top = localCenterRect.minY + safeH * 0.5f,
                right = localCenterRect.maxX + safeW * 0.5f,
                bottom = localCenterRect.maxY + safeH * 0.5f,
                boxW = safeW,
                boxH = safeH,
                transform3D = transform3D,
                cornerPin = cornerPin
            )
            for (i in 0 until 4) {
                quad[i * 2] -= safeW * 0.5f
                quad[i * 2 + 1] -= safeH * 0.5f
            }
            quad
        } else {
            val mesh = LayerTransformMatrix.buildWarpedMeshVerts(
                cols = 10,
                rows = 10,
                boxW = safeW,
                boxH = safeH,
                transform3D = transform3D,
                cornerPin = cornerPin
            )
            val cropBounds = if (!liveCrop.isFull()) {
                val mb = LayerTransformMatrix.computeMeshBoundingBox(safeW, safeH, transform3D, cornerPin)
                val lc = liveCrop.normalized()
                val cl = mb.minX + lc.left * mb.width - safeW * 0.5f
                val ct = mb.minY + lc.top * mb.height - safeH * 0.5f
                val cr = mb.minX + lc.right * mb.width - safeW * 0.5f
                val cb = mb.minY + lc.bottom * mb.height - safeH * 0.5f
                floatArrayOf(cl, ct, cr, ct, cr, cb, cl, cb)
            } else {
                val padX = max(0f, max(-localCenterRect.minX - safeW * 0.5f, localCenterRect.maxX - safeW * 0.5f))
                val padY = max(0f, max(-localCenterRect.minY - safeH * 0.5f, localCenterRect.maxY - safeH * 0.5f))
                val shifted = FloatArray(mesh.size)
                for (i in mesh.indices step 2) {
                    shifted[i] = mesh[i] - safeW * 0.5f
                    shifted[i + 1] = mesh[i + 1] - safeH * 0.5f
                }
                if (padX > 0f || padY > 0f) {
                    var mx0 = Float.POSITIVE_INFINITY; var mx1 = Float.NEGATIVE_INFINITY
                    var my0 = Float.POSITIVE_INFINITY; var my1 = Float.NEGATIVE_INFINITY
                    for (i in shifted.indices step 2) {
                        mx0 = min(mx0, shifted[i]); mx1 = max(mx1, shifted[i])
                        my0 = min(my0, shifted[i + 1]); my1 = max(my1, shifted[i + 1])
                    }
                    floatArrayOf(
                        mx0 - padX, my0 - padY,
                        mx1 + padX, my0 - padY,
                        mx1 + padX, my1 + padY,
                        mx0 - padX, my1 + padY
                    )
                } else shifted
            }
            cropBounds
        }

        worldMatrix.mapPoints(pts)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in pts.indices step 2) {
            val x = pts[i]
            val y = pts[i + 1]
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        return if (minX.isFinite() && maxX > minX && minY.isFinite() && maxY > minY) {
            WorldRect(minX, minY, maxX, maxY)
        } else {
            WorldRect.EMPTY
        }
    }
}
