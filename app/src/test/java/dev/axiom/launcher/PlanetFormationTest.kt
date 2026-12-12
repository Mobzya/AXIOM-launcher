package dev.axiom.launcher

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanetFormationTest {
    @Test fun lowAngularMomentumFormation() {
        for (n in listOf(300, 850, 2000, 4200)) {
            val cloud = formationCloud(n, 29, shell = false)
            val formed = report("low-L-$n", cloud, 30)
            assertPacked(formed, "low-L-$n")
        }
    }

    @Test fun detachedColdShellAndOrbitalRing() {
        assertPacked(report("cold shell", formationCloud(850, 29, shell = true), 30), "cold shell")
        val ring = formationCloud(300, 29, shell = true, rotating = true)
        val bodies = listOf(CelestialBody(1, 2, 7.5f, 1f, .5f, .5f, 0f, 0f))
        val formed = report("orbital ring", ring, 30) {
            ring.updateFormation(bodies, 1) { error("Unexpected body") }
        }
        assertTrue("A separate ring is still present", ring.grains.drop(200).all {
            it.owner < 0 && hypot(it.x - .5f, it.y - .5f) > formed.r90 * 2
        })
        assertTrue("Ring must retain its orbital momentum", formed.angular > .003)
        val orbit = ring.surfaceReadings.getValue(1)
        assertTrue("The ring is measured separately", orbit.orbitingMass > .45 && orbit.innerOrbit > 2 * orbit.radius)
    }

    @Test fun morphologyIsRepeatableAcrossSeeds() {
        for (seed in 30..38) {
            val low = formationCloud(300, seed, shell = seed % 2 == 0)
            val high = formationCloud(300, seed, shell = true, rotating = true)
            repeat(60 * 15) {
                low.step(1f / 60, 1f)
                high.step(1f / 60, 1f)
            }
            assertPacked(measure(low.grains), "seed $seed")
            assertTrue("Ring separated for seed $seed", high.grains.drop(200).all {
                it.owner < 0 && hypot(it.x - .5f, it.y - .5f) > .09f
            })
        }
    }

    private fun assertPacked(body: Morphology, label: String) {
        assertTrue("$label: ${body.connected} connected", body.connected >= .90)
        assertTrue("$label: R90 ${body.r90}", body.r90 in .032.. .045)
        assertTrue("$label: p95 overlap ${body.overlap95}", body.overlap95 <= .15)
        assertTrue("$label: gap ${body.annulus}", body.annulus < .003)
    }
}

private fun formationCloud(n: Int, seed: Int, shell: Boolean, rotating: Boolean = false): AstronomicalUniverse {
    val universe = AstronomicalUniverse().apply { continuumPhysics = true; advancedMatter = true }
    val rng = Random(seed)
    val rotation = rng.nextDouble() * 2 * PI
    val core = if (rotating) n * 2 / 3 else n / 4
    repeat(n) { i ->
        val angle = rotation + i * PI * (3 - sqrt(5.0)) + rng.nextDouble(-.03, .03)
        val fraction = (i + .5) / n
        val radius = when {
            !shell -> .12 * sqrt(fraction)
            i < core -> (if (rotating) .041 else .012) * sqrt((i + .5) / core)
            rotating -> sqrt(.14 * .14 + (.20 * .20 - .14 * .14) * (i - core + .5) / (n - core))
            else -> sqrt(.047 * .047 + (.087 * .087 - .047 * .047) * (i - core + .5) / (n - core))
        }
        val omega = when {
            rotating && i >= core -> sqrt(OrbitMechanics.G * 7.5 / hypot(radius, OrbitMechanics.SOFTENING).let { it * it * it })
            else -> .015
        }
        val mass = when {
            !rotating -> 8f / n
            i < core -> 7.5f / core
            else -> .5f / (n - core)
        }
        val x = radius * cos(angle)
        val y = radius * sin(angle)
        val material = if (shell && !rotating && i < core) MatterMaterial.IRON else MatterMaterial.ROCK
        universe.grains.add(SandGrain(i + 1, (.5 + x).toFloat(), (.5 + y).toFloat(),
            (-omega * y).toFloat(), (omega * x).toFloat(), mass, mass * .000000001,
            material, if (rotating && i >= core) -1 else 1))
    }
    return universe
}

private data class Morphology(
    val r50: Double, val r90: Double, val connected: Double, val overlap95: Double,
    val angular: Double, val momentum: Double, val mass: Double, val annulus: Double
)

private fun measure(grains: List<SandGrain>): Morphology {
    val mass = grains.sumOf { it.mass.toDouble() }
    val x = grains.sumOf { it.x * it.mass.toDouble() } / mass
    val y = grains.sumOf { it.y * it.mass.toDouble() } / mass
    val px = grains.sumOf { it.vx * it.mass.toDouble() }
    val py = grains.sumOf { it.vy * it.mass.toDouble() }
    val distances = grains.map { p -> p to hypot(p.x - x, p.y - y) }.sortedBy { it.second }
    fun quantile(q: Double): Double {
        var runningMass = 0.0
        for ((p, distance) in distances) {
            runningMass += p.mass
            if (runningMass >= mass * q) return distance
        }
        return distances.last().second
    }

    val parent = IntArray(grains.size) { it }
    fun root(index: Int): Int {
        var i = index
        while (parent[i] != i) { parent[i] = parent[parent[i]]; i = parent[i] }
        return i
    }
    val overlaps = ArrayList<Double>()
    for (i in grains.indices) {
        val p = grains[i]
        for (j in 0 until i) {
            val q = grains[j]
            // Same reference area for both versions, so a change to the
            // solver's nominal radius cannot make its baseline look better.
            val contact = referenceRadius(p) + referenceRadius(q)
            val dx = (p.x - q.x).toDouble()
            val dy = (p.y - q.y).toDouble()
            val d2 = dx * dx + dy * dy
            if (d2 > contact * contact * 1.21) continue
            parent[root(j)] = root(i)
            val overlap = 1 - sqrt(d2) / contact
            if (overlap > 0) overlaps.add(overlap)
        }
    }
    val groups = DoubleArray(grains.size)
    for (i in grains.indices) groups[root(i)] += grains[i].mass.toDouble()
    overlaps.sort()
    var gap = 0.0
    var covering = 0.0
    var cumulative = 0.0
    for ((p, distance) in distances) {
        if (cumulative in .10 * mass.. .90 * mass) gap = max(gap, distance - referenceRadius(p) - covering)
        covering = max(covering, distance + referenceRadius(p))
        cumulative += p.mass
    }
    return Morphology(quantile(.5), quantile(.9), groups.max() / mass,
        if (overlaps.isEmpty()) 0.0 else overlaps[((overlaps.size - 1) * .95).toInt()],
        grains.sumOf { it.mass * ((it.x - x) * it.vy - (it.y - y) * it.vx) },
        hypot(px, py), mass, gap)
}

private fun referenceRadius(p: SandGrain): Double =
    .00135 * sqrt(p.mass / .01) * if (p.material == MatterMaterial.IRON || p.material == MatterMaterial.NICKEL) .78 else 1.0

private fun report(
    label: String, universe: AstronomicalUniverse, seconds: Int, afterStep: () -> Unit = {}
): Morphology {
    val initial = measure(universe.grains)
    val initialEnergy = universe.totalEnergy(1f)
    val samples = DoubleArray(seconds * 60) { index ->
        val t = System.nanoTime()
        universe.step(1f / 60, 1f)
        afterStep()
        val ms = (System.nanoTime() - t) / 1e6
        if (index == 299 || index == 899) {
            println("FORMATION $label t=${(index + 1) / 60} ${measure(universe.grains)}")
        }
        ms
    }.sortedArray()
    val result = measure(universe.grains)
    val energyDelta = universe.totalEnergy(1f) + universe.radiatedHeat - initialEnergy
    println("FORMATION $label t=0 $initial")
    println("FORMATION $label t=$seconds $result dE=$energyDelta " +
        "p50=${samples[samples.size / 2]} p95=${samples[samples.size * 95 / 100]} p99=${samples[samples.size * 99 / 100]}")
    assertTrue(universe.grains.all { it.x.isFinite() && it.y.isFinite() && it.heat.isFinite() })
    assertTrue("$label: lost mass", abs(result.mass - initial.mass) < 1e-8)
    assertTrue("$label: linear momentum drift", abs(result.momentum - initial.momentum) < 2e-6)
    assertTrue("$label: angular momentum drift", abs(result.angular - initial.angular) < 2e-6)
    return result
}
