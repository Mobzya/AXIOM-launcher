package dev.axiom.launcher

import kotlin.math.*
import org.junit.Test
import org.junit.Assert.*

class PhysicalEvolutionTest {
    @Test fun radialTidesCompeteWithSelfGravity() {
        fun separation(distance: Double): Double {
            val left = rock(1,-.01,m=.001)
            val right = rock(2,.01,m=.001)
            val primary = rock(3,distance,m=1.0)
            val w = LivingWorld(5,mutableListOf(left,right,primary))
            val d = Dynamics(w)
            repeat(45) { d.step() }
            assertEquals(1.002,w.packets.sumOf { it.mass },1e-12)
            assertEquals(.0,w.packets.sumOf { it.vx*it.mass },1e-12)
            return right.x-left.x
        }
        val weak = separation(.5)
        val strong = separation(.05)
        println("initial 0.02 weak=$weak strong=$strong")
        assertTrue(weak<.02 && strong>.02)
    }

    @Test fun impactVaporizesIceWithoutExternalHeat() {
        val a = rock(1,-.01,.08).copy(species=MatterMaterial.WATER)
        val b = a.copy(id=2,x=.01,vx=-.08)
        val w = LivingWorld(4,mutableListOf(a,b))
        val d = Dynamics(w)
        assertEquals(0,a.phase)
        val initial = a.mass*a.vx*a.vx+a.heat+b.heat+d.gravity.potential
        repeat(10) { d.step() }
        val end = a.mass*a.vx*a.vx+a.heat+b.heat+d.gravity.potential+w.emitted
        println("impact phase=${a.phase} E=$initial -> $end")
        assertEquals(2,a.phase)
        assertEquals(2,b.phase)
        assertEquals(initial,end,abs(initial)*.005)
    }

    @Test fun denseCellVisitsAllPairsAtNegativeCoordinates() {
        val p = List(80) { rock(it+1,-1.0) }
        val grid = Neighbors(p)
        grid.build()
        val seen = HashSet<Int>()
        grid.pairs { i,j,_,_,_ -> assertTrue(seen.add(i*p.size+j)) }
        assertEquals(80*79/2,seen.size)
        val d = Dynamics(LivingWorld(0,p.toMutableList()))
        repeat(4) { d.step() }
        assertTrue(p.all { it.x.isFinite() && it.vx.isFinite() && it.heat>=0 })
    }
}
