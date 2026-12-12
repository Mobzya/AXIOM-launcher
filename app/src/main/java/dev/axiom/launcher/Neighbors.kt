package dev.axiom.launcher

import kotlin.math.*

// One-sided insertion enumerates j < i once. Verify both coordinates on hash collisions.
internal class Neighbors(val p: List<Packet>) {
    val h = max(.012,.036*sqrt(850.0/p.size.coerceAtLeast(1))).coerceAtMost(.04)
    private val heads = IntArray(8192)
    private val next = IntArray(p.size)
    private val x = LongArray(p.size)
    private val y = LongArray(p.size)
    private val parent = IntArray(p.size)
    private fun bucket(i: Long,j: Long) = ((i*73856093L xor j*19349663L).toInt() and 8191)

    fun build() {
        heads.fill(-1)
        for (i in p.indices) {
            x[i] = floor(p[i].x/h).toLong()
            y[i] = floor(p[i].y/h).toLong()
            val cell = bucket(x[i],y[i])
            next[i] = heads[cell]
            heads[cell] = i
        }
    }

    inline fun pairs(action: (Int,Int,Double,Double,Double) -> Unit) {
        for (i in p.indices) {
            val a = p[i]
            for (u in x[i]-1..x[i]+1) for (v in y[i]-1..y[i]+1) {
                var j = heads[bucket(u,v)]
                while (j>=0) {
                    if (j<i && x[j]==u && y[j]==v) {
                        val dx = p[j].x-a.x
                        val dy = p[j].y-a.y
                        val r2 = dx*dx+dy*dy
                        if (r2<h*h) action(i,j,dx,dy,r2)
                    }
                    j = next[j]
                }
            }
        }
    }

    private fun root(index: Int): Int {
        var i = index
        while (parent[i]!=i) {
            parent[i] = parent[parent[i]]
            i = parent[i]
        }
        return i
    }

    fun detect(w: LivingWorld) {
        build()
        for (i in p.indices) parent[i]=i
        pairs { i,j,_,_,r2 ->
            val a = p[i]
            val b = p[j]
            if(a.isCompact || b.isCompact) return@pairs
            val v2 = (a.vx-b.vx).pow(2)+(a.vy-b.vy).pow(2)
            if (r2<h*h*.36 && v2*.5<G0*w.gravity*(a.mass+b.mass)/sqrt(r2+SOFT2)) {
                parent[root(i)] = root(j)
            }
        }
        val used = p.filter { it.isCompact }.mapTo(HashSet<Int>()) { it.owner }
        val previous = p.filter { it.owner>0 }.groupBy { it.owner }
        val groups = p.indices.groupBy { root(it) }.values.sortedByDescending { it.size }
        for (group in groups) {
            if(group.any { p[it].isCompact }) continue
            val m = group.sumOf { p[it].mass }
            val vx = group.sumOf { p[it].mass*p[it].vx }/m
            val vy = group.sumOf { p[it].mass*p[it].vy }/m
            val cx = group.sumOf { p[it].mass*p[it].x }/m
            val cy = group.sumOf { p[it].mass*p[it].y }/m
            val bound = group.size>=8 && group.sumOf {
                val a = p[it]
                a.mass*((a.vx-vx).pow(2)+(a.vy-vy).pow(2) -
                    G0*w.gravity*(m-a.mass)/sqrt((a.x-cx).pow(2)+(a.y-cy).pow(2)+SOFT2))
            } < 0
            val old = group.map { p[it].owner }.filter { it>0 && it !in used }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            for (i in group) {
                val a = p[i]
                a.streak = if (bound) min(3,max(0,a.streak)+1) else max(-3,min(0,a.streak)-1)
                if (a.streak<=-3) a.owner = 0
            }
            if (!bound || group.count { p[it].streak>=3 }<8) continue
            val id = old ?: w.nextBody++
            used.add(id)
            for (i in group) if (p[i].streak>=3) p[i].owner = id
            if (old==null) w.record("AX-$id · связанное скопление, ${group.size} пак.")
        }
        val current = p.filter { it.owner>0 }.groupBy { it.owner }
        for ((id,list) in previous) {
            val size = current[id]?.size ?: 0
            if (size==0) w.record("AX-$id · скопление больше не выделяется")
            else if (abs(size-list.size)>=max(5,list.size/8))
                w.record("AX-$id · пакетов ${list.size} → $size")
        }
    }
}
