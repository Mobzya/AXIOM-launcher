package dev.axiom.launcher

import android.content.Context
import android.os.BatteryManager
import android.os.PowerManager
import androidx.compose.ui.platform.LocalContext
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private val White get() = AX_WHITE
private data class DeepStar(val x: Float, val y: Float, val z: Float, val radius: Float)
private val starLayers = Random(824).let { rng ->
    List(76) {
        DeepStar(rng.nextFloat(), rng.nextFloat(), .6f + rng.nextFloat() * 3.5f,
            .5f + rng.nextFloat() * .65f)
    }
}
/**
 * Bake the fixed sky at a fraction of display resolution. The moving simulation
 * submits one texture for the nebula and distant stars.
 */
private fun bakeSky(width: Float, height: Float, density: Float, tint: Color,
    light: Boolean): Pair<Bitmap, Bitmap> {
    val scale = min(1f, 600f / maxOf(width, height).coerceAtLeast(1f))
    val imageWidth = (width * scale).roundToInt().coerceAtLeast(1)
    val imageHeight = (height * scale).roundToInt().coerceAtLeast(1)
    val nebula = Bitmap.createBitmap(imageWidth, imageHeight, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(nebula)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    if (tint != Color.Transparent) {
        fun cloud(x: Float, y: Float, radius: Float, color: Color) {
            paint.shader = RadialGradient(imageWidth * x, imageHeight * y,
                (maxOf(imageWidth, imageHeight) * radius).coerceAtLeast(1f),
                intArrayOf(color.toArgb(), color.copy(alpha = color.alpha * .35f).toArgb(),
                    color.copy(alpha = 0f).toArgb()), floatArrayOf(0f, .52f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, imageWidth.toFloat(), imageHeight.toFloat(), paint)
        }
        cloud(.25f, .33f, .58f, tint.copy(alpha = if (light) .16f else .24f))
        cloud(.77f, .62f, .48f, tint.copy(alpha = if (light) .10f else .18f))
        val shadow = if (light) Color(0xff8a82a7) else Color(0xff584677)
        cloud(.62f, .10f, .32f, shadow.copy(alpha = if (light) .036f else .096f))
    }
    val complete = checkNotNull(nebula.copy(Bitmap.Config.ARGB_8888, true))
    val stars = android.graphics.Canvas(complete)
    paint.shader = null
    for (star in starLayers) {
        val color = if (light) Color(0xff526f86) else Color(0xffaac5df)
        paint.color = color.copy(alpha = (.15f + .17f / star.z).coerceAtMost(.62f)).toArgb()
        stars.drawCircle(star.x * imageWidth, star.y * imageHeight,
            (star.radius * density * .60f * scale).coerceAtLeast(.25f), paint)
    }
    return nebula to complete
}

/**
 * Unified particle renderer. Legacy orbit/sprite artwork is deliberately not
 * called: every visible cosmic object is a separately simulated grain.
 * Positions come from a compact immutable frame published by the worker.
 */
@Composable
internal fun CosmicEnvironment(
    world: CosmicWorld,
    interacting: Boolean,
    searching: Boolean,
    observatoryOpen: Boolean,
    modifier: Modifier = Modifier
) {
    val dim by animateFloatAsState(
        targetValue = if (interacting) .45f else 1f,
        animationSpec = tween(if (world.reducedMotion) 0 else 350), label = "particle background"
    )
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val displayDensity=LocalDensity.current.density
    val sceneFade=remember {Animatable(1f)}
    LaunchedEffect(world.sceneRevision,world.reducedMotion) {
        if(world.reducedMotion)sceneFade.snapTo(1f)
        else {sceneFade.snapTo(.24f);sceneFade.animateTo(1f,tween(650))}
    }
    val reducedPower = remember(context, interacting) {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val battery = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val capacity = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        power.isPowerSaveMode || capacity in 0..15
    }
    val formulaPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("monospace", Typeface.NORMAL)
        }
    }
    // Cheap, physical-summary-based stellar corona. Only the grains define
    // the visible star; these two translucent circles are light, not matter.
    val coronaPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
    }
    val materials = MatterMaterial.entries
    val heatLevels=4
    // Separate actual packet sizes within each material/temperature bin.
    val sizeLevels=3
    val bins=materials.size*heatLevels*sizeLevels
    val counts = remember { IntArray(bins) }
    val offsets = remember { IntArray(bins) }
    val cursors = remember { IntArray(bins) }
    val radiusSums=remember{FloatArray(bins)}
    val capacity = MatterMode.DETAILED.maxParticles
    val visiblePoints = remember { FloatArray(capacity * 2) }
    val packedPoints = remember { FloatArray(capacity * 2) }
    val pointMaterials = remember { IntArray(capacity) }
    val lightPalette = AxiomColors.palette.light
    val lensingActive by remember(world) {
        derivedStateOf {
            world.episode.kind == CosmicEventKind.MICROLENSING ||
                world.bodies.any { it.nature == CelestialNature.BLACK_HOLE }
        }
    }
    val animate = world.timeScale > 0f && (!searching || world.continuous)
    var displayNanos by remember { mutableLongStateOf(0L) }
    var visualTier by remember { mutableIntStateOf(0) }
    val fieldBitmap=remember { android.graphics.Bitmap.createBitmap(48,48,android.graphics.Bitmap.Config.ARGB_8888) }
    val fieldPaint=remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    var lastField=remember { arrayOfNulls<FieldFrame>(1) }
    val glowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val glowMatrix = remember { Matrix() }
    val stellarGlows = remember {
        fun radial(rgb: Int) = RadialGradient(
            0f, 0f, 1f, intArrayOf(0x5c000000 or rgb, 0x25000000 or rgb, rgb),
            floatArrayOf(0f, .39f, 1f), Shader.TileMode.CLAMP)
        arrayOf(radial(0x78a9e3), radial(0xf39b61), radial(0xb69ce5))
    }
    val planetGlows = remember(lightPalette) {
        materials.map { material ->
            val rgb = material.argb and 0x00ffffff
            val central = (if (lightPalette) 0x39000000 else 0x75000000) or rgb
            val surface = (if (lightPalette) 0x12000000 else 0x26000000) or rgb
            RadialGradient(0f, 0f, 1f, intArrayOf(central, surface, rgb),
                floatArrayOf(0f, .56f, 1f), Shader.TileMode.CLAMP)
        }
    }
    val nativePaints = remember(lightPalette) {
        List(bins) { index ->
            val material=materials[index/(heatLevels*sizeLevels)];val heat=(index/sizeLevels)%heatLevels
            val c=material.argb
            val ramp=intArrayOf(0xff91abc8.toInt(),0xffe6a36f.toInt(),0xffffb16d.toInt(),0xffc7dcff.toInt())
            val t=if(heat==0) .14f else .28f+heat*.15f
            fun channel(shift:Int):Int {val a=(c ushr shift) and 255;val z=(ramp[heat] ushr shift) and 255;return ((a+(z-a)*t)*(if(lightPalette) .68f else 1f)).toInt().coerceIn(0,255)}
            Paint(Paint.ANTI_ALIAS_FLAG).apply {color=android.graphics.Color.rgb(channel(16),channel(8),channel(0));style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND}
        }
    }
    val trailPath = remember { Path() }
    LaunchedEffect(world, interacting, observatoryOpen, animate, reducedPower, world.maxBodies, world.matterMode,
        world.reducedMotion, lifecycle) {
        if (!animate) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val heavy = interacting || reducedPower || world.maxBodies >= 40 ||
                world.matterMode == MatterMode.DETAILED
            val physicsPeriod = if (heavy) 33_333_333L else 16_666_667L
            if(!world.continuous) launch(Dispatchers.Default) {
                var lastPhysics = System.nanoTime()
                while (isActive) {
                    val start = System.nanoTime()
                    val dt = ((start-lastPhysics)/1e9).toFloat().coerceIn(0f,.1f)
                    lastPhysics = start
                    world.step(dt, maxSubsteps = 4, budgetNanos = 12_000_000L)
                    val remaining = physicsPeriod - (System.nanoTime() - start)
                    delay(((remaining + 500_000L) / 1_000_000L).coerceAtLeast(1L))
                }
            }
            var renderPeriod = if (observatoryOpen) 83_333_333L else 0L
            var lastBudget=0L
            var high=0;var low=0
            var lastDisplay = 0L
            var shown: GrainRenderPair? = null
            while (isActive) {
                val now = withFrameNanos { it }
                if(now-lastBudget>1_000_000_000L){
                    lastBudget=now
                    val cost=world.physicsCostMs
                    val constrained=world.reducedMotion || interacting || reducedPower
                    if(cost>22 || constrained){high++;low=0}else if(cost<10){low++;high=0}else{high=0;low=0}
                    if(high>=2){visualTier=(visualTier+1).coerceAtMost(2);high=0}
                    if(low>=5){visualTier=(visualTier-1).coerceAtLeast(0);low=0}
                    renderPeriod = when {
                        observatoryOpen -> 83_333_333L
                        constrained || visualTier == 2 -> 32_000_000L
                        else -> 0L
                    }
                }
                if (now - lastDisplay < renderPeriod) continue
                val frame = world.grainFrames
                if (frame !== shown || frame.blendAt(lastDisplay) < 1f) {
                    shown = frame
                    lastDisplay = now
                    displayNanos = now
                }
            }
        }
    }

    val atmosphere = if(world.continuous) AxiomColors.appearanceTint(world.appearancePreset) else when (world.preset) {
        CosmicPreset.COLD_NURSERY, CosmicPreset.NEBULA_CROSSING, CosmicPreset.FROZEN_OCEANS -> Color(0xff557e9f)
        CosmicPreset.BLUE_NEBULA -> Color(0xff526eba)
        CosmicPreset.GALACTIC_NUCLEUS, CosmicPreset.GALAXY_PASSAGE,
        CosmicPreset.BLACK_HOLE_NURSERY, CosmicPreset.ROCHE_PASSAGE -> Color(0xff8062ad)
        CosmicPreset.COLLISION_LAB, CosmicPreset.OCEAN_IMPACT, CosmicPreset.GIANT_GRAZE -> Color(0xffa56a4f)
        else -> Color.Transparent
    }
    val skyModifier = modifier.drawWithCache {
        val (nebula, complete) = bakeSky(size.width, size.height, density, atmosphere, lightPalette)
        val plainSky = nebula.asImageBitmap()
        val starrySky = complete.asImageBitmap()
        val dimensions = IntSize(size.width.roundToInt(), size.height.roundToInt())
        onDrawBehind {
            drawImage(if (lensingActive) plainSky else starrySky, dstSize = dimensions,
                alpha = dim * sceneFade.value, filterQuality = FilterQuality.Low)
        }
    }
    val drawScene: DrawScope.(Float, Long) -> Unit = { dim, now ->
        val snapshot=world.grainFrames
        val blend = if (animate && now > 0L) snapshot.blendAt(now) else 1f
        val renderedBodies = interpolateBodies(snapshot, blend)
        val viewport = UniverseViewport(size.width,size.height)
        val unit = viewport.side
        world.fieldFrame?.let { field ->
            if(!searching && field.size==48) {
                if(lastField[0]!==field){fieldBitmap.setPixels(field.pixels,0,48,0,0,48,48);lastField[0]=field}
                fieldPaint.alpha=(dim*(if(lightPalette)160 else 220)).toInt().coerceIn(0,255)
                drawIntoCanvas{ canvas->canvas.nativeCanvas.drawBitmap(fieldBitmap,null,android.graphics.RectF(viewport.x(field.left),viewport.y(field.top),viewport.x(field.right),viewport.y(field.bottom)),fieldPaint) }
            }
        }
        val ink = if (AxiomColors.palette.light) Color(0xff526f86) else Color(0xffa4bad1)
        if (lensingActive) {
            val lenses = renderedBodies.filter { it.nature == CelestialNature.BLACK_HOLE }.take(3).toMutableList()
            if (world.episode.kind == CosmicEventKind.MICROLENSING) {
                renderedBodies.maxByOrNull { it.mass }?.let { if (it !in lenses) lenses.add(it) }
            }
            for (star in starLayers) {
                var point = Offset(star.x * size.width, star.y * size.height)
                for (lens in lenses) {
                    val center = Offset(viewport.x(lens.x), viewport.y(lens.y))
                    val delta = point - center
                    val distance = delta.getDistance().coerceAtLeast(1f)
                    if (distance < unit * .28f) {
                        val strength = if (lens.nature == CelestialNature.BLACK_HOLE) .018f else .036f * world.episode.alpha
                        val deflection = (unit * unit * strength * strength / distance).coerceAtMost(unit * .04f)
                        point += delta / distance * deflection
                    }
                }
                drawCircle(ink.copy(alpha = (.15f + .17f / star.z) * dim), star.radius * density * .60f, point)
            }
        }
        if (world.showTrails) {
            for ((_, points) in world.trails) {
                if (points.size < 2) continue
                trailPath.reset()
                trailPath.moveTo(viewport.x(points[0].x),viewport.y(points[0].y))
                for (index in 1 until points.size) {
                    val point=points[index]
                    trailPath.lineTo(viewport.x(point.x),viewport.y(point.y))
                }
                drawPath(trailPath,ink.copy(alpha=(if(world.continuous).15f else .24f)*dim),style=Stroke(.8f*density))
            }
        }
        if (world.showVectors) for (body in renderedBodies) {
            val start = Offset(viewport.x(body.x),viewport.y(body.y))
            val velocity=Offset(body.vx*unit*1.5f,body.vy*unit*1.5f)
            val length=velocity.getDistance()
            if(length<2.dp.toPx())continue
            val end=start+velocity*(if(world.continuous)min(1f,36.dp.toPx()/length) else 1f)
            drawLine(Color(0xff83cfc5).copy(alpha=.65f*dim),start,end,1.dp.toPx())
            val angle = kotlin.math.atan2(end.y-start.y,end.x-start.x)
            for (sign in listOf(-1f,1f)) {
                val a = angle+sign*.45f
                drawLine(Color(0xff83cfc5).copy(alpha=.65f*dim),end,
                    end-Offset(cos(a)*5.dp.toPx(),sin(a)*5.dp.toPx()),1.dp.toPx())
            }
        }
        world.selectedBody?.let { selected ->
            val body = renderedBodies.firstOrNull { it.id == selected.id }
            if (body != null) drawCircle(ink.copy(alpha=.65f*dim),
                (structureRadius(body)*unit+8.dp.toPx()),
                Offset(viewport.x(body.x),viewport.y(body.y)),style=Stroke(1.dp.toPx()))
        }
        // Educational math remains available; only cosmic silhouettes are removed.
        if (!interacting && world.mathMoment.active && world.episode.kind == CosmicEventKind.QUIET) {
            formulaPaint.color = if (AxiomColors.palette.light)
                android.graphics.Color.BLACK else android.graphics.Color.WHITE
            inset(viewport.left,viewport.top,viewport.left,viewport.top) {
                drawMathMoment(world.mathMoment,dim*.55f,formulaPaint)
            }
        }
        // All grains are actual independent masses. Batching by material
        // uses one native drawPoints per material, even at 4800 grains.
        val frame = snapshot.current
        val old = snapshot.previous
        val canBlend = blend < 1f
        java.util.Arrays.fill(counts, 0)
        radiusSums.fill(0f)
        var visible = 0
        var i = 0
        while (i + 3 < frame.size && visible < capacity) {
            val previous = if (canBlend) snapshot.previousOffset(i) else -1
            val hasPrevious = previous >= 0 && previous+3<old.size && old[previous + 3] >= 0f
            val x = if (hasPrevious) old[previous] + (frame[i] - old[previous]) * blend else frame[i]
            val y = if (hasPrevious) old[previous + 1] + (frame[i + 1] - old[previous + 1]) * blend else frame[i + 1]
            val material = frame[i + 3].toInt()
            val px = viewport.x(x)
            val py = viewport.y(y)
            if (px >= -8f && px <= size.width + 8f && py >= -8f && py <= size.height + 8f &&
                material in materials.indices) {
                visiblePoints[visible * 2] = px
                visiblePoints[visible * 2 + 1] = py
                val targetTemp=snapshot.temperatures.getOrElse(i/4){300f}
                val oldTemp=if(hasPrevious)snapshot.previousTemperatures.getOrElse(previous/4){targetTemp} else targetTemp
                val temp=oldTemp+(targetTemp-oldTemp)*blend
                val level=when {temp<550->0;temp<1800->1;temp<5000->2;else->3}
                val diameter=2f*frame[i+2]*unit
                val sizeClass=if(!world.continuous || visualTier>=2)1 else when {diameter<1.6f*density->0;diameter<3f*density->1;else->2}
                val bin=(material*heatLevels+level)*sizeLevels+sizeClass
                pointMaterials[visible++] = bin
                counts[bin] += 2
                radiusSums[bin]+=frame[i+2]
            }
            i += 4
        }
        var offset = 0
        for (k in counts.indices) {
            offsets[k] = offset
            cursors[k] = offset
            offset += counts[k]
        }
        for (point in 0 until visible) {
            val material = pointMaterials[point]
            val write = cursors[material]
            packedPoints[write] = visiblePoints[point * 2]
            packedPoints[write + 1] = visiblePoints[point * 2 + 1]
            cursors[material] = write + 2
        }
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val lightSource = renderedBodies.maxByOrNull {
                if (it.stellarClass == StellarClass.STAR && it.nature != CelestialNature.BLACK_HOLE) it.mass else -1f
            }?.takeIf { it.stellarClass == StellarClass.STAR }
            if (!interacting && visualTier < 2) for (body in renderedBodies) {
                if (body.nature == CelestialNature.BLACK_HOLE ||
                    (body.stellarClass != StellarClass.STAR && body.stellarClass != StellarClass.QUASAR)) continue
                val x = viewport.x(body.x)
                val y = viewport.y(body.y)
                val radius = (structureRadius(body) * unit * 2.8f).coerceIn(unit * .018f, unit * .16f)
                if (x + radius < 0f || x - radius > size.width || y + radius < 0f || y - radius > size.height) continue
                val color = when {
                    body.stellarClass == StellarClass.QUASAR -> 2
                    body.temperature >= 8000 || body.nature != CelestialNature.ORDINARY -> 0
                    else -> 1
                }
                val shader = stellarGlows[color]
                glowMatrix.setScale(radius, radius)
                glowMatrix.postTranslate(x, y)
                shader.setLocalMatrix(glowMatrix)
                glowPaint.shader = shader
                glowPaint.alpha = (dim * if (lightPalette) 89f else 188f).roundToInt()
                native.drawCircle(x, y, radius, glowPaint)
            }
            // Faint fronts denote the *radius and strength* of genuine
            // thermodynamic/gravitational events. This ring has no mass.
            val ep = world.episode
            if (ep.kind == CosmicEventKind.COSMIC_SHOCK ||
                ep.kind == CosmicEventKind.CRYO_TIDE ||
                ep.kind == CosmicEventKind.THERMAL_SPIKE ||
                ep.kind == CosmicEventKind.MAGNETAR_FLARE ||
                ep.kind == CosmicEventKind.SOLAR_WIND ||
                ep.kind == CosmicEventKind.IONIZATION_FRONT ||
                ep.kind == CosmicEventKind.TIDAL_PULSE ||
                ep.kind == CosmicEventKind.NOVA ||
                ep.kind == CosmicEventKind.SINGULARITY) {
                val color = when (ep.kind) {
                    CosmicEventKind.CRYO_TIDE ->
                        android.graphics.Color.rgb(113, 210, 239)
                    CosmicEventKind.MAGNETAR_FLARE ->
                        android.graphics.Color.rgb(182, 143, 255)
                    CosmicEventKind.SINGULARITY ->
                        android.graphics.Color.rgb(157, 172, 198)
                    else -> android.graphics.Color.rgb(255, 131, 89)
                }
                coronaPaint.color = color
                coronaPaint.style = Paint.Style.STROKE
                coronaPaint.strokeWidth =
                    (1.2f + ep.intensity.heatFactor.toFloat()*.42f)*density
                coronaPaint.alpha = (ep.alpha * dim * 92f)
                    .toInt().coerceIn(0, 150)
                val radius = ep.intensity.radius *
                    min(size.width, size.height) *
                    (.20f + .80f*ep.progress)
                native.drawCircle(viewport.x(ep.x),viewport.y(ep.y),
                    radius, coronaPaint)
                coronaPaint.style = Paint.Style.FILL
            }
            if (!interacting && visualTier==0) for (body in renderedBodies) {
                if (body.stellarClass != StellarClass.PLANET || body.nature != CelestialNature.ORDINARY) continue
                val surface=world.surfaceReadings[body.id]
                // Do not paint a planet-shaped halo over a hollow or detached cloud.
                if(world.continuous && (surface==null || surface.connectedMass<.70*body.mass))continue
                val radius = (if (world.continuous) surface!!.radius.toFloat() else structureRadius(body)) * unit
                if (radius < 4.dp.toPx()) continue
                val cx = surface?.centerX?.toFloat() ?: body.x
                val cy = surface?.centerY?.toFloat() ?: body.y
                val x = viewport.x(cx)
                val y = viewport.y(cy)
                if (x < -radius || x > size.width + radius || y < -radius || y > size.height + radius) continue
                val dx = (lightSource?.x ?: cx) - cx
                val dy = (lightSource?.y ?: cy) - cy
                val distance = hypot(dx, dy).coerceAtLeast(.015f)
                val shader = planetGlows[body.material.ordinal]
                glowMatrix.setScale(radius, radius)
                glowMatrix.postTranslate(x + dx / distance * radius * .28f, y + dy / distance * radius * .28f)
                shader.setLocalMatrix(glowMatrix)
                glowPaint.shader = shader
                glowPaint.alpha = (dim * if (lightSource != null) 158f else 84f).roundToInt()
                native.drawCircle(x, y, radius, glowPaint)
            }
            for (k in counts.indices) {
                val count = counts[k]
                if (count == 0) continue
                val paint = nativePaints[k]
                val gas=materials[k/(heatLevels*sizeLevels)].gas;val heat=(k/sizeLevels)%heatLevels
                val radius = radiusSums[k] / (count / 2)
                val base = if (world.continuous) {
                    // Show the projected packet footprint with a subpixel
                    // floor when the smallest grains would be invisible.
                    val diameter = 2f * radius * unit
                    if (gas) diameter.coerceIn(1.25f, 4f * density)
                    else diameter.coerceIn(1f, 3f * density)
                } else (if (gas) 1.6f else 2.15f) * density * radius.coerceIn(.65f, 1.55f)
                if(!interacting && !reducedPower && visualTier==0 && heat>=2 && frame.size<=7200) {
                    paint.strokeWidth=base*(if(heat>=3)3f else 2.2f)
                    paint.alpha=(dim*(12+heat*3)).toInt().coerceIn(0,255)
                    native.drawPoints(packedPoints,offsets[k],count,paint)
                }
                paint.strokeWidth=base
                val opacity = if (gas) (if (world.continuous) .60f else .75f) else .94f
                paint.alpha = (opacity * dim * 255f).toInt().coerceIn(0,255)
                native.drawPoints(packedPoints, offsets[k], count, paint)
            }
        }
        if (!searching) {
            for(probe in world.discoveries.probes) {
                val point=Offset(viewport.x(probe.x),viewport.y(probe.y));val target=renderedBodies.firstOrNull{it.id==probe.target}
                val color=if(lightPalette)Color(0xff376e7a) else Color(0xff89dded)
                drawCircle(color.copy(alpha=.85f*dim),2.dp.toPx(),point)
                if(world.showTrails && target!=null)drawLine(color.copy(alpha=.2f*dim),point,Offset(viewport.x(target.x),viewport.y(target.y)),.7.dp.toPx())
            }
            for(front in world.thermalFronts) {
                val center=Offset(viewport.x(front.x),viewport.y(front.y))
                val range=if(world.continuous).12f else 1.8f
                val alpha=(.26f*(1-front.radius/range)*dim).coerceIn(0f,.26f)
                val color=if(lightPalette)Color(0xffaf693c) else Color(0xffffb67b)
                val radius=front.radius*unit
                if(radius>1f && alpha>0f){drawCircle(color,radius,center,alpha=alpha*.20f,style=Stroke(2.dp.toPx()));drawCircle(color,radius,center,alpha=alpha,style=Stroke(.7.dp.toPx()))}
            }
            for (impact in world.collisionFlashes) {
                val alpha = (1f - impact.age / (if(world.continuous).42f else .90f)).coerceIn(0f, 1f) * impact.strength * dim
                if (alpha <= 0f) continue
                val center = Offset(viewport.x(impact.x), viewport.y(impact.y))
                val ink = if (lightPalette) Color(0xff9e552c) else Color(0xfff0ae79)
                if (!world.reducedMotion) {
                    val radius = unit * (if(world.continuous).0035f + impact.age*.035f else .014f + impact.age * .12f)
                    drawCircle(ink, radius, center, alpha = alpha * .82f, style = Stroke(1.2.dp.toPx()))
                    if(!world.continuous)drawCircle(ink, radius * .72f, center, alpha = alpha * .32f, style = Stroke(.75.dp.toPx()))
                }
                drawCircle(ink, unit * (if(world.continuous).006f else .016f), center, alpha = alpha * .24f)
            }
            drawCosmicSystems(world, viewport, renderedBodies, dim, now.takeIf { it > 0L } ?: System.nanoTime(), trailPath)
        }
        world.brushPoint?.let { brush ->
            drawCircle(White.copy(alpha = .55f * dim), 2.dp.toPx(),
                Offset(viewport.x(brush.x),viewport.y(brush.y)))
        }
    }
    Canvas(skyModifier.onGloballyPositioned { coordinates ->
        val position = coordinates.positionInRoot()
        if(!searching || !world.continuous) world.updateViewport(coordinates.size.width.toFloat(), coordinates.size.height.toFloat(),
            position.x, position.y, displayDensity)
    }) {
        val opacity = dim * sceneFade.value
        val now = displayNanos
        // The presentation clock owns invalidation while running. Physics
        // state changes may arrive between screen frames or while throttled.
        if (animate) Snapshot.withoutReadObservation { drawScene(opacity, now) }
        else drawScene(opacity, 0L)
    }
}
