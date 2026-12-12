package dev.axiom.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Single cinematic world; scenarios are temporary events, not user-facing modes. */
internal enum class CosmicEventKind { QUIET, METEORS, NEURAL, HARMONICS, LENS, SINGULARITY, NOVA, PULSAR, WORMHOLE, NEBULA, ENCOUNTER, FILAMENT, RADIATION, RING_WAVE, REACTION,
    ECLIPSE, COSMIC_WEB, PHASE_TIDE,
    ECHO_SHELL, TIDAL_CAPTURE, POLAR_JET, ORBITAL_RESONANCE,
    STELLAR_NURSERY, DARK_FLOW, GEOMETRY_SHIFT, SOLAR_FLARE,
    DUAL_RING, PARTICLE_CASCADE,
    MEGASTRUCTURE, GALAXY_COLLISION, VOID_BLOOM, GRAVITATIONAL_CAUSTIC,
    COMET_SWARM, ACCRETION_BURST, CRYSTALLIZATION, PLASMA_STORM, QUASAR_JET,
    COSMIC_SHOCK, THERMAL_SPIKE, CRYO_TIDE, MAGNETAR_FLARE,
    SOLAR_WIND, TIDAL_PULSE, IONIZATION_FRONT,
    GAMMA_BURST, DISTANT_CLUSTER_BURST, COLOSSAL_METEOR_STREAM,
    KILONOVA, SUPERNOVA, QUANTUM_COHERENCE, MICROLENSING,
    BLAST_SHELL, REVERSE_SHOCK, BIPOLAR_OUTFLOW }

internal enum class CosmicEventIntensity(
    val label: String, val heatFactor: Double, val radius: Float
) {
    FLICKER("Слабое", .82, .21f),
    NORMAL("Обычное", 1.55, .31f),
    MAJOR("Сильное", 3.15, .44f),
    CATASTROPHIC("Катастрофическое", 6.8, .60f)
}

internal data class CosmicEpisode(
    val kind: CosmicEventKind = CosmicEventKind.QUIET,
    val age: Float = 0f,
    val duration: Float = 1f,
    val x: Float = .5f,
    val y: Float = .37f,
    val serial: Int = 0,
    val intensity: CosmicEventIntensity = CosmicEventIntensity.NORMAL,
    val axis:Float = 0f,
    val sourceOwner:Int = -1
) {
    val progress: Float get() = (age / duration).coerceIn(0f, 1f)
    val alpha: Float get() {
        val t = progress
        return (min(1f, t * 5f) * min(1f, (1f - t) * 5f)).coerceIn(0f, 1f)
    }
}

internal data class CelestialBody(
    val id: Int,
    val kind: Int,
    val mass: Float,
    val depth: Float,
    val x: Float,
    val y: Float,
    val vx: Float,
    val vy: Float,
    val rotation: Float = 0f,
    val age: Float = 0f,
    val lifetime: Float = 58f,
    val sizeFactor: Float = 1f,
    val material: MatterMaterial = MatterMaterial.ROCK,
    val temperature: Float = 300f,
    val stellarClass: StellarClass = StellarClass.PLANET,
    val nature:CelestialNature = CelestialNature.ORDINARY,
    val spinAngularMomentum:Double = 0.0,
    val climateFactor:Float = 1f,
    val subsurfaceOcean: Boolean = false
)

internal data class GrainRenderPair(
    val previous: FloatArray,
    val current: FloatArray,
    val committedAtNanos: Long,
    val intervalNanos: Long = 16_666_667L,
    val bodyPrevious:List<CelestialBody> = emptyList(),
    val bodyCurrent:List<CelestialBody> = emptyList(),
    // Null denotes identical packet order. A negative index marks a new packet.
    val previousOffsets: IntArray? = null
) {
    val previousBodiesById = bodyPrevious.associateBy { it.id }

    fun blendAt(now: Long): Float =
        if (intervalNanos <= 0L) 1f
        else ((now - committedAtNanos).toFloat() / intervalNanos).coerceIn(0f, 1f)

    fun previousOffset(offset: Int): Int {
        if (previousOffsets != null) return previousOffsets[offset / 4]
        return offset
    }
}

internal data class SpaceRipple(val x: Float, val y: Float, val age: Float = 0f)

internal data class CosmicRemnant(
    val kind: CosmicEventKind, val x: Float, val y: Float,
    val age: Float = 0f, val lifetime: Float = 38f
)

internal data class OrbitPoint(val x: Float, val y: Float)

internal fun grainOffsetsById(previous: IntArray, current: IntArray): IntArray {
    // Grain storage retains creation order after accretion and appends new IDs.
    var old = 0
    return IntArray(current.size) { index ->
        val id = current[index]
        while (old < previous.size && previous[old] < id) old++
        if (old < previous.size && previous[old] == id) old * 4 else -1
    }
}
internal data class UniverseTelemetry(val particles: Int = 0, val mass: Double = 0.0,
    val kinetic: Double = 0.0, val heat: Double = 0.0, val energy: Double = 0.0,
    val reactions: Int = 0, val phases: Int = 0, val loose: Int = 0,
    val radiated: Double = 0.0,val externalRadiation:Double=0.0, val externalFront: Double = 0.0)

internal data class ShipRenderPair(val previous:List<Starship> = emptyList(),
    val current:List<Starship> = emptyList(),val committedAtNanos:Long=0L,
    val intervalNanos:Long=50_000_000L)
