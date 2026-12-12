package dev.axiom.launcher

import org.junit.Test
import org.junit.Assert.*
import kotlin.random.Random

internal fun dust(count: Int): List<SandGrain> {
    val r = Random(523)
    return List(count) {
        SandGrain(it, r.nextFloat(), r.nextFloat(), .001f, -.002f,
            8.5f/count, .000001, MatterMaterial.ROCK)
    }
}

internal fun timing(label: String, run: () -> Unit) {
    repeat(100) { run() }
    val times = LongArray(500) {
        val start = System.nanoTime()
        run()
        System.nanoTime()-start
    }.sorted()
    println("$label n=500 p50/95/99 ms ${times[249]/1e6} ${times[474]/1e6} ${times[494]/1e6}")
}

class BaselineTest {
    @Test fun freeDust() {
        for (n in listOf(850,4800)) {
            val solver = AstronomicalUniverse()
            solver.updateMode(if (n==850) MatterMode.BALANCED else MatterMode.DETAILED)
            solver.grains.addAll(dust(n))
            var gravity = 0.0
            var contacts = 0.0
            timing("legacy $n") {
                solver.step(1f/60,1f)
                gravity += solver.lastGravityMs
                contacts += solver.lastContactMs
            }
            println("mean gravity/contact ms ${gravity/600} ${contacts/600}")
            timing("pack $n") { solver.renderFrame() }
            assertEquals(8.5,solver.totals().mass,1e-5)
        }
    }
}
