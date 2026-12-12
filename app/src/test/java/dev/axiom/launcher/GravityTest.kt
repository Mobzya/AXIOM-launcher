package dev.axiom.launcher

import kotlin.math.*
import org.junit.Test
import org.junit.Assert.*

internal fun rock(id: Int,x: Double,vx: Double = .0,m: Double = .01) =
    Packet(id,x,.0,vx,.0,m,.0001*m,MatterMaterial.ROCK)

class GravityTest {
    @Test fun freeMotionAndAttraction() {
        val a = rock(1,-.1,.2)
        val w = LivingWorld(0, mutableListOf(a))
        Dynamics(w).step()
        assertEquals(-.1+.2*DT,a.x,1e-14)
        val b = rock(2,.1,m=.1)
        w.packets.add(b)
        Gravity(w.packets).evaluate()
        assertTrue(a.ax>0)
        assertEquals(.0,a.ax*a.mass+b.ax*b.mass,1e-16)
    }

    @Test fun mutualTree() {
        val p = genesis(16).packets
        Gravity(p,.0).evaluate()
        val exact = p.map { it.ax }
        Gravity(p).evaluate()
        val rms = sqrt(p.indices.sumOf { (exact[it]-p[it].ax).pow(2) }/exact.sumOf { it*it })
        println("force rms $rms")
        assertTrue(rms<.05)
        assertEquals(.0,p.sumOf { it.mass*it.ax },1e-13)
        assertEquals(.0,p.sumOf { it.mass*(it.x*it.ay-it.y*it.ax) },1e-13)
    }

    @Test fun orbit() {
        for (factor in listOf(1.0,.8)) {
            val r = .06
            val v = factor*sqrt(G0*1.5*r*r/(r*r+SOFT2).pow(1.5))
            val a = rock(1,-r/3,m=1.0).apply { vy = -v/3 }
            val b = rock(2,2*r/3,m=.5).apply { vy = 2*v/3 }
            val w = LivingWorld(1, mutableListOf(a,b))
            val d = Dynamics(w)
            fun energy() = d.gravity.potential+w.packets.sumOf { .5*it.mass*(it.vx*it.vx+it.vy*it.vy) }
            val e = energy()
            var peak = .0
            var euler = .0
            var x = r
            var y = .0
            var vx = .0
            var vy = v
            repeat(30000) {
                d.step()
                val k = DT*G0*1.5/(x*x+y*y+SOFT2).pow(1.5)
                vx -= k*x
                vy -= k*y
                x += DT*vx
                y += DT*vy
                val ee = (vx*vx+vy*vy)/6-G0*.5/sqrt(x*x+y*y+SOFT2)
                euler = max(euler,abs(ee/e-1))
                peak = max(peak,abs(energy()/e-1))
                if (factor==1.0) assertEquals(r,hypot(a.x-b.x,a.y-b.y),1e-5)
            }
            println("orbit $factor peak $peak Euler $euler")
            assertEquals(.0,a.x+.5*b.x,1e-10)
            assertTrue(peak<.005 && peak<euler)
        }
    }

    @Test fun continuation() {
        val w = genesis(11,80)
        val d = Dynamics(w)
        repeat(72) { d.step() }
        val copy = Checkpoint.decode(Checkpoint.encode(w))
        val other = Dynamics(copy)
        repeat(90) { d.step(); other.step() }
        assertArrayEquals(Checkpoint.encode(w),Checkpoint.encode(copy))
    }
}
