package dev.axiom.launcher

import kotlin.math.*

// Mutual binary space tree. Every unordered pair is represented exactly once.
// A node kick is uniform over its members, hence its torque acts at the COM.
internal class Gravity(private val p: List<Packet>, private val theta: Double = .21) {
    private val n = 2*p.size+1
    private val order = IntArray(p.size)
    private val left = IntArray(n)
    private val right = IntArray(n)
    private val x = DoubleArray(n)
    private val y = DoubleArray(n)
    private val mass = DoubleArray(n)
    private val span = DoubleArray(n)
    private val ax = DoubleArray(n)
    private val ay = DoubleArray(n)
    private var used = 0
    private var g = G0
    var potential = 0.0
        private set

    private fun build(lo: Int, hi: Int, depth: Int): Int {
        if (hi-lo==1) return order[lo]
        val id = used++
        var xmin = Double.POSITIVE_INFINITY
        var xmax = -xmin
        var ymin = xmin
        var ymax = xmax
        for (i in lo until hi) {
            val j = order[i]
            xmin = min(xmin,x[j])
            xmax = max(xmax,x[j])
            ymin = min(ymin,y[j])
            ymax = max(ymax,y[j])
        }
        val horizontal = xmax-xmin >= ymax-ymin
        val coords = if (horizontal) x else y
        val cut = if (horizontal) (xmin+xmax)*.5 else (ymin+ymax)*.5
        var mid = lo
        for (i in lo until hi) if (coords[order[i]] < cut) {
            val tmp = order[mid]
            order[mid++] = order[i]
            order[i] = tmp
        }
        if (mid==lo || mid==hi || depth>=32) mid = (lo+hi)/2
        val a = build(lo,mid,depth+1)
        val b = build(mid,hi,depth+1)
        left[id] = a
        right[id] = b
        mass[id] = mass[a]+mass[b]
        x[id] = (mass[a]*x[a]+mass[b]*x[b])/mass[id]
        y[id] = (mass[a]*y[a]+mass[b]*y[b])/mass[id]
        span[id] = max(xmax-xmin,ymax-ymin)
        return id
    }

    private fun pair(a: Int,b: Int) {
        val dx = x[b]-x[a]
        val dy = y[b]-y[a]
        val d2 = dx*dx+dy*dy
        val size = span[a]+span[b]
        if (a<p.size && b<p.size || size*size < theta*theta*d2) {
            val inv = g/sqrt(d2+SOFT2)
            potential -= inv*mass[a]*mass[b]
            val k = inv/(d2+SOFT2)
            ax[a] += dx*k*mass[b]
            ay[a] += dy*k*mass[b]
            ax[b] -= dx*k*mass[a]
            ay[b] -= dy*k*mass[a]
        } else if (a>=p.size && (b<p.size || span[a]>=span[b])) {
            pair(left[a],b)
            pair(right[a],b)
        } else {
            pair(a,left[b])
            pair(a,right[b])
        }
    }

    fun evaluate(multiplier: Double = 1.0): Double {
        g = multiplier*G0
        potential = 0.0
        if (p.isEmpty()) return 0.0
        used = p.size
        ax.fill(0.0)
        ay.fill(0.0)
        for (i in p.indices) {
            order[i] = i
            x[i] = p[i].x
            y[i] = p[i].y
            mass[i] = p[i].mass
        }
        build(0,p.size,0)
        for (i in p.size until used) pair(left[i],right[i])
        // Parent indices precede both internal child indices.
        for (i in p.size until used) {
            ax[left[i]] += ax[i]
            ax[right[i]] += ax[i]
            ay[left[i]] += ay[i]
            ay[right[i]] += ay[i]
        }
        for (i in p.indices) {
            p[i].ax = ax[i]
            p[i].ay = ay[i]
        }
        return potential
    }
}

internal class Dynamics(val w: LivingWorld) {
    var gravity = Gravity(w.packets)
        private set
    private var grid = Neighbors(w.packets)
    private var medium = Continuum(w,grid)
    private fun rebuild() { gravity=Gravity(w.packets);grid=Neighbors(w.packets);medium=Continuum(w,grid);gravity.evaluate(w.gravity);medium.measure() }
    init { gravity.evaluate(w.gravity); medium.measure() }
    fun step() {
        val observe=w.tick%30L==0L
        val before=if(observe) w.civilizationBodies() else emptyList()
        for (p in w.packets) {
            p.vx += DT*.5*p.ax
            p.vy += DT*.5*p.ay
        }
        medium.advance()
        gravity.evaluate(w.gravity)
        for (p in w.packets) {
            p.vx += DT*.5*p.ax
            p.vy += DT*.5*p.ay
        }
        if(observe && before.isNotEmpty()) w.gravityLearner.observe(before,w.civilizationBodies(),DT.toFloat())
        w.quantum.step(DT.toFloat())
        w.tick++
        if (w.tick%15L==0L) grid.detect(w)
        w.fuse()
        val event=w.accretionCandidate() ?: w.collapseCandidate()
        if(event!=null) { w.coalesce(event.first,event.second,gravity.potential);rebuild() }
        w.radiation.step(w)
        w.advanceLife()
    }
}
