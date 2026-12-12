package dev.axiom.launcher

import kotlin.math.*
import org.junit.Test
import org.junit.Assert.*

class SoakTest {
    @Test fun freeDust() {
        for (n in listOf(850,4800)) {
            val p = dust(n).map { Packet(it.id+1,it.x.toDouble(),it.y.toDouble(),
                it.vx.toDouble(),it.vy.toDouble(),it.mass.toDouble(),it.heat,it.material) }.toMutableList()
            val w = LivingWorld(523,p)
            val solver = Dynamics(w)
            timing("mutual $n") { solver.step() }
            val frames = SkyFrames()
            timing("sky $n") { frames.pack(w,System.nanoTime()) }
            assertEquals(8.5,w.packets.sumOf { it.mass },1e-5)
        }
    }

    @Test fun evolution() {
        val long = System.getenv("AXIOM_SOAK")=="1"
        for (n in if (long) listOf(850,4800) else listOf(850)) for (seed in listOf(3L,17L)) {
            val w = genesis(seed,n)
            val d = Dynamics(w)
            val p = w.packets
            fun energy() = d.gravity.potential+p.sumOf {
                .5*it.mass*(it.vx*it.vx+it.vy*it.vy)+it.heat-it.water*.001
            }+w.emitted
            fun spin() = p.sumOf { it.mass*(it.x*it.vy-it.y*it.vx) }
            val initial = energy()
            val start = spin()
            val rho = p.maxOf { it.density }
            val runtime = Runtime.getRuntime()
            fun heap() = runtime.totalMemory()-runtime.freeMemory()
            System.gc()
            val memory = heap()
            var peak = .0
            val elapsed = LongArray(if (long) 2400 else 300) {
                val now = System.nanoTime()
                d.step()
                val spent = System.nanoTime()-now
                peak = max(peak,p.maxOf { it.density })
                spent
            }.sorted()
            System.gc()
            val growth = heap()-memory
            println("seed=$seed n=$n ticks=${w.tick} p50/95/99=${listOf(50,95,99).map { elapsed[it*elapsed.size/100]/1e6 }} TPS=${1e9/elapsed.average()} heapDelta=$growth peak=$peak rho0=$rho E0=$initial dE=${energy()-initial} dL=${spin()-start} bound=${p.count { it.owner>0 }} history=${w.history.take(5)}")
            assertEquals(8.5,p.sumOf { it.mass },1e-9)
            assertEquals(.0,p.sumOf { it.mass*it.vx },1e-10)
            assertEquals(start,spin(),1e-10)
            assertTrue(energy().isFinite() && p.all { it.heat>=0 })
            assertTrue(peak>rho)
            assertTrue(abs(energy()-initial)<.0001)
        }
    }
}
