package dev.axiom.launcher

import kotlin.math.*

internal const val STRIDE = 11
internal data class CompactVisual(val id:Int,val x:Float,val y:Float,val radius:Float,val nature:CelestialNature)
internal class SkyFrame {
    var values = FloatArray(0)
    var count = 0
    var stamp = 0L
    var tick = 0L
    var world = ""
    var readers = 0
    var compact = emptyList<CompactVisual>()
    var compactIds = emptySet<Int>()
    var radiation = emptyList<RadiationPulse>()
    var life = CivilizationReading()
    var lifeEnabled = true
    var lifeRoutes = true
    var lifeCenters = emptyMap<Int,Pair<Float,Float>>()
    fun fill(w: LivingWorld,now: Long) {
        count = w.packets.size
        stamp = now
        tick = w.tick
        world = w.id
        compact=w.packets.mapNotNull { p -> p.compact?.let { CompactVisual(p.id,p.x.toFloat(),p.y.toFloat(),p.radius.toFloat(),it) } }
        compactIds=compact.mapTo(HashSet<Int>()) { it.id }
        radiation = w.radiation.pulses.toList()
        life = w.civilization.reading
        lifeEnabled = w.lifeEnabled
        lifeRoutes = w.lifeConfig.routes
        val relevant=(life.colonies.map { it.bodyId }+life.ships.map { it.target }).toHashSet()
        val centers=HashMap<Int,DoubleArray>()
        if(relevant.isNotEmpty()) for(p in w.packets) if(p.owner in relevant) {
            val c=centers.getOrPut(p.owner) { DoubleArray(3) }; c[0]+=p.mass; c[1]+=p.mass*p.x; c[2]+=p.mass*p.y
        }
        lifeCenters=centers.mapValues { (_,c)-> (c[1]/c[0]).toFloat() to (c[2]/c[0]).toFloat() }
        if (values.size<count*STRIDE) values = FloatArray(count*STRIDE)
        var at = 0
        for (p in w.packets) {
            values[at++] = p.id.toFloat()
            values[at++] = p.x.toFloat()
            values[at++] = p.y.toFloat()
            values[at++] = p.radius.toFloat()
            values[at++] = p.temperature.toFloat()
            values[at++] = p.density.toFloat()
            values[at++] = p.phase.toFloat()
            values[at++] = p.species.ordinal.toFloat()
            values[at++] = hypot(p.ax,p.ay).toFloat()
            values[at++] = p.owner.toFloat()
            values[at++] = p.mass.toFloat()
        }
    }
}

// One writer. A frame remains leased for the entire draw, including native calls.
internal class SkyFrames {
    private val pool = Array(4) { SkyFrame() }
    private var current = pool[0]
    private var previous = pool[1]
    fun pack(w: LivingWorld,now: Long) {
        val frame = synchronized(this) {
            pool.firstOrNull { it!==current && it!==previous && it.readers==0 }
        } ?: return
        frame.fill(w,now)
        synchronized(this) {
            previous = if (current.world==w.id && current.tick<w.tick) current else frame
            current = frame
        }
    }

    fun read(block: (SkyFrame,SkyFrame) -> Unit) {
        val a: SkyFrame
        val b: SkyFrame
        synchronized(this) {
            a = previous
            b = current
            a.readers++
            b.readers++
        }
        try { block(a,b) } finally {
            synchronized(this) { a.readers--; b.readers-- }
        }
    }
}
