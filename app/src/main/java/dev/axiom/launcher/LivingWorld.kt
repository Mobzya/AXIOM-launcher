package dev.axiom.launcher

import java.util.UUID
import kotlin.math.*

internal const val DT = 1.0 / 60
internal const val G0 = .000052
internal const val SOFT2 = .008 * .008

internal class SimulationClock {
    var backlog = 0.0
    var dropped = 0.0
    fun advance(seconds: Double, scale: Double, budget: Int, step: () -> Unit): Int {
        if (scale <= 0) return 0
        backlog += max(0.0, seconds) * scale
        dropped += max(0.0, backlog - .5)
        backlog = min(.5, backlog)
        var count = 0
        while (backlog + 1e-12 >= DT && count < budget) {
            step()
            backlog = max(0.0, backlog - DT)
            count++
        }
        return count
    }
}

internal data class Packet(
    val id: Int, var x: Double, var y: Double, var vx: Double, var vy: Double,
    val mass: Double, var heat: Double, val species: MatterMaterial,
    var water: Double = 0.0, var owner: Int = 0, var streak: Int = 0,
    var fused:Double=0.0,val compact:CelestialNature?=null,val intrinsicSpin:Double=0.0,
    var binding:Double=0.0,val mixture:DoubleArray?=null
) {
    var ax = 0.0
    var ay = 0.0
    var density = 0.0
    var radius = .002
    var phase = 0
    var temperature = 0.0
}

internal class LivingWorld(
    val seed: Long, val packets: MutableList<Packet>,
    val id: String = UUID.randomUUID().toString(),
    val created: Long = System.currentTimeMillis()
) {
    val radiation = RadiationTransport()
    val gravityLearner = GravityLearner()
    val quantum = QuantumExperiment(kotlin.random.Random(seed))
    val civilization = CivilizationSimulation(kotlin.random.Random(seed))
    var lifeEnabled = true
    var lifeConfig = CivilizationConfig()
    var lifeLearning = true
    var tick = 0L
    var speed = 1.0
    var gravity = 1.0
    var emitted = 0.0
    var work = 0.0
    var initialEnergy = 0.0
    var nextBody = 1
    var nextPacket=(packets.maxOfOrNull { it.id } ?: 0)+1
    val compactStreak=HashMap<Int,Int>()
    var live = false
    var saved = 0L
    var name = "AX-" + id.take(6)
    val history = mutableListOf<String>()
    fun record(text: String) {
        if (history.size >= 256) history.removeAt(0)
        history.add("t=%.2f".format(tick*DT)+" · $text")
    }
}

// SplitMix64 is only consumed during genesis. No random events during evolution.
internal fun genesis(seed: Long, count: Int = 850): LivingWorld {
    require(count in 1..4800)
    var state = seed
    fun sample(): Double {
        state += -7046029254386353131L
        var z = state
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        return ((z xor (z ushr 31)) ushr 11) / 9007199254740992.0
    }
    val angle = sample()*2*PI
    val spin = .47+.36*sample()
    val particles = ArrayList<Packet>(count)
    val mass = 8.5/count
    val gap = .005*sqrt(850.0/count)
    repeat(count) { i ->
        var x: Double
        var y: Double
        var r: Double
        do {
            r = .55*sample().pow(.7)
            val a = 2*PI*sample()
            val b = a + .32*sin(3*a+angle+6*r)
            x = r*cos(b)*.78
            y = r*sin(b)
        } while (particles.any { (it.x-x)*(it.x-x)+(it.y-y)*(it.y-y) < gap*gap })
        val omega = spin*sqrt(G0*8.5/(.03+r*r).pow(1.5))
        val species = when (sample()) {
            in 0.0..0.42 -> MatterMaterial.HYDROGEN
            in 0.42..0.59 -> MatterMaterial.HELIUM
            in 0.59..0.66 -> MatterMaterial.OXYGEN
            in 0.66..0.78 -> MatterMaterial.WATER
            in 0.78..0.86 -> MatterMaterial.IRON
            else -> MatterMaterial.SILICATE
        }
        particles.add(Packet(i+1,x,y,-omega*y+.012*(sample()-.5),
            omega*x+.012*(sample()-.5),mass,mass*(.00004+.00042*sample())/(1+4*r),species))
    }
    val mx = particles.sumOf { it.vx }/count
    val my = particles.sumOf { it.vy }/count
    particles.forEach { it.vx -= mx; it.vy -= my }
    return LivingWorld(seed,particles)
}
