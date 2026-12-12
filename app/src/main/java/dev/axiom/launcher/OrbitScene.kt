package dev.axiom.launcher

import android.graphics.Paint
import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.*
import kotlinx.coroutines.delay

internal class Camera {
    var zoom by mutableFloatStateOf(1f)
    var center by mutableStateOf(Offset.Zero)
    var field by mutableIntStateOf(0)
    var glow by mutableStateOf(true)
    var trails by mutableStateOf(true)
    var vectors by mutableStateOf(false)
    var reducedMotion by mutableStateOf(false)
    fun reset() { zoom = 1f; center = Offset.Zero }
    fun transform(focus: Offset, pan: Offset, change: Float, unit: Float) {
        val old = zoom
        zoom = (zoom*change).coerceIn(.02f,60f)
        center += focus/(unit*old)-(focus+pan)/(unit*zoom)
    }
}

private fun mix(a: Int,b: Int,t: Float): Int {
    fun channel(bit: Int): Int {
        val start = (a ushr bit) and 255
        return (start+(((b ushr bit) and 255)-start)*t).toInt()
    }
    return android.graphics.Color.rgb(channel(16),channel(8),channel(0))
}

private class PointLayer(light: Boolean) {
    private val colors = IntArray(64) { index ->
        val ramp = intArrayOf(0xff5489bc.toInt(),0xffb0e2ee.toInt(),0xffdf7252.toInt(),
            0xffffbf72.toInt(),0xfffff2d5.toInt(),0xffb7caff.toInt())
        val t = (index%16)/3f
        var c = mix(ramp[t.toInt()],ramp[min(5,t.toInt()+1)],t-t.toInt())
        if (index>=16) c = mix(c,MatterMaterial.entries[index/16-1].argb,.4f)
        if (light) mix(c,0xff081528.toInt(),.51f) else c
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap=Paint.Cap.ROUND }
    private val points = Array(64*4) { FloatArray(32) }
    private val lengths = IntArray(points.size)
    private val widths = FloatArray(4)
    fun draw(canvas: android.graphics.Canvas,a: SkyFrame,b: SkyFrame,cam: Camera,
        w: Float,h: Float,alpha: Float,inspect: Boolean,now: Long) {
        val scale = min(w,h)*cam.zoom
        val tx = w*.5f-cam.center.x*scale
        val ty = h*.5f-cam.center.y*scale
        val f = if(cam.reducedMotion) 1f else ((now-b.stamp).toFloat()/max(1L,b.stamp-a.stamp)).coerceIn(0f,1f)
        val p = b.values
        val old = a.values
        lengths.fill(0)
        val base = max(1.7f,scale*.0022f)
        for (i in widths.indices) widths[i] = base*(1+i*.7f)
        var oldIndex=0
        for (k in 0 until b.count*STRIDE step STRIDE) {
            if(cam.field==0 && p[k].toInt() in b.compactIds) continue
            while(oldIndex<a.count*STRIDE && old[oldIndex]<p[k]) oldIndex+=STRIDE
            val same = a.world==b.world && oldIndex<a.count*STRIDE && old[oldIndex]==p[k]
            val x = tx+scale*(if (same) old[oldIndex+1]+(p[k+1]-old[oldIndex+1])*f else p[k+1])
            val y = ty+scale*(if (same) old[oldIndex+2]+(p[k+2]-old[oldIndex+2])*f else p[k+2])
            if (x < -base*12 || x>w+base*12 || y< -base*12 || y>h+base*12) continue
            val v = when (cam.field) {
                2 -> p[k+5]/180f
                3 -> p[k+8]/.04f
                else -> ln(1f+p[k+4]/100f)/ln(31f)
            }
            val level = (v*15).roundToInt().coerceIn(0,15)
            val group = if (cam.field!=0 || p[k+6]>=2f) 0 else when (MatterMaterial.entries[p[k+7].toInt()]) {
                MatterMaterial.SILICATE -> 2
                MatterMaterial.IRON -> 3
                MatterMaterial.ROCK -> 1
                else -> 0
            }
            val size = ((p[k+3]*scale*(if (p[k+6]==1f) 2f else 1.7f)/base-1)/.7f).roundToInt().coerceIn(0,3)
            val bin = (group*16+level)*4+size
            val end = lengths[bin]
            if (end==points[bin].size) points[bin]=points[bin].copyOf(end*2)
            points[bin][end]=x
            points[bin][end+1]=y
            lengths[bin]+=2
        }
        for (pass in (if (cam.glow && cam.field==0) 1 else 0) downTo 0) {
            for (bin in lengths.indices) if (lengths[bin]>0) {
                val heat = bin/4%16
                paint.color=colors[bin/4]
                paint.strokeWidth=widths[bin%4]*when(pass) { 2 -> 8f; 1 -> 3.8f; else -> 1f }
                paint.alpha = (alpha*when(pass) {
                    2 -> 4+heat/2
                    1 -> 10+heat
                    else -> if (inspect) 222 else 158
                }).toInt()
                canvas.drawPoints(points[bin],0,lengths[bin],paint)
            }
        }
    }
}

@Composable
internal fun CosmicEnvironment(world: UniverseSession,cam: Camera,search: Boolean,inspect: Boolean) {
    val light = AxiomColors.palette.light
    val image = remember { Bitmap.createBitmap(world.field.width,world.field.height,Bitmap.Config.ARGB_8888) }
    val imagePaint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val target = remember { RectF() }
    val version = remember { longArrayOf(0) }
    LaunchedEffect(cam.center,cam.zoom,cam.field) {
        world.viewport(Viewport(cam.center.x,cam.center.y,cam.zoom,cam.field))
    }
    val layer = remember(light) { PointLayer(light) }
    val formula = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val orbitPath=remember { androidx.compose.ui.graphics.Path() }
    val dim by animateFloatAsState(if (search) .24f else 1f,label="sky")
    var stamp by remember { mutableLongStateOf(System.nanoTime()) }
    LaunchedEffect(world,search,world.detailed,inspect,cam.reducedMotion) {
        var before = System.nanoTime()
        while (true) {
            val time = withFrameNanos { it }
            val math = world.mathMoment
            if (math.active) {
                val age = math.age+(time-before)*1e-9f
                world.mathMoment = if (age>math.duration) MathMoment() else math.copy(age=age)
            }
            before = time
            stamp = time
            if(cam.reducedMotion) delay(100) else if (search) delay(50) else if (!world.detailed && !inspect) delay(20)
            if (world.stats.speed==0f && !math.active) delay(150)
        }
    }
    Canvas(Modifier.fillMaxSize().pointerInput(inspect) {
        if (inspect) detectTransformGestures { focus,pan,change,_ ->
            cam.transform(focus-Offset(size.width*.5f,size.height*.5f),pan,change,min(size.width,size.height).toFloat())
        }
    }) {
        if (!search && (cam.glow || cam.field!=0)) {
            world.field.read { v,updated,pixels ->
                if (updated>0 && v.mode==cam.field) {
                    if (version[0]!=updated) {
                        image.setPixels(pixels,0,image.width,0,0,image.width,image.height)
                        version[0]=updated
                    }
                    val scale = size.minDimension*cam.zoom
                    val cx = size.width*.5f+(v.x-cam.center.x)*scale
                    val cy = size.height*.5f+(v.y-cam.center.y)*scale
                    val half = scale*.5f/v.zoom
                    target.set(cx-half,cy-half*1.5f,cx+half,cy+half*1.5f)
                    imagePaint.alpha = if (inspect) 255 else 175
                    drawContext.canvas.nativeCanvas.drawBitmap(image,null,target,imagePaint)
                }
            }
        }
        if(!search && cam.field==0 && (cam.trails || cam.vectors)) {
            val scale=size.minDimension*cam.zoom
            fun point(x:Float,y:Float)=Offset(size.width*.5f+(x-cam.center.x)*scale,size.height*.5f+(y-cam.center.y)*scale)
            val trace=if(light) androidx.compose.ui.graphics.Color(0xff56717e) else androidx.compose.ui.graphics.Color(0xff9cb7ca)
            val arrows=if(light) androidx.compose.ui.graphics.Color(0xff4b9d91) else androidx.compose.ui.graphics.Color(0xff9de4d0)
            for(track in world.orbitVisuals) {
                if(cam.trails && track.points.size>1) {
                    orbitPath.reset()
                    val start=point(track.points.first().x,track.points.first().y)
                    orbitPath.moveTo(start.x,start.y)
                    for(k in 1 until track.points.size) { val t=track.points[k];val p=point(t.x,t.y);orbitPath.lineTo(p.x,p.y) }
                    drawPath(orbitPath,trace.copy(alpha=.24f*dim),style=androidx.compose.ui.graphics.drawscope.Stroke(.9f))
                }
                if(cam.vectors) {
                    val start=point(track.x,track.y);val direction=Offset(track.vx,track.vy)
                    val norm=direction.getDistance()
                    if(norm>1e-6f) {
                        val unit=direction/norm;val end=start+unit*(norm*scale*.6f).coerceIn(5f,60f)
                        val wing=Offset(-unit.y,unit.x)
                        drawLine(arrows.copy(alpha=.65f*dim),start,end,1.1f)
                        drawLine(arrows.copy(alpha=.65f*dim),end,end-unit*5f+wing*3f,1.1f)
                        drawLine(arrows.copy(alpha=.65f*dim),end,end-unit*5f-wing*3f,1.1f)
                    }
                }
            }
        }
        world.frames.read { a,b ->
            layer.draw(drawContext.canvas.nativeCanvas,a,b,cam,size.width,size.height,dim,inspect,stamp)
        val life=b.life
        val scale=size.minDimension*cam.zoom
        fun screen(x:Float,y:Float)=Offset(size.width*.5f+(x-cam.center.x)*scale,size.height*.5f+(y-cam.center.y)*scale)
        val ink=if(light) androidx.compose.ui.graphics.Color(0xff41665c) else androidx.compose.ui.graphics.Color(0xffa4e7cd)
        if(cam.field==0) for(core in b.compact) {
            val old=a.compact.firstOrNull { it.id==core.id && a.world==b.world }
            val blend=((stamp-b.stamp).toFloat()/max(1L,b.stamp-a.stamp)).coerceIn(0f,1f)
            val center=screen(if(old!=null) old.x+(core.x-old.x)*blend else core.x,if(old!=null) old.y+(core.y-old.y)*blend else core.y)
            val radius=(core.radius*scale).coerceIn(3f,max(size.width,size.height)*2)
            val color=when(core.nature) {
                CelestialNature.BLACK_HOLE -> androidx.compose.ui.graphics.Color(0xff9f83cf)
                CelestialNature.NEUTRON_STAR -> androidx.compose.ui.graphics.Color(0xffa4c8ff)
                else -> androidx.compose.ui.graphics.Color(0xffe6d9c0)
            }
            if(cam.glow) drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(color.copy(alpha=.28f*dim),color.copy(alpha=0f)),center,radius*3),radius*3,center)
            val body=if(core.nature==CelestialNature.BLACK_HOLE) androidx.compose.ui.graphics.Color(0xff080911) else color
            drawCircle(body.copy(alpha=dim),radius,center)
            drawCircle(color.copy(alpha=.8f*dim),radius*1.12f,center,style=androidx.compose.ui.graphics.drawscope.Stroke(1.2f))
        }
        if (!search && cam.field==0) for(pulse in b.radiation) {
            val center=screen(pulse.x.toFloat(),pulse.y.toFloat())
            val radius=(pulse.radius*scale).toFloat()
            val alpha=(.3*(1-pulse.age/8)).toFloat().coerceIn(0f,.3f)*dim
            val color=if(light) androidx.compose.ui.graphics.Color(0xffb47738) else androidx.compose.ui.graphics.Color(0xffffc986)
            if(radius>1f && radius<max(size.width,size.height)*4) {
                drawCircle(color.copy(alpha=alpha*.35f),radius,center,style=androidx.compose.ui.graphics.drawscope.Stroke(5f))
                drawCircle(color.copy(alpha=alpha),radius,center,style=androidx.compose.ui.graphics.drawscope.Stroke(1.2f))
            }
        }
        if(b.lifeEnabled) {
            for(c in life.colonies) b.lifeCenters[c.bodyId]?.let { point ->
                val obj=world.stats.objects.firstOrNull { it.id==c.bodyId }
                val radius=((obj?.radius ?: .008)*scale+4).toFloat().coerceIn(5f,120f)
                val center=screen(point.first,point.second)
                drawCircle(ink.copy(alpha=.65f*dim),radius=radius,center=center,style=androidx.compose.ui.graphics.drawscope.Stroke(1.2f))
                val lights=(ln(c.population.coerceAtLeast(1.0))/1.3).toInt().coerceIn(3,12)
                repeat(lights) { k -> val angle=k*2.39996;drawCircle(ink.copy(alpha=.8f*dim),1.2f,center+Offset(cos(angle).toFloat(),sin(angle).toFloat())*radius) }
            }
            for(ship in life.ships) {
                val old=if(a.world==b.world) a.life.ships.firstOrNull { it.id==ship.id } else null
                val blend=((stamp-b.stamp).toFloat()/max(1L,b.stamp-a.stamp)).coerceIn(0f,1f)
                val sx=if(old!=null) old.x+(ship.x-old.x)*blend else ship.x
                val sy=if(old!=null) old.y+(ship.y-old.y)*blend else ship.y
                val pos=screen(sx,sy)
                if(b.lifeRoutes && !search) b.lifeCenters[ship.target]?.let { target -> drawLine(ink.copy(alpha=.20f*dim),pos,screen(target.first,target.second),.8f) }
                drawCircle(ink.copy(alpha=.95f*dim),radius=2.7f,center=pos)
                drawLine(ink.copy(alpha=.45f*dim),pos,screen(sx-ship.vx*.12f,sy-ship.vy*.12f),1.2f)
            }
            for(flash in life.flashes) {
                val fade=(1f-flash.age/2f).coerceIn(0f,1f)*dim
                val color=if(flash.success) androidx.compose.ui.graphics.Color(0xffdbad69) else ink
                drawCircle(color.copy(alpha=fade*.6f),4f+flash.age*10f,screen(flash.x,flash.y),style=androidx.compose.ui.graphics.drawscope.Stroke(1.1f))
            }
        }
        }
        if (!inspect && world.mathMoment.active) drawMathMoment(world.mathMoment,dim,formula)
    }
}
