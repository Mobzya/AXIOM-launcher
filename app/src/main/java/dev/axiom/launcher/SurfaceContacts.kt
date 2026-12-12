package dev.axiom.launcher

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

internal data class SurfaceReading(
    val connectedMass: Double,
    val gasMass: Double,
    val detachedMass: Double,
    val radius: Double,
    val orbitingMass: Double = 0.0,
    val innerOrbit: Double = 0.0,
    val outerOrbit: Double = 0.0,
    val centerX:Double=0.0,val centerY:Double=0.0,
    val centerVx:Double=0.0,val centerVy:Double=0.0
)

/** Connected components of condensed packets with near-contact separation.
 * The graph is rebuilt from current coordinates and never applies forces. */
internal class SurfaceContacts {
    private val heads = IntArray(16384)
    private var next = IntArray(0)
    private var xCell = IntArray(0)
    private var yCell = IntArray(0)
    private var radii = DoubleArray(0)
    private var parents = IntArray(0)
    private var largestRoot=emptyMap<Int,Int>()
    fun isMainComponent(index:Int,owner:Int)=largestRoot[owner]==root(index)

    fun root(index: Int): Int {
        var i = index
        while (parents[i] != i) {
            parents[i] = parents[parents[i]]
            i = parents[i]
        }
        return i
    }

    private fun bucket(x: Int, y: Int) = ((x * 73856093) xor (y * 19349663)) and (heads.size - 1)

    fun scan(grains: List<SandGrain>, tick: Int, excluded:Set<Int> = emptySet(), onContact: (Int, Int) -> Unit) {
        if (grains.isEmpty()) return
        if (parents.size < grains.size) {
            val capacity = grains.size + 128
            next = IntArray(capacity)
            xCell = IntArray(capacity)
            yCell = IntArray(capacity)
            parents = IntArray(capacity)
            radii = DoubleArray(capacity)
        }
        heads.fill(-1)
        var cellSize = .001
        for (i in grains.indices) {
            val grain = grains[i]
            radii[i] = grain.packingRadius
            if (!grain.material.gas && grain.owner !in excluded) cellSize = max(cellSize, radii[i] * 2.26)
            parents[i] = i
        }
        val start = (tick.toLong() * 47 % grains.size).toInt()
        fun index(rank: Int): Int {
            val i = rank + start
            return if (i >= grains.size) i - grains.size else i
        }
        for (rank in grains.indices) {
            val i = index(rank)
            val grain = grains[i]
            if (grain.material.gas || grain.owner in excluded) continue
            val x = floor(grain.x / cellSize).toInt()
            val y = floor(grain.y / cellSize).toInt()
            xCell[i] = x
            yCell[i] = y
            val key = bucket(x, y)
            next[i] = heads[key]
            heads[key] = i
        }
        for (rank in grains.indices) {
            val i = index(rank)
            val p = grains[i]
            if (p.material.gas || p.owner in excluded) continue
            for (y in yCell[i] - 1..yCell[i] + 1) for (x in xCell[i] - 1..xCell[i] + 1) {
                var j = heads[bucket(x, y)]
                var checked = 0
                while (j >= 0) {
                    val other = j
                    j = next[j]
                    val otherRank = if (other >= start) other - start else other + grains.size - start
                    if (otherRank <= rank) break
                    if (xCell[other] != x || yCell[other] != y) continue
                    if (++checked > 48) break
                    val q = grains[other]
                    val dx = (q.x - p.x).toDouble()
                    val dy = (q.y - p.y).toDouble()
                    val reach = (radii[i] + radii[other]) * 1.13
                    val distance2 = dx * dx + dy * dy
                    if (distance2 > reach * reach) continue
                    val normal = dx * (q.vx - p.vx) + dy * (q.vy - p.vy)
                    // Fast separations and transient crossings are not surface links.
                    if (normal * normal > .035 * .035 * distance2) continue
                    if (p.owner == q.owner) {
                        val a = root(i)
                        val b = root(other)
                        if (a != b) parents[max(a, b)] = minOf(a, b)
                    } else onContact(i, other)
                }
            }
        }
    }

    fun readings(grains: List<SandGrain>): Map<Int, SurfaceReading> {
        val surfaceByRoot = HashMap<Int, Component>()
        val gasMass = HashMap<Int, Double>()
        val condensedMass = HashMap<Int, Double>()
        for (i in grains.indices) {
            val p = grains[i]
            if (p.owner < 0) continue
            val mass = p.mass.toDouble()
            if (p.material.gas) {
                gasMass.merge(p.owner, mass, Double::plus)
                continue
            }
            condensedMass.merge(p.owner, mass, Double::plus)
            val group = surfaceByRoot.getOrPut(root(i)) { Component(p.owner) }
            group.count++
            group.mass += mass
            group.x += p.x * mass
            group.y += p.y * mass
            group.vx += p.vx * mass;group.vy += p.vy * mass
            group.radius2 += mass * (p.x.toDouble() * p.x + p.y.toDouble() * p.y)
            group.packetArea += radii[i] * radii[i]
        }
        val largest = HashMap<Int, Component>()
        val roots=HashMap<Int,Int>()
        for ((root,group) in surfaceByRoot) {
            if (group.mass > (largest[group.owner]?.mass ?: 0.0)) {largest[group.owner] = group;roots[group.owner]=root}
        }
        largestRoot=roots
        return (condensedMass.keys + gasMass.keys).associateWith { owner ->
            val group = largest[owner]
            val mass = group?.mass ?: 0.0
            val radius = if (group == null) 0.0 else {
                val x = group.x / mass
                val y = group.y / mass
                val variance = (group.radius2 / mass - x * x - y * y).coerceAtLeast(0.0)
                sqrt(2 * variance) + sqrt(group.packetArea / group.count)
            }
            SurfaceReading(mass, gasMass[owner] ?: 0.0, (condensedMass[owner] ?: 0.0) - mass, radius,
                centerX=if(group==null)0.0 else group.x/mass,centerY=if(group==null)0.0 else group.y/mass,
                centerVx=if(group==null)0.0 else group.vx/mass,centerVy=if(group==null)0.0 else group.vy/mass)
        }
    }

    private class Component(val owner: Int) {
        var count = 0
        var mass = 0.0
        var x = 0.0
        var y = 0.0
        var vx=0.0;var vy=0.0
        var radius2 = 0.0
        var packetArea = 0.0
    }
}
