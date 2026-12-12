package dev.axiom.launcher

import kotlin.math.*

internal data class Viewport(val x: Float,val y: Float,val zoom: Float,val mode: Int)
internal class SkyField {
    val width = 128
    val height = 192
    private val mass = FloatArray(width*height)
    private val weighted = FloatArray(width*height)
    private val pixels = IntArray(width*height)
    private var view = Viewport(0f,0f,1f,0)
    private var stamp = 0L
    private var worldId = ""
    private val colors = IntArray(256) { i ->
        val ramp = intArrayOf(0x4467a9,0x78cad9,0xee7961,0xffbc75,0xfff0cc,0xaabfff)
        val t = i/51f
        val a = ramp[t.toInt()]
        val b = ramp[min(5,t.toInt()+1)]
        fun mix(shift: Int): Int {
            val base = (a ushr shift) and 255
            return (base+(((b ushr shift) and 255)-base)*(t-t.toInt())).toInt() shl shift
        }
        mix(16) or mix(8) or mix(0)
    }
    fun update(w: LivingWorld,v: Viewport,now: Long) {
        if (now-stamp<(if(v.mode==3) 500000000L else 125000000L) && v==view && w.id==worldId) return
        val scale = width*v.zoom
        mass.fill(0f)
        weighted.fill(0f)
        if (v.mode==3) {
            // Acceleration magnitude at cell centres, direct softened reference law.
            val stride=if(w.packets.size>2000) 8 else 4
            for (j in 0 until height step stride) for (i in 0 until width step stride) {
                val x = v.x+(i+stride/2-width/2)/scale
                val y = v.y+(j+stride/2-height/2)/scale
                var ax = .0
                var ay = .0
                for (p in w.packets) {
                    val dx = p.x-x
                    val dy = p.y-y
                    val r2 = dx*dx+dy*dy+SOFT2
                    val f = p.mass/(r2*sqrt(r2))
                    ax += f*dx
                    ay += f*dy
                }
                val g = (hypot(ax,ay)*G0*w.gravity/.04).toFloat()
                for (a in j until j+stride) for (b in i until i+stride) mass[a*width+b]=g
            }
        } else for (p in w.packets) {
            if(v.mode==0 && p.compact==CelestialNature.BLACK_HOLE) continue
            val x = (p.x-v.x)*scale+width/2
            val y = (p.y-v.y)*scale+height/2
            val r = (p.radius*scale*6).coerceIn(if (p.phase>=2) 6.0 else 3.0,18.0)
            if (x< -r || x>width+r || y< -r || y>height+r) continue
            val density = (4*p.mass*scale*scale/(PI*r*r)).toFloat()
            for (j in max(0,(y-r).toInt())..min(height-1,(y+r).toInt())) {
                for (i in max(0,(x-r).toInt())..min(width-1,(x+r).toInt())) {
                    val t = 1-((x-i-.5).pow(2)+(y-j-.5).pow(2))/(r*r)
                    if (t<=0) continue
                    val contribution = density*(t*t*t).toFloat()
                    mass[j*width+i] += contribution
                    weighted[j*width+i] += contribution*p.temperature.toFloat()
                }
            }
        }
        synchronized(this) {
            for (i in pixels.indices) {
                val d = mass[i]
                if (d<=0) { pixels[i]=0; continue }
                val intensity = when (v.mode) {
                    3 -> d
                    2 -> d/180
                    else -> ln(1+weighted[i]/(100*d))/ln(31f)
                }.coerceIn(0f,1f)
                val alpha = when(v.mode) {
                    0 -> 100*d/(d+34)
                    3 -> 56+120*intensity
                    else -> 180*d/(d+8)
                }
                pixels[i] = (alpha.toInt() shl 24) or colors[(255*intensity).toInt()]
            }
            stamp=now
            view=v
            worldId=w.id
        }
    }

    @Synchronized fun read(block: (Viewport,Long,IntArray) -> Unit) = block(view,stamp,pixels)
}
