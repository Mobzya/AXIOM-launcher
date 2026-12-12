package dev.axiom.launcher

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * AXIOM 0.24: reciprocal, two-scale astrophysical solver.
 *
 * Old all-grains Barnes-Hut dynamics made little clouds gravitationally
 * explosive while 4500 independently moving grains produced noisy orbits.
 * Here every particle is still real matter. Its exact mass contributes to a
 * coarse gravitational MONOPOLE for its gravitationally coherent cloud.
 * Centers are recalculated from particles and are NOT extra hidden masses.
 *
 * At small scales individual grains collide, exchange heat, react, rotate,
 * recoil and can escape/recapture. A smooth reciprocal restoring potential
 * approximates pressure/self-gravity in a resolved but finite-size planet.
 * No grain is snapped to a rigid transform, fixed circle or visual sprite.
 *
 * At orbital scales the mass-weighted centers produce smooth, long-lived
 * inverse-square attraction. This is intentionally a toy 2-D model rather
 * than an exact molecular N-body integrator or general relativity.
 */
internal data class ContactFlash(val x: Float, val y: Float, val strength: Float, val age: Float = 0f)

internal class AstronomicalUniverse {
    val grains: MutableList<SandGrain> = ArrayList()
    var mode: MatterMode = MatterMode.BALANCED
        private set

    var continuumPhysics=false
    var advancedMatter=false
    // Experimental pressure is not stacked on the stable contact solver by default.
    var fluidEnabled=false
    private val fluidDynamics=FluidDynamics()
    private val surfaceContacts = SurfaceContacts()
    private val freeMatterGravity=FreeMatterGravity()
    private var touchingBodies = emptySet<Pair<Int, Int>>()
    var surfaceReadings: Map<Int, SurfaceReading> = emptyMap()
        private set
    val formationCheckDue: Boolean get() = tick > 0 && tick % 24 == 0
    private var looseMass=0.0;private var looseX=0.0;private var looseY=0.0
    private fun smoothSoft(mass:Double,radius:Double,stiffness:Double,g:Double)=max(max(.008,radius*.85),Math.cbrt(g*mass/stiffness.coerceAtLeast(.3)))
    private fun smoothFactor(dx:Double,dy:Double,soft:Double,gMass:Double):Double {val r2=dx*dx+dy*dy+soft*soft;return gMass/(r2*sqrt(r2))}
    private fun smoothPotential(dx:Double,dy:Double,soft:Double,gMass:Double)= -gMass/sqrt(dx*dx+dy*dy+soft*soft)
    private var currentGravity=1f
    private val gConstant = OrbitMechanics.G
    private val orbitalSoft2 = OrbitMechanics.SOFTENING * OrbitMechanics.SOFTENING
    private var contactSize = .0072
    private var maxContactRange = .006
    private var contactStart = 0
    private var packedRadii = DoubleArray(0)
    private val overlapNormalX = DoubleArray(32) { cos(2 * PI * (it + .5) / 32) }
    private val overlapNormalY = DoubleArray(32) { sin(2 * PI * (it + .5) / 32) }
    // Visit the home cell and its immediate neighbors before the swept fringe.
    private val contactOffsets = intArrayOf(
        0, 0, -1, 0, 1, 0, 0, -1, 0, 1, -1, -1, 1, -1, -1, 1, 1, 1,
        -2, 0, 2, 0, 0, -2, 0, 2, -2, -1, -2, 1, 2, -1, 2, 1,
        -1, -2, 1, -2, -1, 2, 1, 2, -2, -2, -2, 2, 2, -2, 2, 2
    )
    private val materialStiffness = DoubleArray(MatterMaterial.entries.size) { stiffness(MatterMaterial.entries[it]) }
    private val materialDamping = DoubleArray(MatterMaterial.entries.size) { damping(MatterMaterial.entries[it]) }
    private val cellMask = 16383
    private val cellHeads = IntArray(cellMask + 1)
    private var next = IntArray(0)
    private var cxCell = IntArray(0)
    private var cyCell = IntArray(0)
    private var fx = DoubleArray(0)
    private var fy = DoubleArray(0)
    private var grainCenters = arrayOfNulls<Center>(0)
    private var startX = FloatArray(0)
    private var startY = FloatArray(0)
    private var interruptedPath = BooleanArray(0)
    var lastImpact: ContactFlash? = null
        private set
    private var impactEnergy = 0.0
    val lastImpactEnergy:Double get()=impactEnergy
    private var impactBodies:Pair<Int,Int>?=null
    val lastImpactBodies:Pair<Int,Int>? get()=impactBodies
    private var impactX = 0f
    private var impactY = 0f
    private val centralRadius = HashMap<Int, Double>()
    private var nextId = 1
    fun nextGrainId(): Int = nextId++
    private var tick = 0
    private var pulseKey = -1
    private var activeEpisode = CosmicEpisode()
    private var gravityVisits = 0L
    private var contactVisits = 0L
    var gravityRebuilds: Long = 0
        private set
    var lastGravityMs = .0
        private set
    var lastContactMs = .0
        private set
    var reactions = 0
        private set
    var phaseTransitions = 0
        private set
    var radiatedHeat = 0.0
        private set
    var externalRadiationEnergy = 0.0
        private set
    var externalFrontEnergy = 0.0
        private set
    private var exposureSerial = -1
    private val exposedGrains = HashSet<Int>()
    val counters: Pair<Long, Long> get() = contactVisits to gravityVisits
    val clumpCheckDue: Boolean get() = tick > 0 && tick % 100 == 0

    private class Center(val id: Int) {
        var count=0
        var spread=0.0
        var packingAreaPerPi = 0.0
        val composition=DoubleArray(MatterMaterial.entries.size)
        var soft=.012
        var mass = 0.0
        var x = 0.0
        var y = 0.0
        var vx = 0.0
        var vy = 0.0
        var r = .012
        var stiffness = 0.0
        var damping = 0.0
        var recoilX = 0.0
        var recoilY = 0.0
        var angular = 0.0
        var inertia = 0.0
        var spin = 0.0
        var decay = 1.0
        var heat = 0.0
        var radiativeDelta = 0.0
    }

    private val centers = ArrayList<Center>()
    private val centersById = HashMap<Int, Center>()

    fun updateMode(value: MatterMode) { mode = value }
    fun configureGravity(value:Float){if(value.isFinite())currentGravity=value.coerceIn(.25f,2.2f)}

    data class Snapshot(
        val values: FloatArray,
        val heat: DoubleArray,
        val metadata: IntArray,
        val tick: Int = 0,
        val pulseKey: Int = -1,
        val radii: Map<Int, Double> = emptyMap(),
        val reactions: Int = 0,
        val phaseTransitions: Int = 0,
        val radiatedHeat: Double = 0.0,
        val externalEnergy:Double = 0.0,
        val exposureSerial:Int = -1,
        val exposedIds:IntArray = IntArray(0),
        val externalFrontEnergy: Double = 0.0,
        val nextId: Int = 0,
        val mixtures:Map<Int,DoubleArray> = emptyMap()
    )

    fun snapshot(): Snapshot {
        val v = FloatArray(grains.size * 5)
        val h = DoubleArray(grains.size)
        val m = IntArray(grains.size * 3)
        for (i in grains.indices) {
            val p = grains[i]
            val a = i * 5
            val b = i * 3
            v[a] = p.x; v[a + 1] = p.y
            v[a + 2] = p.vx; v[a + 3] = p.vy; v[a + 4] = p.mass
            h[i] = p.heat
            m[b] = p.id; m[b + 1] = p.owner
            m[b + 2] = p.material.ordinal
        }
        return Snapshot(v, h, m, tick, pulseKey, centralRadius.toMap(),
            reactions,phaseTransitions,radiatedHeat,externalRadiationEnergy,exposureSerial,exposedGrains.toIntArray(),
            externalFrontEnergy,nextId,grains.mapNotNull{p->p.mixture?.let{p.id to it.copyOf()}}.toMap())
    }

    fun restore(frame: Snapshot) {
        grains.clear()
        surfaceReadings = emptyMap()
        touchingBodies = emptySet()
        centralRadius.clear()
        for (i in frame.heat.indices) {
            val a = i * 5
            val b = i * 3
            val p = SandGrain(frame.metadata[b],
                frame.values[a], frame.values[a + 1],
                frame.values[a + 2], frame.values[a + 3],
                frame.values[a + 4], frame.heat[i],
                MatterMaterial.entries[frame.metadata[b + 2]],
                frame.metadata[b + 1],frame.mixtures[frame.metadata[b]]?.copyOf())
            grains.add(p)
        }
        nextId = max(frame.nextId,(grains.maxOfOrNull { it.id } ?: 0) + 1)
        tick = frame.tick; pulseKey = frame.pulseKey
        reactions = frame.reactions; phaseTransitions = frame.phaseTransitions
        radiatedHeat = frame.radiatedHeat
        externalRadiationEnergy=frame.externalEnergy;exposureSerial=frame.exposureSerial
        externalFrontEnergy = frame.externalFrontEnergy
        exposedGrains.clear();exposedGrains.addAll(frame.exposedIds.toList())
        centralRadius.putAll(frame.radii)
        buildCenters()
        for (c in centers) {
            var spread = 0.0
            for (p in grains) if (p.owner == c.id) {
                val dx = p.x - c.x; val dy = p.y - c.y
                spread += p.mass * (dx * dx + dy * dy)
            }
            val radius = sqrt(spread / c.mass) * 1.55
            if (c.id !in centralRadius) centralRadius[c.id] = radius.coerceIn(.003, .065)
        }
    }

    fun renderFrame(hiddenOwners:Set<Int> = emptySet()): FloatArray {
        val out = FloatArray(grains.size * 4)
        for (i in grains.indices) {
            val p = grains[i]; val k = i * 4
            out[k] = p.x; out[k+1] = p.y
            out[k+2] = if (continuumPhysics) p.packingRadius.toFloat() else p.visualRadius
            out[k+3] = if(p.owner in hiddenOwners)-1f else p.material.ordinal.toFloat()
        }
        return out
    }

    /** An outgoing heat pulse withdraws energy from nearby real matter. */
    fun emitThermalFront(x:Float,y:Float,budget:Double=Double.POSITIVE_INFINITY):ThermalFront? {
        var energy=0.0
        for(p in grains) {
            val dx=p.x-x;val dy=p.y-y
            if(dx*dx+dy*dy>.022f*.022f)continue
            val q=min(p.heat*.035,(budget-energy).coerceAtLeast(0.0));p.heat-=q;energy+=q
        }
        if(energy<=1e-12){radiatedHeat+=energy;return null}
        return ThermalFront(x,y,0f,energy)
    }
    fun advanceThermalFront(front:ThermalFront,dt:Float):ThermalFront? {
        val outer=front.radius+.18f*dt
        var remaining=front.energy
        for(p in grains) {
            val d=hypot(p.x-front.x,p.y-front.y)
            if(d<front.radius || d>=outer || remaining<=0)continue
            val fraction=(p.collisionRadius/(2*PI*max(d.toDouble(),.002))).coerceIn(0.0,.10)
            val q=min(remaining,front.energy*fraction);p.heat+=q;remaining-=q
        }
        if(outer>1.8f || remaining<1e-12){radiatedHeat+=remaining;return null}
        return front.copy(radius=outer,energy=remaining)
    }
    fun temperatures():FloatArray=FloatArray(grains.size) { i -> val p=grains[i];(p.heat/(p.mass*.000001)).toFloat().coerceIn(0f,30000f) }

    /** Open boundary: remove only grains whose whole disc has crossed the fixed viewport. */
    fun escape(bounds:SpaceBounds):Pair<Double,Double> {
        var mass=0.0;var heat=0.0
        var write=0
        for(read in grains.indices) {
            val p = grains[read]
            val radius = worldContactRadius(p).toFloat()
            if(p.x+radius<bounds.left || p.x-radius>bounds.right || p.y+radius<bounds.top || p.y-radius>bounds.bottom) {
                mass+=p.mass;heat+=p.heat
            } else {if(write!=read)grains[write]=p;write++}
        }
        if(write<grains.size)grains.subList(write,grains.size).clear()
        if(mass>0)buildCenters()
        return mass to heat
    }

    private fun worldContactRadius(p: SandGrain): Double =
        if (!continuumPhysics || (centralRadius[p.owner] == .003 && centersById[p.owner]?.count == 1))
            p.collisionRadius else p.packingRadius

    fun clear() {
        grains.clear()
        surfaceReadings = emptyMap()
        touchingBodies = emptySet()
        centralRadius.clear()
        centers.clear()
        centersById.clear()
        nextId = 1
        pulseKey = -1
        tick = 0
        reactions = 0
        phaseTransitions = 0
        radiatedHeat = 0.0
        externalRadiationEnergy=0.0;exposureSerial=-1;exposedGrains.clear()
        externalFrontEnergy = 0.0
    }

    /**
     * Initial planets are FLAT circular layers of small real masses.
     * No gas/rock atom is emitted later by a mere collision.
     */
    fun seed(body: CelestialBody, requested: Int =
        if (mode == MatterMode.DETAILED) 300 else 76) {
        val wanted=when(body.nature) {
            CelestialNature.NEUTRON_STAR -> min(requested,12)
            CelestialNature.WHITE_DWARF -> min(requested,40)
            else -> requested
        }
        val n = min(wanted, mode.maxParticles - grains.size)
        if (n <= 0) return
        if(body.nature==CelestialNature.BLACK_HOLE) {
            centralRadius[body.id]=.003
            grains.add(SandGrain(nextGrainId(),body.x,body.y,body.vx,body.vy,
                body.mass,body.mass*.000001*body.temperature,MatterMaterial.CARBON,body.id))
            return
        }
        val baseRadius = .00135 * sqrt((body.mass.toDouble() / n) / .01)
        val radiusPerGrain = if (continuumPhysics) baseRadius * body.material.contactRadiusScale
            else baseRadius.coerceIn(.00042, .0028)
        val radius = max(structureRadius(body).toDouble(),
            radiusPerGrain * sqrt(n / .72) * 1.08)
        val angleStep = PI * (3.0 - sqrt(5.0))
        centralRadius[body.id] = radius
        val start=grains.size
        var internalStiffness=0.0
        for (i in 0 until n) {
            // Small deterministic jitter breaks the visible Fibonacci lattice
            // without seeding fully overlapping random clusters.
            val hash=(i*1664525+body.id*1013904223).let{it xor (it ushr 16)}
            val jitter=((hash and 65535)/65535.0-.5)
            val angle = angleStep*i+if(continuumPhysics)jitter*.9/sqrt(n.toDouble()) else 0.0
            val r = radius * sqrt((i+.5+if(continuumPhysics)jitter*.45 else 0.0)/n.toDouble())
            val x = (r * cos(angle)).toFloat()
            val y = (r * sin(angle)).toFloat()
            val portion = if(continuumPhysics) (hash ushr 9).mod(100) else (i * 37 + body.id * 23).mod(100)
            val radial = r / radius
            // Differentiated interiors and atmospheres: metallic cores,
            // rocky mantle, icy shell and a little volatile matter.
            // These are MASS packets, not stoichiometrically pure molecules.
            val material = when {
                body.nature==CelestialNature.NEUTRON_STAR -> if(portion<15)MatterMaterial.PLASMA else MatterMaterial.NICKEL
                body.nature==CelestialNature.WHITE_DWARF -> if(portion<60)MatterMaterial.HELIUM else MatterMaterial.CARBON
                body.subsurfaceOcean -> when {
                    radial < .30 -> MatterMaterial.IRON
                    radial < .48 -> MatterMaterial.SILICATE
                    radial < .78 -> MatterMaterial.WATER
                    else -> MatterMaterial.ICE
                }
                else -> when (body.stellarClass) {
                StellarClass.STAR -> when {
                    radial < .25 && portion < 24 -> MatterMaterial.PLASMA
                    portion < 70 -> MatterMaterial.HYDROGEN
                    portion < 93 -> MatterMaterial.HELIUM
                    else -> MatterMaterial.PLASMA
                }
                StellarClass.QUASAR -> when {
                    portion < 48 -> MatterMaterial.PLASMA
                    portion < 79 -> MatterMaterial.HYDROGEN
                    portion < 96 -> MatterMaterial.HELIUM
                    else -> MatterMaterial.NICKEL
                }
                StellarClass.CLOUD -> when {
                    portion < 36 -> MatterMaterial.HYDROGEN
                    portion < 53 -> MatterMaterial.HELIUM
                    portion < 68 -> MatterMaterial.METHANE
                    portion < 80 -> MatterMaterial.AMMONIA
                    portion < 92 -> MatterMaterial.ICE
                    else -> MatterMaterial.ORGANICS
                }
                StellarClass.PLANET -> when (body.material) {
                    MatterMaterial.METHANE, MatterMaterial.HYDROGEN,
                    MatterMaterial.HELIUM, MatterMaterial.AMMONIA -> when {
                        radial < .25 && portion < 75 -> MatterMaterial.ROCK
                        body.material == MatterMaterial.AMMONIA && portion < 46 -> MatterMaterial.AMMONIA
                        portion < (if (body.material == MatterMaterial.AMMONIA) 54 else 42) -> MatterMaterial.HYDROGEN
                        portion < 71 -> MatterMaterial.HELIUM
                        portion < 85 -> MatterMaterial.METHANE
                        else -> MatterMaterial.AMMONIA
                    }
                    MatterMaterial.ICE, MatterMaterial.WATER -> when {
                        radial < .26 -> if (portion < 56)
                            MatterMaterial.IRON else MatterMaterial.BASALT
                        portion < 51 -> MatterMaterial.ICE
                        portion < 69 -> MatterMaterial.WATER
                        portion < 82 -> MatterMaterial.SILICATE
                        portion < 91 -> MatterMaterial.AMMONIA
                        else -> MatterMaterial.ORGANICS
                    }
                    MatterMaterial.CARBON -> when {
                        radial < .30 -> MatterMaterial.IRON
                        portion < 55 -> MatterMaterial.CARBON
                        portion < 79 -> MatterMaterial.CRYSTAL
                        else -> MatterMaterial.SILICATE
                    }
                    MatterMaterial.IRON, MatterMaterial.NICKEL -> when {
                        radial < .42 -> if (portion < 64)
                            MatterMaterial.IRON else MatterMaterial.NICKEL
                        portion < 60 -> MatterMaterial.BASALT
                        portion < 87 -> MatterMaterial.SILICATE
                        else -> MatterMaterial.CARBON
                    }
                    MatterMaterial.SULFUR, MatterMaterial.MAGMA -> when {
                        portion < 23 -> MatterMaterial.MAGMA
                        portion < 45 -> MatterMaterial.BASALT
                        portion < 64 -> MatterMaterial.SULFUR
                        portion < 78 -> MatterMaterial.ASH
                        else -> MatterMaterial.SILICATE
                    }
                    else -> when {
                        radial < .21 && portion < 78 -> MatterMaterial.IRON
                        portion < 36 -> body.material
                        portion < 64 -> MatterMaterial.BASALT
                        portion < 80 -> MatterMaterial.SILICATE
                        portion < 89 -> MatterMaterial.NICKEL
                        portion < 95 -> MatterMaterial.CARBON
                        else -> MatterMaterial.CRYSTAL
                    }
                }
            }
            }
            val mass = body.mass / n
            internalStiffness+=stiffness(material)
            val temperature = if (body.subsurfaceOcean && material == MatterMaterial.WATER)
                max(280f, body.temperature) else body.temperature
            grains.add(SandGrain(nextGrainId(),
                body.x + x, body.y + y,
                body.vx, body.vy,
                mass, mass * .000001 * max(temperature, 1f),
                material, body.id))
        }
        // Start near a rotating virial equilibrium rather than collapsing every
        // freshly seeded planet into a hot core. This is only initial velocity:
        // every packet remains independently integrated, collidable and escapable.
        var cx=0.0;var cy=0.0
        for(i in start until grains.size){cx+=grains[i].x;cy+=grains[i].y}
        cx/=n;cy/=n
        val condensedPlanet = body.nature == CelestialNature.ORDINARY &&
            body.stellarClass == StellarClass.PLANET && !body.material.gas
        val spinFraction = if (condensedPlanet) .48 else .90
        val softRadius = if (condensedPlanet) radiusPerGrain * sqrt(n / .8) * 3.0 else radius
        val soft = smoothSoft(body.mass.toDouble(), softRadius, internalStiffness / n, gConstant * currentGravity)
        val omega = if (continuumPhysics)
            sqrt(smoothFactor(radius * .72, 0.0, soft, gConstant * currentGravity * body.mass)) * spinFraction
        else sqrt(internalStiffness / n)
        for(i in start until grains.size) {
            val p=grains[i];val dx=p.x-cx;val dy=p.y-cy
            p.x=(body.x+dx).toFloat();p.y=(body.y+dy).toFloat()
            p.vx=(body.vx-omega*dy).toFloat();p.vy=(body.vy+omega*dx).toFloat()
        }
    }

    fun perturb(x: Float, y: Float, strength: Float) {
        // External energy from a finger, deliberately softer than the old
        // high-radius pulse which disrupted whole planets.
        for (p in grains) {
            val dx = p.x - x; val dy = p.y - y
            val r2 = dx*dx + dy*dy
            if (r2 < 1e-10f || r2 > .38f*.38f) continue
            val d = sqrt(r2)
            val kick = strength * .18f * (1f - d/.38f)
            p.vx += dx / d * kick
            p.vy += dy / d * kick
        }
    }

    private fun ensureCapacity() {
        val n = grains.size
        if (fx.size < n) {
            val capacity = max(n, fx.size + 256)
            fx = DoubleArray(capacity); fy = DoubleArray(capacity)
            next = IntArray(capacity); cxCell = IntArray(capacity); cyCell = IntArray(capacity)
            startX = FloatArray(capacity); startY = FloatArray(capacity)
            interruptedPath = BooleanArray(capacity)
            packedRadii = DoubleArray(capacity)
        }
    }

    /** Recalculate each gravitational source from REAL particle masses. */
    private fun buildCenters() {
        centers.clear()
        looseMass=0.0;looseX=0.0;looseY=0.0
        for (c in centersById.values) {
            c.count=0;c.spread=0.0;c.packingAreaPerPi=0.0;c.composition.fill(0.0)
            c.mass = 0.0; c.x = 0.0; c.y = 0.0; c.vx = 0.0; c.vy = 0.0
            c.heat = 0.0; c.radiativeDelta = 0.0
            c.stiffness = 0.0; c.damping = 0.0; c.recoilX = 0.0; c.recoilY = 0.0
        }
        if (grainCenters.size < grains.size)
            grainCenters = arrayOfNulls(max(grains.size, grainCenters.size + 256))
        for (i in grains.indices) {
            val p = grains[i]
            if (p.owner < 0) {
                grainCenters[i] = null
                if(continuumPhysics){looseMass+=p.mass;looseX+=p.mass.toDouble()*p.x;looseY+=p.mass.toDouble()*p.y}
                continue
            }
            val c = centersById.getOrPut(p.owner) {
                Center(p.owner)
            }
            grainCenters[i] = c
            val m = p.mass.toDouble()
            if (c.mass == 0.0) centers.add(c)
            if (continuumPhysics) {
                c.count++
                c.composition[p.material.ordinal] += m
                c.spread += m * (p.x.toDouble() * p.x + p.y.toDouble() * p.y)
                val radius = p.packingRadius
                c.packingAreaPerPi += radius * radius
            }
            c.stiffness += m * materialStiffness[p.material.ordinal]
            c.damping += m * materialDamping[p.material.ordinal]
            c.mass += m
            c.heat += p.heat
            c.x += p.x*m; c.y += p.y*m
            c.vx += p.vx*m; c.vy += p.vy*m
        }
        val cached=centersById.entries.iterator()
        while(cached.hasNext()) {
            val entry=cached.next()
            if(entry.value.mass<=0){centralRadius.remove(entry.key);cached.remove()}
        }
        for (c in centers) {
            if (c.mass <= 0) continue
            c.x /= c.mass; c.y /= c.mass
            c.vx /= c.mass; c.vy /= c.mass
            c.r = if(continuumPhysics)sqrt((c.spread/c.mass-c.x*c.x-c.y*c.y).coerceAtLeast(0.0))*1.55+.003 else centralRadius[c.id] ?: .014
            c.stiffness /= c.mass
            c.damping /= c.mass
            if (continuumPhysics) {
                // A fixed reference area for the current mass and materials.
                // Eccentric debris does not inflate the inner gravity scale.
                val packingRadius = sqrt(c.packingAreaPerPi / .8)
                c.soft = smoothSoft(c.mass, packingRadius * 3.0, c.stiffness, gConstant * currentGravity)
            }
        }
        if(looseMass>0){looseX/=looseMass;looseY/=looseMass}
    }

    private fun cell(value: Float): Int =
        kotlin.math.floor(value.toDouble() / contactSize).toInt()
    private fun hash(x: Int, y: Int): Int =
        ((x * 73856093) xor (y * 19349663)) and cellMask
    private fun contactIndex(rank: Int): Int {
        val index = contactStart + rank
        return if (index >= grains.size) index - grains.size else index
    }

    private fun contactRank(index: Int): Int {
        val rank = index - contactStart
        return if (rank < 0) rank + grains.size else rank
    }

    private fun indexContacts() {
        java.util.Arrays.fill(cellHeads, -1)
        for (rank in grains.indices) {
            val i = contactIndex(rank)
            val p = grains[i]
            val x = cell(p.x); val y = cell(p.y)
            cxCell[i] = x; cyCell[i] = y
            val bucket = hash(x, y)
            next[i] = cellHeads[bucket]; cellHeads[bucket] = i
        }
    }

    private fun thermalPotential(type: MatterMaterial): Double = when (type) {
        MatterMaterial.IRON -> .000310
        MatterMaterial.OXYGEN -> .000160
        MatterMaterial.HYDROGEN -> .000080
        MatterMaterial.METHANE -> .000250
        MatterMaterial.WATER -> .000030
        MatterMaterial.STEAM -> .000150
        MatterMaterial.PLASMA -> .000220
        MatterMaterial.OXIDE -> .000070
        MatterMaterial.GLASS -> .000090
        MatterMaterial.NICKEL -> .000280
        MatterMaterial.BASALT -> .000035
        MatterMaterial.AMMONIA -> .000175
        MatterMaterial.ORGANICS -> .000240
        MatterMaterial.MAGMA -> .000240
        MatterMaterial.ASH -> .000025
        MatterMaterial.CRYSTAL -> .000005
        else -> 0.0
    }

    internal fun reactPair(a: SandGrain, b: SandGrain): Boolean {
        val t = .5 * (a.heat/a.mass + b.heat/b.mass) / .000001
        if(advancedMatter){val changed=MixtureChemistry.react(a,b,::thermalPotential);if(changed)reactions++;return changed}
        if(continuumPhysics) {
            // Only a whole-packet reaction with the correct elemental ratio
            // is representable without a species mixture. Do not fake chemistry.
            val hydrogen=if(a.material==MatterMaterial.HYDROGEN)a else if(b.material==MatterMaterial.HYDROGEN)b else return false
            val oxygen=if(a.material==MatterMaterial.OXYGEN)a else if(b.material==MatterMaterial.OXYGEN)b else return false
            if(kotlin.math.abs(oxygen.mass/hydrogen.mass-8f)>.0001f)return false
        }
        val ma = a.material; val mb = b.material
        fun pair(x: MatterMaterial, y: MatterMaterial) =
            (ma == x && mb == y) || (ma == y && mb == x)
        val product = when {
            pair(MatterMaterial.IRON, MatterMaterial.OXYGEN) && t > 470 ->
                MatterMaterial.OXIDE to MatterMaterial.OXIDE
            pair(MatterMaterial.HYDROGEN, MatterMaterial.OXYGEN) && t > 700 ->
                MatterMaterial.STEAM to MatterMaterial.STEAM
            pair(MatterMaterial.METHANE, MatterMaterial.OXYGEN) && t > 850 ->
                MatterMaterial.CARBON to MatterMaterial.STEAM
            pair(MatterMaterial.IRON, MatterMaterial.SILICATE) && t > 950 ->
                MatterMaterial.IRON to MatterMaterial.MINERAL
            pair(MatterMaterial.NICKEL, MatterMaterial.OXYGEN) && t > 650 ->
                MatterMaterial.OXIDE to MatterMaterial.OXIDE
            pair(MatterMaterial.CARBON, MatterMaterial.OXYGEN) && t > 1050 ->
                MatterMaterial.ASH to MatterMaterial.ASH
            pair(MatterMaterial.ORGANICS, MatterMaterial.OXYGEN) && t > 760 ->
                MatterMaterial.CARBON to MatterMaterial.STEAM
            pair(MatterMaterial.METHANE, MatterMaterial.PLASMA) && t > 1800 ->
                MatterMaterial.CARBON to MatterMaterial.HYDROGEN
            pair(MatterMaterial.AMMONIA, MatterMaterial.PLASMA) && t > 2000 ->
                MatterMaterial.HYDROGEN to MatterMaterial.HELIUM
            else -> return false
        }
        val delta = a.mass * (thermalPotential(ma) -
            thermalPotential(product.first)) +
            b.mass * (thermalPotential(mb) -
                thermalPotential(product.second))
        val heat = a.heat + b.heat
        if (delta < -heat) return false
        val ratio = if (heat > 0) a.heat / heat else .5
        a.heat = max(0.0, a.heat + delta * ratio)
        b.heat = max(0.0, b.heat + delta * (1.0 - ratio))
        a.material = product.first; b.material = product.second
        reactions++
        return true
    }

    private fun phaseChange(p: SandGrain) {
        if(p.mixture!=null){if(advancedMatter && MixtureChemistry.equilibrate(p,::thermalPotential))phaseTransitions++;return}
        val t = p.heat / (p.mass * .000001)
        val new = when (p.material) {
            MatterMaterial.ICE -> if (t >= 290) MatterMaterial.WATER else null
            MatterMaterial.WATER -> when {
                t > 420 -> MatterMaterial.STEAM
                t < 260 -> MatterMaterial.ICE
                else -> null
            }
            MatterMaterial.STEAM -> if (t < 295) MatterMaterial.WATER else null
            MatterMaterial.HYDROGEN -> if (t > 4000) MatterMaterial.PLASMA else null
            MatterMaterial.PLASMA -> if (t < 2500) MatterMaterial.HYDROGEN else null
            MatterMaterial.SILICATE -> if (t > 1700) MatterMaterial.GLASS else null
            MatterMaterial.GLASS -> if (t < 1400) MatterMaterial.SILICATE else null
            MatterMaterial.BASALT -> if (t > 1900) MatterMaterial.MAGMA else null
            MatterMaterial.MAGMA -> if (t < 1100) MatterMaterial.BASALT else null
            MatterMaterial.ORGANICS -> if (t > 1100) MatterMaterial.CARBON else null
            MatterMaterial.MINERAL -> if (t < 240) MatterMaterial.CRYSTAL else null
            MatterMaterial.CRYSTAL -> if (t > 550) MatterMaterial.MINERAL else null
            else -> null
        } ?: return
        val delta = (thermalPotential(new) -
            thermalPotential(p.material)) * p.mass
        if (delta > p.heat) return
        p.heat = max(0.0, p.heat - delta)
        p.material = new
        phaseTransitions++
    }

    private fun releaseEventHeat(event: CosmicEpisode) {
        if (event.kind == CosmicEventKind.QUIET ||
            event.kind == CosmicEventKind.METEORS ||
            (event.kind==CosmicEventKind.SUPERNOVA && event.sourceOwner<0)) return
        val repeat = event.kind == CosmicEventKind.PULSAR ||
            event.kind == CosmicEventKind.QUASAR_JET ||
            event.kind == CosmicEventKind.MAGNETAR_FLARE ||
            event.kind == CosmicEventKind.SOLAR_WIND
        val k = event.serial * 128 +
            if (repeat) (event.age / .7f).toInt() else 0
        if (pulseKey == k) return
        pulseKey = k
        val radius2 = event.intensity.radius * event.intensity.radius
        if (event.kind == CosmicEventKind.IONIZATION_FRONT) {
            // Reallocate real gas heat before phase changes; each
            // ionization spends its chemical potential. No new mass.
            var donorHeat = 0.0
            var donorCount = 0
            for (p in grains) {
                val dx = p.x - event.x; val dy = p.y - event.y
                if (dx*dx + dy*dy > radius2) continue
                if (p.material != MatterMaterial.PLASMA ||
                    donorCount >= 120) continue
                val released = p.heat *
                    (.012*event.intensity.heatFactor).coerceIn(.01,.09)
                p.heat -= released
                donorHeat += released
                donorCount++
            }
            val targets = grains.asSequence()
                .filter { p ->
                    val dx=p.x-event.x; val dy=p.y-event.y
                    dx*dx+dy*dy <= radius2 &&
                        p.material == MatterMaterial.HYDROGEN
                }.take(150).toList()
            if (targets.isNotEmpty()) {
                val per = donorHeat/targets.size
                targets.forEach { p ->
                    p.heat += per
                    phaseChange(p)
                }
            } else {
                // Return untransferred heat locally; the event cannot
                // conjure a sink if no physical hydrogen is present.
                if (donorCount>0) {
                    val donors=grains.filter { p ->
                        val dx=p.x-event.x; val dy=p.y-event.y
                        dx*dx+dy*dy <= radius2 &&
                            p.material==MatterMaterial.PLASMA
                    }.take(donorCount)
                    donors.forEach { it.heat += donorHeat/donorCount }
                }
            }
            return
        }
        if (event.kind == CosmicEventKind.CRYO_TIDE ||
            event.kind == CosmicEventKind.CRYSTALLIZATION ||
            event.kind == CosmicEventKind.STELLAR_NURSERY) {
            // Radiative cooling into the external environment: no fictitious
            // new ice or matter, and escaped heat is tracked explicitly.
            val fraction = (if (event.kind == CosmicEventKind.CRYO_TIDE)
                .07 else .024) * event.intensity.heatFactor
            val cooling = fraction.coerceIn(.015, .50)
            for (p in grains) {
                val dx = p.x - event.x; val dy = p.y - event.y
                if (dx*dx + dy*dy > radius2) continue
                val emitted = p.heat * cooling
                p.heat -= emitted
                radiatedHeat += emitted
                phaseChange(p)
            }
            return
        }
        if (event.kind == CosmicEventKind.THERMAL_SPIKE) {
            // A shock converts RELATIVE mechanical motion into heat.
            // Momentum of each pair is preserved; no energy is added.
            var first: SandGrain? = null
            var handled = 0
            for (p in grains) {
                val dx = p.x - event.x; val dy = p.y - event.y
                if (dx*dx + dy*dy > radius2) continue
                val a = first
                if (a == null) { first = p; continue }
                first = null
                val invA = 1.0 / a.mass; val invB = 1.0 / p.mass
                val mu = 1.0 / (invA + invB)
                val relativeX = (p.vx-a.vx).toDouble()
                val relativeY = (p.vy-a.vy).toDouble()
                val damp = (.08 * event.intensity.heatFactor)
                    .coerceIn(.015, .65)
                val distance = hypot(p.x-a.x,p.y-a.y).coerceAtLeast(1e-7f)
                val nx = (p.x-a.x)/distance; val ny = (p.y-a.y)/distance
                val normalSpeed = relativeX*nx+relativeY*ny
                val jx = mu*damp*normalSpeed*nx
                val jy = mu*damp*normalSpeed*ny
                a.vx = (a.vx+jx*invA).toFloat()
                a.vy = (a.vy+jy*invA).toFloat()
                p.vx = (p.vx-jx*invB).toFloat()
                p.vy = (p.vy-jy*invB).toFloat()
                val lost = .5*mu*normalSpeed*normalSpeed*(2*damp-damp*damp)
                a.heat += lost * .5
                p.heat += lost * .5
                if (++handled >= 512) break
            }
            return
        }
        if (event.kind !in listOf(
            CosmicEventKind.PULSAR, CosmicEventKind.QUASAR_JET,
            CosmicEventKind.NOVA, CosmicEventKind.PLASMA_STORM,
            CosmicEventKind.SOLAR_FLARE, CosmicEventKind.COMET_SWARM,
            CosmicEventKind.GALAXY_COLLISION,
            CosmicEventKind.PARTICLE_CASCADE,
            CosmicEventKind.REACTION, CosmicEventKind.NEBULA,
            CosmicEventKind.SINGULARITY, CosmicEventKind.COSMIC_SHOCK,
            CosmicEventKind.MAGNETAR_FLARE, CosmicEventKind.SOLAR_WIND,
            CosmicEventKind.TIDAL_PULSE,CosmicEventKind.SUPERNOVA
        )) return
        var previous = -1
        var activated = 0
        for (i in grains.indices) {
            val p = grains[i]
            if(event.kind==CosmicEventKind.SUPERNOVA && p.owner!=event.sourceOwner)continue
            val dx = p.x - event.x; val dy = p.y - event.y
            if (dx*dx + dy*dy > radius2 || p.heat <= 0.0) continue
            if (repeat && !p.material.gas) continue
            if (previous < 0) { previous = i; continue }
            val a = grains[previous]; val b = p; previous = -1
            // Power classes modulate EXISTING thermal energy; a giant
            // flare can spend more heat than a faint flash, never create it.
            val energy = (a.heat + b.heat) *
                ((if(event.kind==CosmicEventKind.SUPERNOVA).22 else if(repeat).018 else .035)*
                    event.intensity.heatFactor).coerceAtMost(if(event.kind==CosmicEventKind.SUPERNOVA).8 else .23)
            if (energy <= 0) continue
            val inv = 1.0/a.mass + 1.0/b.mass
            val separation = hypot(b.x-a.x, b.y-a.y).coerceAtLeast(1e-7f)
            val pairNx = (b.x-a.x)/separation
            val pairNy = (b.y-a.y)/separation
            val rv = (b.vx-a.vx)*pairNx + (b.vy-a.vy)*pairNy
            val dir = if (rv < 0) -1 else 1
            val speed = abs(rv)
            val impulse = (sqrt(speed*speed+2*inv*energy) - speed) / inv
            if (!impulse.isFinite() || impulse <= 0) continue
            val lost = speed*impulse + .5*inv*impulse*impulse
            val fraction = a.heat / (a.heat + b.heat)
            a.heat = max(0.0, a.heat - lost*fraction)
            b.heat = max(0.0, b.heat - lost*(1-fraction))
            a.vx = (a.vx - impulse/a.mass*pairNx*dir).toFloat()
            a.vy = (a.vy - impulse/a.mass*pairNy*dir).toFloat()
            b.vx = (b.vx + impulse/b.mass*pairNx*dir).toFloat()
            b.vy = (b.vy + impulse/b.mass*pairNy*dir).toFloat()
            if(event.kind==CosmicEventKind.SUPERNOVA) {a.owner=-1;b.owner=-1}
            if (++activated >= if (repeat) 48 else 128) break
        }
    }

    private fun releaseExternalRadiation(event:CosmicEpisode) {
        if(event.kind!=CosmicEventKind.GAMMA_BURST &&
            event.kind!=CosmicEventKind.DISTANT_CLUSTER_BURST && event.kind!=CosmicEventKind.KILONOVA &&
            !(event.kind==CosmicEventKind.SUPERNOVA && event.sourceOwner<0))return
        if(exposureSerial!=event.serial){exposureSerial=event.serial;exposedGrains.clear()}
        for(p in grains) {
            if(p.id in exposedGrains)continue
            val exposure=radiationExposure(event,p.x,p.y)
            if(exposure<=0)continue
            val heat=p.mass*.000001*(exposure*event.intensity.heatFactor*4200).coerceAtMost(24000.0)
            p.heat+=heat;externalRadiationEnergy+=heat;exposedGrains.add(p.id)
            phaseChange(p)
        }
    }

    private fun advanceFront(event: CosmicEpisode, dt: Float) {
        val profile = event.kind.frontProfile ?: return
        if (exposureSerial != event.serial) {
            exposureSerial = event.serial
            exposedGrains.clear()
        }
        val from = profile.radius(((event.age - dt) / event.duration).coerceIn(0f, 1f), event.intensity.radius)
        val to = profile.radius(event.progress, event.intensity.radius)
        val inner = (min(from, to) - .008f).coerceAtLeast(0f)
        val outer = max(from, to) + .008f
        val innerSquared = inner * inner
        val outerSquared = outer * outer
        val axisX = cos(event.axis)
        val axisY = sin(event.axis)
        val intensity = sqrt(event.intensity.heatFactor)
        for (p in grains) {
            // The driver acts on the surrounding medium. A compact source is
            // never kicked by its own front or transformed by phase changes.
            if (event.sourceOwner >= 0 && p.owner == event.sourceOwner) continue
            val x = p.x - event.x
            val y = p.y - event.y
            val squared = x*x + y*y
            if (squared < max(innerSquared, 1e-10f) || squared > outerSquared) continue
            val distance = sqrt(squared)
            val nx = x / distance
            val ny = y / distance
            val angular = profile.angularStrength(abs(nx * axisX + ny * axisY))
            if (angular <= 0f || !exposedGrains.add(p.id)) continue
            val response = angular * intensity / (1.0 + 3.0 * distance)
            val kick = profile.velocity * response
            val oldVx = p.vx.toDouble()
            val oldVy = p.vy.toDouble()
            p.vx = (oldVx + nx * kick).toFloat()
            p.vy = (oldVy + ny * kick).toFloat()
            val kineticChange = .5 * p.mass *
                (p.vx.toDouble()*p.vx + p.vy.toDouble()*p.vy - oldVx*oldVx - oldVy*oldVy)
            val heat = p.mass * profile.heating * response
            p.heat += heat + max(0.0, -kineticChange)
            externalFrontEnergy += heat + max(0.0, kineticChange)
        }
    }

    data class Accretion(val consumedMass:Double=0.0,val spin:Double=0.0,
        val removedOwners:Set<Int> = emptySet())

    /** A collapsed core replaces captured packets with their actual total mass.
     * COM, momentum and orbital angular momentum (returned as intrinsic spin)
     * are accounted for. Relative kinetic energy becomes heat/radiation. */
    fun accrete(coreOwner:Int,radius:Float,otherHorizons:Map<Int,Float> = emptyMap()):Accretion {
        val coreIndex=grains.indexOfFirst {it.owner==coreOwner}
        if(coreIndex<0 || radius<=0)return Accretion()
        val core=grains[coreIndex];val captured=ArrayList<Int>()
        var mass=core.mass.toDouble();var mx=mass*core.x;var my=mass*core.y
        var px=mass*core.vx;var py=mass*core.vy;var heat=core.heat
        var chemical=MixtureChemistry.chemical(core,::thermalPotential) ?: mass*thermalPotential(core.material)
        var kinetic=.5*mass*(core.vx*core.vx+core.vy*core.vy)
        var angular=mass*(core.x.toDouble()*core.vy-core.y.toDouble()*core.vx)
        for(i in grains.indices) {
            val p=grains[i]
            val reach=radius+(otherHorizons[p.owner] ?: 0f)
            val dx=p.x-core.x;val dy=p.y-core.y
            if(p.owner==coreOwner || dx*dx+dy*dy>=reach*reach)continue
            captured.add(i)
            val m=p.mass.toDouble();mass+=m;mx+=m*p.x;my+=m*p.y;px+=m*p.vx;py+=m*p.vy
            heat+=p.heat;chemical+=MixtureChemistry.chemical(p,::thermalPotential) ?: m*thermalPotential(p.material);kinetic+=.5*m*(p.vx*p.vx+p.vy*p.vy)
            angular+=m*(p.x.toDouble()*p.vy-p.y.toDouble()*p.vx)
        }
        if(captured.isEmpty())return Accretion()
        val vx=px/mass;val vy=py/mass;val x=mx/mass;val y=my/mass
        val dissipated=(kinetic-.5*mass*(vx*vx+vy*vy)).coerceAtLeast(0.0)
        val owners=captured.map {grains[it].owner}.toSet()
        val mix=if(advancedMatter)MixtureChemistry.combine(listOf(core)+captured.map{grains[it]}) else null
        val merged=SandGrain(core.id,x.toFloat(),y.toFloat(),vx.toFloat(),vy.toFloat(),mass.toFloat(),heat,if(advancedMatter)MatterMaterial.CARBON else core.material,coreOwner,mix)
        merged.heat=(heat+dissipated*.8+chemical-(MixtureChemistry.chemical(merged,::thermalPotential) ?: mass*thermalPotential(core.material))).coerceAtLeast(0.0)
        grains[coreIndex]=merged
        radiatedHeat+=dissipated*.2
        // One stable linear compaction; repeated removeAt shifts the tail
        // thousands of times during a large capture and causes visible stalls.
        var write=0;var nextCaptured=0
        for(read in grains.indices) {
            if(nextCaptured<captured.size && read==captured[nextCaptured])nextCaptured++
            else {if(write!=read)grains[write]=grains[read];write++}
        }
        grains.subList(write,grains.size).clear()
        return Accretion(mass-core.mass,angular-mass*(x*vy-y*vx),owners)
    }

    /** Transfer a bounded portion of remnant heat to nearby disk packets.
     * Unabsorbed light enters the radiation ledger. No invented energy/mass. */
    fun releaseMergerFlare(coreOwner:Int,radius:Float=.32f):Double {
        val core=grains.firstOrNull {it.owner==coreOwner} ?: return 0.0
        val released=core.heat*.08
        if(released<=0)return 0.0
        core.heat-=released
        var weight=0.0
        for(p in grains)if(p.owner!=coreOwner) {
            val dx=p.x-core.x;val dy=p.y-core.y
            val d2=dx*dx+dy*dy
            if(d2<radius*radius)weight+=p.mass*(1-d2/(radius*radius))
        }
        val absorbed=if(weight>0)released*.65 else 0.0
        if(weight>0)for(p in grains)if(p.owner!=coreOwner) {
            val dx=p.x-core.x;val dy=p.y-core.y;val d2=dx*dx+dy*dy
            if(d2<radius*radius)p.heat+=absorbed*p.mass*(1-d2/(radius*radius))/weight
        }
        radiatedHeat+=released-absorbed
        return released
    }

    /** External engineering energy from a civilisation's finite resource budget.
     * Radial zero-net-momentum impulses split/deflect real packets. */
    fun disruptBody(owner:Int,energy:Double):Boolean {
        if(!energy.isFinite() || energy<=0)return false
        val selected=grains.filter {it.owner==owner}
        if(selected.size<2)return false
        val mass=selected.sumOf {it.mass.toDouble()}
        val cx=selected.sumOf {it.mass.toDouble()*it.x}/mass
        val cy=selected.sumOf {it.mass.toDouble()*it.y}/mass
        val vx=selected.sumOf {it.mass.toDouble()*it.vx}/mass
        val vy=selected.sumOf {it.mass.toDouble()*it.vy}/mass
        val ux=DoubleArray(selected.size);val uy=DoubleArray(selected.size)
        var meanX=0.0;var meanY=0.0;var binding=0.0
        for(i in selected.indices) {
            val p=selected[i];val dx=p.x-cx;val dy=p.y-cy;val d=hypot(dx,dy)
            if(d>1e-10){ux[i]=dx/d;uy[i]=dy/d}
            meanX+=p.mass*ux[i];meanY+=p.mass*uy[i]
            binding+=.5*p.mass*stiffness(p.material)*(dx*dx+dy*dy)
        }
        meanX/=mass;meanY/=mass
        var a=0.0;var b=0.0
        for(i in selected.indices) {
            ux[i]-=meanX;uy[i]-=meanY
            val p=selected[i]
            a+=.5*p.mass*(ux[i]*ux[i]+uy[i]*uy[i])
            b+=p.mass*((p.vx-vx)*ux[i]+(p.vy-vy)*uy[i])
        }
        if(continuumPhysics) {
            buildCenters();centersById[owner]?.let{c->binding=selected.sumOf{p->-p.mass*smoothPotential(p.x-c.x,p.y-c.y,c.soft,gConstant*currentGravity*c.mass)}}
        }
        if(a<1e-15)return false
        val scale=(-b+sqrt(b*b+4*a*energy))/(2*a)
        for(i in selected.indices) {
            val p=selected[i]
            p.vx=(p.vx+scale*ux[i]).toFloat();p.vy=(p.vy+scale*uy[i]).toFloat()
            if(energy>binding)p.owner=-1
        }
        return true
    }

    /** Scaled stellar death. The inner fraction becomes one real gravitating
     * remnant; the remaining packets escape as ejecta. Mass and COM momentum
     * remain in the solver. Relative motion becomes heat; the subgrid binding
     * energy is approximate (not a relativistic stellar structure model). */
    fun formRemnant(body:CelestialBody):CelestialBody? {
        val group=grains.filter {it.owner==body.id}
        if(group.isEmpty())return null
        if(continuumPhysics && (body.stellarClass!=StellarClass.STAR || body.nature!=CelestialNature.ORDINARY || group.size<16 || body.mass<2f))return null
        val heat=group.sumOf{it.heat}
        if(group.size>1 && disruptBody(body.id,heat*.20))group.forEach{it.heat*=.80}
        val ordered=group.sortedBy{val dx=it.x-body.x;val dy=it.y-body.y;dx*dx+dy*dy}
        val inner=ordered.take((group.size*.68).toInt().coerceIn(1,group.size))
        val mass=inner.sumOf{it.mass.toDouble()}
        val x=inner.sumOf{it.mass.toDouble()*it.x}/mass;val y=inner.sumOf{it.mass.toDouble()*it.y}/mass
        val vx=inner.sumOf{it.mass.toDouble()*it.vx}/mass;val vy=inner.sumOf{it.mass.toDouble()*it.vy}/mass
        val thermal=inner.sumOf{it.heat+(MixtureChemistry.chemical(it,::thermalPotential) ?: it.mass*thermalPotential(it.material))+.5*it.mass*((it.vx-vx)*(it.vx-vx)+(it.vy-vy)*(it.vy-vy))}
        val spin=inner.sumOf{it.mass*((it.x-x)*(it.vy-vy)-(it.y-y)*(it.vx-vx))}
        val ids=inner.mapTo(HashSet<Int>()){it.id}
        group.forEach{it.owner=-1}
        grains.removeAll{it.id in ids}
        val core=SandGrain(inner.minOf{it.id},x.toFloat(),y.toFloat(),vx.toFloat(),vy.toFloat(),mass.toFloat(),thermal,MatterMaterial.CARBON,body.id,if(advancedMatter)MixtureChemistry.combine(inner) else null)
        if(advancedMatter)core.heat=(thermal-(MixtureChemistry.chemical(core,::thermalPotential) ?: 0.0)).coerceAtLeast(0.0)
        grains.add(core);grains.sortBy{it.id};centralRadius[body.id]=.003
        val nature=when {body.mass>=8f->CelestialNature.BLACK_HOLE;body.mass>=4f->CelestialNature.NEUTRON_STAR;else->CelestialNature.WHITE_DWARF}
        releaseMergerFlare(body.id)
        return body.copy(mass=core.mass,x=core.x,y=core.y,vx=core.vx,vy=core.vy,temperature=(core.heat/(core.mass*.000001)).toFloat(),nature=nature,spinAngularMomentum=body.spinAngularMomentum+spin,stellarClass=StellarClass.STAR)
    }

    /** Isotropic stellar heating and radiative cooling of ordinary worlds.
     * Warmth is transferred from the actual star's finite thermal reservoir;
     * cooling is recorded in radiatedHeat. This supplies a stable climate after
     * initial gravitational settling without setting temperatures by fiat. */
    fun exchangeStellarRadiation(bodies:List<CelestialBody>,dt:Float) {
        if(dt<=0 || !dt.isFinite())return
        buildCenters()
        val sources=bodies.filter {it.stellarClass==StellarClass.STAR && it.nature!=CelestialNature.BLACK_HOLE && it.temperature>1000}
        val fraction=1-kotlin.math.exp(-dt/7.0)
        for(body in bodies) {
            if(body.stellarClass!=StellarClass.PLANET || body.nature!=CelestialNature.ORDINARY)continue
            val owner=centersById[body.id]?.takeIf {it.mass>0} ?: continue
            var source: CelestialBody? = null
            var luminosity = 0.0
            var strongestFlux = 0.0
            for (star in sources) {
                val dx = star.x - body.x
                val dy = star.y - body.y
                val relativeTemp = star.temperature / 5000.0
                val light = star.mass / 9.0 * relativeTemp * relativeTemp * relativeTemp * relativeTemp
                val visible = if (continuumPhysics) visibleStarlight(star, body, bodies) else 1.0
                val flux = light * visible / (dx * dx + dy * dy + .0001)
                if (flux > strongestFlux) {
                    source = star
                    luminosity = light * visible
                    strongestFlux = flux
                }
            }
            val equilibrium = if (source == null) 70.0 else {
                val distance = hypot(body.x - source.x, body.y - source.y).coerceAtLeast(.025f)
                (288 * Math.pow(luminosity.coerceAtLeast(.0001), .25) * sqrt(.235 / distance) *
                    body.climateFactor.coerceIn(.3f, 2f)).coerceIn(70.0, 2200.0)
            }
            val delta=(owner.mass*.000001*equilibrium-owner.heat)*fraction
            if(delta<0) {
                val emitted=min(-delta,(owner.heat+owner.radiativeDelta).coerceAtLeast(0.0))
                owner.radiativeDelta-=emitted
                radiatedHeat+=emitted
            } else if(source!=null) {
                val donor=centersById[source.id] ?: continue
                val transferred=min(delta,(donor.heat+donor.radiativeDelta).coerceAtLeast(0.0)*.02)
                donor.radiativeDelta-=transferred
                owner.radiativeDelta+=transferred
            }
        }
        // Reuse source aggregates: no boxed Double/hash-map allocation per grain.
        for(p in grains) {
            val owner=centersById[p.owner] ?: continue
            val delta=owner.radiativeDelta
            if(delta>=0)p.heat+=delta*p.mass/owner.mass
            else p.heat=(p.heat*(1+delta/owner.heat.coerceAtLeast(1e-30))).coerceAtLeast(0.0)
        }
    }

    /** Geometric, disc-averaged attenuation in the simulation plane. */
    private fun visibleStarlight(source: CelestialBody, target: CelestialBody, bodies: List<CelestialBody>): Double {
        val x = (target.x - source.x).toDouble()
        val y = (target.y - source.y).toDouble()
        val distance2 = x * x + y * y
        if (distance2 < 1e-8) return 1.0
        val distance = sqrt(distance2)
        val sourceRadius = structureRadius(source)
        val targetRadius = surfaceReadings[target.id]?.radius ?: structureRadius(target).toDouble()
        var transmission = 1.0
        for (blocker in bodies) {
            if (blocker.id == source.id || blocker.id == target.id || blocker.stellarClass != StellarClass.PLANET) continue
            val dx = blocker.x - source.x
            val dy = blocker.y - source.y
            val t = (dx * x + dy * y) / distance2
            if (t <= 0 || t >= 1) continue
            val reading = surfaceReadings[blocker.id]
            // Gas or detached particles do not cast an opaque planetary shadow.
            if (reading != null && reading.connectedMass < blocker.mass * .5) continue
            val radius = reading?.radius ?: structureRadius(blocker).toDouble()
            val offset = abs(dx * y - dy * x) / distance
            val beam = (sourceRadius * (1 - t) + targetRadius * t).coerceAtLeast(.001)
            val overlap = (min(beam, offset + radius) - max(-beam, offset - radius)).coerceAtLeast(0.0)
            transmission *= 1.0 - overlap / (2 * beam)
        }
        return transmission
    }

    private fun stiffness(material: MatterMaterial): Double = when (material) {
        MatterMaterial.IRON, MatterMaterial.NICKEL, MatterMaterial.CRYSTAL -> 5.6
        MatterMaterial.ROCK, MatterMaterial.BASALT, MatterMaterial.SILICATE -> 4.5
        MatterMaterial.ICE, MatterMaterial.MINERAL -> 3.35
        MatterMaterial.WATER, MatterMaterial.MAGMA -> 2.05
        else -> if (material.gas) 1.25 else 3.3
    }

    private fun damping(material: MatterMaterial): Double = when (material) {
        MatterMaterial.WATER, MatterMaterial.MAGMA -> .53
        MatterMaterial.ICE -> .38
        MatterMaterial.IRON, MatterMaterial.NICKEL -> .22
        else -> if (material.gas) .08 else .28
    }

    /** Gradient of the SAME softened, symmetrized cloud potential as totalEnergy.
     * Each particle/source interaction applies its reaction to the source's
     * real mass. This retains tidal gradients, linear AND angular momentum;
     * no global drift correction or invisible mass is necessary. */
    private fun accelerations(gravity: Float) {
        val g = gConstant * gravity
        val beginning = System.nanoTime()
        var visits = grains.size.toLong() * centers.size
        for (c in centers) { c.recoilX = 0.0; c.recoilY = 0.0 }
        for (i in grains.indices) {
            val p = grains[i]
            val own = grainCenters[i]
            val x = p.x.toDouble()
            val y = p.y.toDouble()
            val mass = p.mass.toDouble()
            var ax = 0.0
            var ay = 0.0
            if (own != null) {
                val dx=own.x-x;val dy=own.y-y
                val factor=if(continuumPhysics)smoothFactor(dx,dy,own.soft,g*own.mass) else own.stiffness
                ax=factor*dx;ay=factor*dy
                if(continuumPhysics){own.recoilX-=ax*mass/own.mass;own.recoilY-=ay*mass/own.mass}
                visits--
            }
            val fieldScale = if (own == null) g else g * .5
            for (j in centers.indices) {
                val c = centers[j]
                if (c === own) continue
                val dx = c.x - x
                val dy = c.y - y
                val r2 = dx*dx + dy*dy + orbitalSoft2
                val field = fieldScale / (r2 * sqrt(r2))
                val acceleration = field * c.mass
                val recoil = field * mass
                ax += acceleration * dx
                ay += acceleration * dy
                c.recoilX -= recoil * dx
                c.recoilY -= recoil * dy
            }
            fx[i] = ax
            fy[i] = ay
        }
        gravityVisits = visits
        for (i in grains.indices) {
            val c = grainCenters[i] ?: continue
            fx[i] += c.recoilX
            fy[i] += c.recoilY
        }
        if(continuumPhysics && looseMass>0)freeMatterGravity.evaluate(grains,g,fx,fy)
        lastGravityMs = (System.nanoTime() - beginning) / 1e6
    }

    private fun refreshCenterVelocities() {
        for (c in centers) {
            c.vx = 0.0
            c.vy = 0.0
        }
        for (i in grains.indices) {
            val c = grainCenters[i] ?: continue
            val p = grains[i]
            val mass = p.mass.toDouble()
            c.vx += p.vx * mass
            c.vy += p.vy * mass
        }
        for (c in centers) {
            c.vx /= c.mass
            c.vy /= c.mass
        }
    }

    /** Viscous motion around each cloud's orbit and spin becomes heat. */
    private fun dissipate(h: Double) {
        for (c in centers) {
            c.angular = 0.0
            c.inertia = 0.0
            c.decay = kotlin.math.exp(-c.damping * h)
        }
        for (i in grains.indices) {
            val c = grainCenters[i] ?: continue
            val p = grains[i]
            val dx = p.x-c.x
            val dy = p.y-c.y
            c.angular += p.mass*(dx*(p.vy-c.vy)-dy*(p.vx-c.vx))
            c.inertia += p.mass*(dx*dx+dy*dy)
        }
        for (c in centers) c.spin = if (c.inertia > 1e-15) c.angular/c.inertia else 0.0
        for (i in grains.indices) {
            val c = grainCenters[i] ?: continue
            val p = grains[i]
            val rigidX = c.vx-c.spin*(p.y-c.y)
            val rigidY = c.vy+c.spin*(p.x-c.x)
            val vx = p.vx-rigidX
            val vy = p.vy-rigidY
            p.vx = (rigidX + vx * c.decay).toFloat()
            p.vy = (rigidY + vy * c.decay).toFloat()
            p.heat += .5 * p.mass * (vx*vx + vy*vy) * (1.0 - c.decay*c.decay)
        }
    }

    private fun sweptImpact(
        i: Int, j: Int, dx: Float, dy: Float, distance2: Float, radius2: Double
    ): Double {
        val x = (startX[j] - startX[i]).toDouble()
        val y = (startY[j] - startY[i]).toDouble()
        val u = dx - x
        val v = dy - y
        val motion2 = u*u + v*v
        if (motion2 < radius2 * .35) return 1.0
        val approach = x*u + y*v
        if (approach >= 0.0) return 1.0
        val gap = x*x + y*y - radius2
        if (gap <= 0.0) return if (x*dx + y*dy <= 0.0) 0.0 else 1.0
        if (distance2 < radius2 && x*dx + y*dy > 0.0) return 1.0
        val discriminant = approach*approach - motion2*gap
        if (discriminant < 0.0) return 1.0
        val impact = gap / (-approach + sqrt(discriminant))
        return if (impact >= 0.0 && impact < 1.0) impact else 1.0
    }

    private fun collisions(h: Double, travel: Float) {
        val beginning = System.nanoTime()
        contactStart = if (continuumPhysics) (tick.toLong() * 47 % grains.size).toInt() else 0
        var maxRadius = 0.0
        var diffuseInteractions = false
        if (continuumPhysics) {
            var unowned = 0
            for (i in grains.indices) {
                val p = grains[i]
                val compact = grainCenters[i]?.count == 1 && centralRadius[p.owner] == .003
                val radius = if (compact) p.collisionRadius else p.packingRadius
                packedRadii[i] = radius
                maxRadius = max(maxRadius, radius)
                diffuseInteractions = diffuseInteractions || (!fluidEnabled && p.material.gas)
                if (p.owner < 0) unowned++
            }
            diffuseInteractions = diffuseInteractions || unowned > 1
            maxContactRange = 2 * maxRadius
            contactSize = max(max(.001, maxContactRange), 2 * travel.toDouble())
        } else {
            contactSize = .0072
            maxContactRange = .006
        }
        indexContacts()
        contactVisits = 0
        val maxVisits = if (grains.size > 2000) 60 else 125
        val sweep = travel >= .00032f
        val sweepSpeedFactor = .35 / (h * h)
        val reach = maxContactRange + travel * 2f
        val useFringe = reach > contactSize && (!continuumPhysics || sweep)
        val fastCloud = travel > contactSize
        val offsetLimit = if (useFringe) contactOffsets.size else 18
        val stickingDamping = 1.0 - kotlin.math.exp(-.72 * h)
        val overlapCorrection = if (continuumPhysics) .86 else 1.0 - kotlin.math.exp(-24.0 * h)
        val metalConduction = 1.0 - kotlin.math.exp(-.075 * h * 120.0)
        val gasConduction = 1.0 - kotlin.math.exp(-.008 * h * 120.0)
        val solidConduction = 1.0 - kotlin.math.exp(-.024 * h * 120.0)
        var deepContacts = 0
        val accretionBoost = if (activeEpisode.kind == CosmicEventKind.ACCRETION_BURST)
            1.0 + activeEpisode.intensity.heatFactor else 1.0
        for (rank in grains.indices) {
            val i = contactIndex(rank)
            val p = grains[i]
            val x = cxCell[i]; val y = cyCell[i]
            val localReach = maxContactRange + travel + max(abs(p.x - startX[i]), abs(p.y - startY[i]))
            var visits = 0
            var hits = 0
            var offset = 0
            // Rotate the directional visit budget rather than always favouring
            // the same axes when a very dense cell reaches its contact cap.
            val rotation=if(continuumPhysics)(tick+p.id).and(7) else 0
            collisionCells@ while (offset < offsetLimit) {
                    val slot=offset/2
                    val index=if(continuumPhysics && slot in 1..8)1+((slot-1+rotation) and 7) else slot
                    val cx=x+contactOffsets[index*2];val cy=y+contactOffsets[index*2+1];offset+=2
                    if (offset > 18) {
                        if (p.x + localReach < cx * contactSize || p.x - localReach > (cx + 1) * contactSize ||
                            p.y + localReach < cy * contactSize || p.y - localReach > (cy + 1) * contactSize) continue
                    }
                    var j = cellHeads[hash(cx, cy)]
                    var cellVisits = 0
                    while (j >= 0) {
                        val other = j; j = next[other]
                        if (!continuumPhysics && ++visits > maxVisits) break@collisionCells
                        if (contactRank(other) <= rank) break
                        if (cxCell[other] != cx || cyCell[other] != cy) continue
                        // Pathological cells get a local quota. Later cells
                        // still get visited, and the rank rotates every step.
                        if (continuumPhysics && ++cellVisits > 48) break
                        val q = grains[other]
                        val dx = q.x-p.x; val dy = q.y-p.y
                        val close = abs(dx) <= maxContactRange && abs(dy) <= maxContactRange
                        if (!close && (!sweep || abs(dx) > reach || abs(dy) > reach)) continue
                        val r2 = dx*dx+dy*dy
                        val radii = if (continuumPhysics) packedRadii[i] + packedRadii[other]
                            else p.collisionRadius + q.collisionRadius
                        val radius2 = radii*radii
                        var fraction = 1.0
                        if (sweep && (p.owner != q.owner || p.owner < 0 || fastCloud) &&
                            !interruptedPath[i] && !interruptedPath[other]) {
                            val vx = q.vx - p.vx
                            val vy = q.vy - p.vy
                            // Most neighbours rotate together. Only solve the
                            // swept equation when their relative travel matters.
                            if (vx*vx + vy*vy >= radius2 * sweepSpeedFactor &&
                                (r2 >= radius2 || vx*dx + vy*dy > 0f)) {
                                fraction = sweptImpact(i, other, dx, dy, r2, radius2)
                            }
                        }
                        if (!close && fraction == 1.0) continue
                        contactVisits++
                        if (!continuumPhysics && p.owner < 0 && q.owner < 0 && fraction == 1.0 && r2 < .006 * .006) {
                            stickDust(p, q, dx.toDouble(), dy.toDouble(), r2.toDouble(),
                                .035 * accretionBoost * h, stickingDamping)
                        }
                        if (r2 >= radius2 && fraction == 1.0) continue
                        val r = sqrt(max(r2.toDouble(), 1e-16))
                        val normalX: Double
                        val normalY: Double
                        if (fraction < 1.0) {
                            normalX = (startX[other] - startX[i]) * (1.0 - fraction) + dx * fraction
                            normalY = (startY[other] - startY[i]) * (1.0 - fraction) + dy * fraction
                        } else {
                            normalX = dx.toDouble()
                            normalY = dy.toDouble()
                        }
                        val normalLength = if (fraction == 1.0) r else sqrt(normalX*normalX+normalY*normalY)
                        val direction = if (normalLength <= 1e-7) overlapDirection(p, q) else 0
                        val nx = if (normalLength > 1e-7) normalX / normalLength else overlapNormalX[direction]
                        val ny = if (normalLength > 1e-7) normalY / normalLength else overlapNormalY[direction]
                        val invA = 1.0/p.mass; val invB = 1.0/q.mass
                        val closing = (q.vx-p.vx)*nx+(q.vy-p.vy)*ny
                        // A compressed contact carries a separating constraint
                        // velocity as well as an impact response. In dense bodies
                        // this propagates support through neighbors over time.
                        val support = if (continuumPhysics && fraction == 1.0 &&
                            !p.material.gas && !q.material.gas)
                            ((radii * .99 - r) * .27 / h).coerceIn(0.0, .055) else 0.0
                        val quietSurface=continuumPhysics && p.owner>=0 && p.owner==q.owner && !p.material.gas && !q.material.gas && radii-r<radii*.025 && abs(closing)<.025
                        val contactSupport=if(quietSurface)0.0 else support
                        if (closing < contactSupport) {
                            val e = when {
                                p.material == MatterMaterial.MAGMA ||
                                    q.material == MatterMaterial.MAGMA ||
                                    p.material == MatterMaterial.WATER ||
                                    q.material == MatterMaterial.WATER -> .08
                                p.material == MatterMaterial.ICE ||
                                    q.material == MatterMaterial.ICE -> .12
                                p.material == MatterMaterial.IRON ||
                                    q.material == MatterMaterial.IRON ||
                                    p.material == MatterMaterial.NICKEL ||
                                    q.material == MatterMaterial.NICKEL -> .31
                                p.material == MatterMaterial.PLASMA ||
                                    q.material == MatterMaterial.PLASMA -> .64
                                p.material.gas && q.material.gas -> .54
                                else -> .19
                            }
                            val restitution = if (quietSurface) e * .30 else e
                            val inverseMass = invA + invB
                            val normalEnergy = .5 * closing * closing / inverseMass
                            val requested = max(-restitution * closing, contactSupport)
                            val reserve = p.heat + q.heat
                            // Compressed matter can do work on expansion, but
                            // its normal impulse must pay for that kinetic energy.
                            val outgoing = if (requested > abs(closing) && continuumPhysics) {
                                val maximum = sqrt((normalEnergy + reserve * .04) * 2 * inverseMass)
                                min(requested, maximum)
                            } else requested
                            val impulse = (outgoing - closing) / inverseMass
                            p.vx = (p.vx - impulse * invA * nx).toFloat()
                            p.vy = (p.vy - impulse * invA * ny).toFloat()
                            q.vx = (q.vx + impulse * invB * nx).toFloat()
                            q.vy = (q.vy + impulse * invB * ny).toFloat()
                            val thermalChange = normalEnergy - .5 * outgoing * outgoing / inverseMass
                            if (thermalChange >= 0.0) {
                                p.heat += thermalChange * .5
                                q.heat += thermalChange * .5
                            } else if (reserve > 0) {
                                val fractionLeft = (1 + thermalChange / reserve).coerceIn(0.0, 1.0)
                                p.heat *= fractionLeft
                                q.heat *= fractionLeft
                            }
                            val converted = thermalChange.coerceAtLeast(0.0)
                            if (fraction < 1.0) {
                                val remainder = (1.0 - fraction) * h
                                p.x -= (impulse*invA*nx*remainder).toFloat()
                                p.y -= (impulse*invA*ny*remainder).toFloat()
                                q.x += (impulse*invB*nx*remainder).toFloat()
                                q.y += (impulse*invB*ny*remainder).toFloat()
                            }
                            // Ordinary internal contacts, loose dust and newly
                            // captured packets are not independent body impacts.
                            val a=grainCenters[i];val b=grainCenters[other]
                            val distinctBodies=a!=null && b!=null && a!==b && a.count>=8 && b.count>=8
                            if (p.owner != q.owner && -closing > (if(continuumPhysics).075 else .045) && converted > impactEnergy && (!continuumPhysics || distinctBodies)) {
                                impactEnergy = converted
                                impactX = (p.x + q.x) * .5f
                                impactY = (p.y + q.y) * .5f
                                impactBodies=min(p.owner,q.owner) to max(p.owner,q.owner)
                            }
                        }
                        interruptedPath[i] = true
                        interruptedPath[other] = true
                        if (fraction == 1.0) {
                            val overlap = radii - r
                            if (overlap > radii * .12) deepContacts++
                            separateContact(p, q, nx, ny, invA, invB, r, overlap * overlapCorrection)
                        }
                        val conduction = when {
                            p.material == MatterMaterial.IRON ||
                                p.material == MatterMaterial.NICKEL ||
                                q.material == MatterMaterial.IRON ||
                                q.material == MatterMaterial.NICKEL -> metalConduction
                            p.material.gas && q.material.gas -> gasConduction
                            else -> solidConduction
                        }
                        val heat = (p.heat/p.mass-q.heat/q.mass) *
                            min(p.mass, q.mass)*conduction
                        val moved = heat.coerceIn(-q.heat*.2, p.heat*.2)
                        p.heat -= moved; q.heat += moved
                        val hot = p.heat/p.mass > .00065 ||
                            q.heat/q.mass > .00065
                        val chance = if (hot) 127 else 511
                        if ((p.id*31+q.id*17+tick).and(chance) == 0)
                            reactPair(p,q)
                        if (!continuumPhysics && ++hits >= 12) break@collisionCells
                    }
            }
        }
        if (continuumPhysics && deepContacts > grains.size / 16) {
            contactSize = max(.001, 2 * maxRadius)
            // Dense islands need several local constraint sweeps. Never
            // multiply gravity evaluations or repeat restitution/chemistry.
            // Exit early once severe penetration is gone.
            val maxPasses = if (deepContacts > grains.size / 2) 3 else 1
            for(pass in 0 until maxPasses){
                contactStart=((contactStart.toLong()+67+pass*113)%grains.size).toInt()
                if(relaxPacking()<=grains.size/64)break
            }
        }
        if (diffuseInteractions) diffuseContacts(h, .012 * accretionBoost * h, stickingDamping)
        lastContactMs = (System.nanoTime()-beginning)/1e6
    }

    /** Gas pressure and slow loose-dust attraction use a wider neighborhood
     * than mechanical contacts. Only packets eligible for these forces query it. */
    private fun diffuseContacts(h: Double, stickingStrength: Double, damping: Double) {
        contactSize = .006
        indexContacts()
        val gasEnabled = !fluidEnabled
        for (rank in grains.indices) {
            val i = contactIndex(rank)
            val p = grains[i]
            val gas = gasEnabled && p.material.gas
            val loose = p.owner < 0
            if (!gas && !loose) continue
            val rotation = (tick + p.id) and 7
            for (slot in 0..8) {
                val index = if (slot == 0) 0 else 1 + ((slot - 1 + rotation) and 7)
                val x = cxCell[i] + contactOffsets[index * 2]
                val y = cyCell[i] + contactOffsets[index * 2 + 1]
                var j = cellHeads[hash(x, y)]
                var visits = 0
                while (j >= 0) {
                    val other = j
                    j = next[j]
                    if (other == i || cxCell[other] != x || cyCell[other] != y) continue
                    val q = grains[other]
                    val otherRank = contactRank(other)
                    val pressure = gas && (!q.material.gas || otherRank > rank)
                    val sticking = loose && q.owner < 0 && otherRank > rank
                    if (!pressure && !sticking) continue
                    if (++visits > 48) break
                    val dx = (q.x - p.x).toDouble()
                    val dy = (q.y - p.y).toDouble()
                    val distance2 = dx * dx + dy * dy
                    if (distance2 >= .006 * .006) continue
                    contactVisits++
                    if (pressure) {
                        val phase = if (rank < otherRank) p.id * 31 + q.id * 17 else q.id * 31 + p.id * 17
                        if (((tick + phase) and 3) == 0) gasPressure(p, q, h * .25)
                    }
                    if (sticking) stickDust(p, q, dx, dy, distance2, stickingStrength, damping)
                }
            }
        }
    }

    private fun stickDust(p: SandGrain, q: SandGrain, dx: Double, dy: Double,
        distance2: Double, strength: Double, damping: Double) {
        val rvx = (q.vx - p.vx).toDouble()
        val rvy = (q.vy - p.vy).toDouble()
        if (distance2 <= 1e-14 || rvx * rvx + rvy * rvy >= .065 * .065) return
        val distance = sqrt(distance2)
        val nx = dx / distance
        val ny = dy / distance
        val invA = 1.0 / p.mass
        val invB = 1.0 / q.mass
        val reducedMass = 1.0 / (invA + invB)
        val attraction = strength * reducedMass * (1 - distance / .006)
        val afterAttraction = rvx * nx + rvy * ny - attraction / reducedMass
        val impulse = attraction + reducedMass * damping * afterAttraction
        p.vx = (p.vx + impulse * invA * nx).toFloat()
        p.vy = (p.vy + impulse * invA * ny).toFloat()
        q.vx = (q.vx - impulse * invB * nx).toFloat()
        q.vy = (q.vy - impulse * invB * ny).toFloat()
        val lost = .5 * reducedMass * afterAttraction * afterAttraction * (2 * damping - damping * damping)
        p.heat += lost * .5
        q.heat += lost * .5
    }

    private fun overlapDirection(p: SandGrain, q: SandGrain): Int {
        val first = min(p.id, q.id)
        val last = max(p.id, q.id)
        val direction = ((first * 73856093) xor (last * 19349663)).ushr(7) and 31
        return if (p.id < q.id) direction else (direction + 16) and 31
    }

    private fun separateContact(p: SandGrain, q: SandGrain, nx: Double, ny: Double,
        invA: Double, invB: Double, distance: Double, separation: Double) {
        val shift = separation / (invA + invB)
        // The geometric correction keeps COM fixed. Expanding the moment of
        // inertia reduces tangential speed at fixed pair orbital momentum.
        if (continuumPhysics && separation > 0) {
            val tangent = (q.vy - p.vy) * nx - (q.vx - p.vx) * ny
            val scale = if (distance > 1e-7) distance / (distance + separation) else 0.0
            val impulse = tangent * (1 - scale) / (invA + invB)
            p.vx = (p.vx - impulse * invA * ny).toFloat()
            p.vy = (p.vy + impulse * invA * nx).toFloat()
            q.vx = (q.vx + impulse * invB * ny).toFloat()
            q.vy = (q.vy - impulse * invB * nx).toFloat()
            val heat = .25 * impulse * tangent * (1 + scale)
            p.heat += heat
            q.heat += heat
        }
        p.x = (p.x - shift * invA * nx).toFloat()
        p.y = (p.y - shift * invA * ny).toFloat()
        q.x = (q.x + shift * invB * nx).toFloat()
        q.y = (q.y + shift * invB * ny).toFloat()
    }

    /** Extra position-only iterations in highly compressed islands. Restitution,
     * pressure and heat conduction have already run once for the time step. */
    private fun relaxPacking():Int {
        indexContacts()
        var deep=0
        for (rank in grains.indices) {
            val i = contactIndex(rank)
            val p = grains[i]
            if (p.material.gas) continue
            for (y in cyCell[i] - 1..cyCell[i] + 1) for (x in cxCell[i] - 1..cxCell[i] + 1) {
                var j = cellHeads[hash(x, y)]
                var visits = 0
                while (j >= 0) {
                    val other = j
                    j = next[j]
                    if (contactRank(other) <= rank) break
                    if (cxCell[other] != x || cyCell[other] != y) continue
                    if (++visits > 36) break
                    val q = grains[other]
                    if (q.material.gas) continue
                    val dx = (q.x - p.x).toDouble()
                    val dy = (q.y - p.y).toDouble()
                    val target = (packedRadii[i] + packedRadii[other]) * .985
                    val r2 = dx * dx + dy * dy
                    if (r2 >= target * target) continue
                    val r = sqrt(r2)
                    if(target-r>target*.10)deep++
                    val direction = if (r <= 1e-7) overlapDirection(p, q) else 0
                    val nx = if (r > 1e-7) dx / r else overlapNormalX[direction]
                    val ny = if (r > 1e-7) dy / r else overlapNormalY[direction]
                    separateContact(p, q, nx, ny, 1.0 / p.mass, 1.0 / q.mass, r, .94 * (target - r))
                }
            }
        }
        return deep
    }

    fun step(dt: Float, gravity: Float,
        episode: CosmicEpisode = CosmicEpisode(),
        walls: Boolean = false, bounds:SpaceBounds=SpaceBounds(),
        clock:ClockObstacle?=null,clockOnly:Boolean=false) {
        if (grains.isEmpty() || !dt.isFinite() || dt <= 0f || !gravity.isFinite()) return
        ensureCapacity()
        currentGravity=gravity
        lastImpact = null
        impactEnergy = 0.0
        impactBodies=null
        activeEpisode = episode
        releaseEventHeat(episode)
        releaseExternalRadiation(episode)
        advanceFront(episode, dt)
        // Smooth capped-stiffness gravity is stable at 1/60s; swept contacts
        // still catch fast pairs. Keep the two original substeps for small scenes.
        val substeps = if (grains.size < (if(continuumPhysics) 350 else 1000)) 2 else 1
        val h = min(dt,.034f).toDouble()/substeps
        if(fluidEnabled && tick%4==0)fluidDynamics.step(grains,min(dt,.034f).toDouble())
        var gm = .0; var cm = .0
        for (part in 0 until substeps) {
            // The second substep starts from the centres already rebuilt
            // after the previous drift. Only velocities have changed.
            if (part == 0) buildCenters() else refreshCenterVelocities()
            dissipate(h * .5)
            accelerations(gravity)
            gm += lastGravityMs
            gravityRebuilds++
            var travel = 0f
            for (i in grains.indices) {
                val p = grains[i]
                startX[i] = p.x
                startY[i] = p.y
                interruptedPath[i] = false
                // Kick-drift-kick (velocity Verlet), no hidden velocity clipping.
                p.vx = (p.vx+fx[i]*h*.5).toFloat()
                p.vy = (p.vy+fy[i]*h*.5).toFloat()
                p.x = (p.x+p.vx*h).toFloat()
                p.y = (p.y+p.vy*h).toFloat()
                travel = max(travel, max(abs(p.x - startX[i]), abs(p.y - startY[i])))
                if (walls) {
                    val r = worldContactRadius(p).toFloat()
                    if (p.x < bounds.left+r && p.vx < 0f) {
                        p.x = 2*(bounds.left+r)-p.x; p.vx = -p.vx
                        interruptedPath[i] = true
                    }
                    if (p.x > bounds.right-r && p.vx > 0f) {
                        p.x = 2*(bounds.right-r)-p.x; p.vx = -p.vx
                        interruptedPath[i] = true
                    }
                    if (p.y < bounds.top+r && p.vy < 0f) {
                        p.y = 2*(bounds.top+r)-p.y; p.vy = -p.vy
                        interruptedPath[i] = true
                    }
                    if (p.y > bounds.bottom-r && p.vy > 0f) {
                        p.y = 2*(bounds.bottom-r)-p.y; p.vy = -p.vy
                        interruptedPath[i] = true
                    }
                }
                if(walls || clockOnly) {
                    val r = worldContactRadius(p).toFloat()
                    clock?.collide(p.x,p.y,p.vx,p.vy,r)?.let {
                        p.x=it.x;p.y=it.y;p.vx=it.vx;p.vy=it.vy
                        interruptedPath[i] = true
                    }
                }
            }
            collisions(h, travel)
            cm += lastContactMs
            buildCenters()
            accelerations(gravity)
            gm += lastGravityMs
            gravityRebuilds++
            for (i in grains.indices) {
                val p = grains[i]
                p.vx = (p.vx+fx[i]*h*.5).toFloat()
                p.vy = (p.vy+fy[i]*h*.5).toFloat()
            }
            refreshCenterVelocities()
            dissipate(h * .5)
        }
        lastGravityMs = gm; lastContactMs = cm
        if (impactEnergy > (if(continuumPhysics).000008 else .0000015))
            lastImpact = ContactFlash(impactX, impactY, (sqrt(impactEnergy) * 120).toFloat().coerceIn(.22f, 1f))
        tick++
        if (tick % 8 == 0) for (p in grains) phaseChange(p)
        if (tick % 20 == 0) {
            buildCenters()
            // Real ejecta are allowed but quiet material stays in clouds.
            for (p in grains) {
                val c = centersById[p.owner] ?: continue
                val distance = hypot(p.x-c.x, p.y-c.y)
                val speed = hypot(p.vx-c.vx, p.vy-c.vy)
                val outward=(p.x-c.x)*(p.vx-c.vx)+(p.y-c.y)*(p.vy-c.vy)>0
                val unbound=.5*speed*speed>gConstant*gravity*c.mass/sqrt(distance*distance+c.soft*c.soft)
                if (if(continuumPhysics) distance>c.r*2.2 && outward && unbound else distance>c.r*2.6 && speed>(if(p.material.gas).10 else .16))p.owner=-1
            }
        }
    }

    fun totals(): GrainTotals {
        var mass = .0; var px = .0; var py = .0
        var kinetic = .0; var internal = .0; var chemical = .0
        for (p in grains) {
            val m = p.mass.toDouble()
            mass += m; px += m*p.vx; py += m*p.vy
            kinetic += .5*m*(p.vx*p.vx+p.vy*p.vy)
            internal += p.heat
            chemical += MixtureChemistry.chemical(p,::thermalPotential) ?: m*thermalPotential(p.material)
        }
        return GrainTotals(mass,px,py,kinetic,internal,chemical)
    }

    /** O(particles × clouds), matching the integrated potential, not all-pairs N². */
    fun totalEnergy(gravity: Float): Double {
        buildCenters()
        return energyAtCurrentCenters(gravity, totals())
    }

    fun energyAtCurrentCenters(gravity: Float, totals: GrainTotals): Double {
        var result = totals.kinetic+totals.internal+totals.chemical
        val g = gConstant * gravity
        for (p in grains) {
            val own = centersById[p.owner]?.takeIf { it.mass > 0.0 }
            if (own != null) {
                val dx = p.x-own.x; val dy = p.y-own.y
                result += if(continuumPhysics)p.mass*smoothPotential(dx,dy,own.soft,g*own.mass) else .5*p.mass*own.stiffness*(dx*dx+dy*dy)
            }
            val weight = if (own == null) 1.0 else .5
            for (c in centers) {
                if (c.id == p.owner) continue
                val dx = p.x-c.x; val dy = p.y-c.y
                result -= weight*g*p.mass*c.mass/sqrt(dx*dx+dy*dy+orbitalSoft2)
            }
        }
        if(continuumPhysics && looseMass>0)result+=freeMatterGravity.evaluate(grains,g)
        return result
    }

    fun summarizeBodies(previous: List<CelestialBody>): List<CelestialBody> {
        buildCenters()
        return previous.mapNotNull { b ->
            val c = centersById[b.id]?.takeIf {it.mass>0} ?: return@mapNotNull null
            val summary=b.copy(mass = c.mass.toFloat(),
                x = c.x.toFloat(), y = c.y.toFloat(),
                vx = c.vx.toFloat(), vy = c.vy.toFloat(),
                temperature = (c.heat/(c.mass*.000001)).toFloat())
            if(continuumPhysics && b.nature==CelestialNature.ORDINARY) {
                val material=MatterMaterial.entries[c.composition.indices.maxByOrNull{c.composition[it]} ?: b.material.ordinal]
                val reading = surfaceReadings[b.id]
                val radius = if (b.stellarClass == StellarClass.PLANET && reading != null &&
                    !material.gas && reading.connectedMass >= c.mass * .6) reading.radius else c.r
                summary.copy(material=material,sizeFactor=(radius/structureRadius(summary.copy(sizeFactor=1f))).toFloat().coerceIn(.18f,9f))
            }else summary
        }
    }

    /** Assign condensed matter only after a measured near-contact and bound motion.
     * Detached orbits keep their own trajectories and remain outside the surface. */
    fun updateFormation(bodies: List<CelestialBody>, maxBodies: Int, nextId: () -> Int): List<CelestialBody> {
        if (!formationCheckDue || grains.isEmpty()) return bodies
        buildCenters()
        val excluded = bodies.filter { it.nature != CelestialNature.ORDINARY }.mapTo(HashSet()) { it.id }
        // A labelled orphan is not a condensed astronomical body. Retain its
        // actual mass and trajectory, but remove the false body classification.
        val orphans=bodies.filter {it.nature==CelestialNature.ORDINARY && (centersById[it.id]?.count ?: 0)<3}.mapTo(HashSet()){it.id}
        if(orphans.isNotEmpty()){for(p in grains)if(p.owner in orphans)p.owner=-1;buildCenters()}
        val mergeable = bodies.filter { it.nature == CelestialNature.ORDINARY &&
            it.stellarClass == StellarClass.PLANET }.mapTo(HashSet()) { it.id }
        val captures = HashMap<Int, Center>()
        val bridges = HashMap<Pair<Int, Int>, Int>()
        surfaceContacts.scan(grains, tick, excluded) { i, j ->
            val p = grains[i]
            val q = grains[j]
            if (p.owner in mergeable && q.owner in mergeable) {
                val pair = min(p.owner, q.owner) to max(p.owner, q.owner)
                bridges.merge(pair, 1, Int::plus)
                return@scan
            }
            if ((p.owner < 0) == (q.owner < 0)) return@scan
            val looseIndex = if (p.owner < 0) i else j
            val member = if (p.owner < 0) q else p
            if (member.owner in excluded) return@scan
            val c = centersById[member.owner] ?: return@scan
            val loose = grains[looseIndex]
            val dx = loose.x - c.x
            val dy = loose.y - c.y
            val vx = loose.vx - c.vx
            val vy = loose.vy - c.vy
            val r2 = dx * dx + dy * dy
            val mu = gConstant * currentGravity * c.mass
            val specificEnergy = .5 * (vx * vx + vy * vy) - mu / sqrt(r2 + orbitalSoft2)
            val angular = dx * vy - dy * vx
            val surface2 = c.packingAreaPerPi / .72
            val softened2 = surface2 + orbitalSoft2
            val surfaceAngular2 = mu * surface2 * surface2 / (softened2 * sqrt(softened2))
            if (specificEnergy < 0 && angular * angular <= 1.5 * surfaceAngular2 &&
                c.mass > (captures[looseIndex]?.mass ?: 0.0)) captures[looseIndex] = c
        }
        // Ownership must not force a detached high-angular-momentum ring to
        // rotate with the solid planet. Use the actual largest contact component,
        // not the COM/radius of the entire labelled cloud.
        val measured=surfaceContacts.readings(grains)
        var released=false
        for(i in grains.indices){
            val p=grains[i]
            if(p.owner !in mergeable || p.material.gas || surfaceContacts.isMainComponent(i,p.owner))continue
            val surface=measured[p.owner] ?: continue
            if(surface.connectedMass<.05 || surface.connectedMass<.55*(centersById[p.owner]?.mass ?: 0.0))continue
            val dx=p.x-surface.centerX;val dy=p.y-surface.centerY
            val vx=p.vx-surface.centerVx;val vy=p.vy-surface.centerVy
            val r2=dx*dx+dy*dy
            if(r2<2.25*surface.radius*surface.radius)continue
            val mu=gConstant*currentGravity*surface.connectedMass
            val potential=mu/sqrt(r2+orbitalSoft2)
            val angular=dx*vy-dy*vx
            val circular2=potential*r2*r2/(r2+orbitalSoft2)
            val energy=.5*(vx*vx+vy*vy)-potential
            val outward=dx*vx+dy*vy>0
            if((energy<0 && angular*angular>.65*circular2) || (energy>=0 && outward)){
                p.owner=-1;released=true
            }
        }
        if(released)buildCenters()
        surfaceReadings = measureOrbits(if(released)surfaceContacts.readings(grains) else measured, mergeable, captures.keys)
        for ((i, c) in captures) grains[i].owner = c.id
        val boundContacts = bridges.filter { (pair, count) ->
            if (count < 3) return@filter false
            val a = centersById[pair.first] ?: return@filter false
            val b = centersById[pair.second] ?: return@filter false
            val ax = a.x - b.x
            val ay = a.y - b.y
            val vx = a.vx - b.vx
            val vy = a.vy - b.vy
            val reach = sqrt(a.packingAreaPerPi / .72) + sqrt(b.packingAreaPerPi / .72)
            val distance2 = ax * ax + ay * ay
            val available = gConstant * currentGravity * (a.mass + b.mass)
            val softReach2 = reach * reach + orbitalSoft2
            val maxAngular2 = available * reach * reach * reach * reach / (softReach2 * sqrt(softReach2))
            val angular = ax * vy - ay * vx
            distance2 < 1.44 * reach * reach && angular * angular < maxAngular2 &&
                .5 * (vx * vx + vy * vy) < available / sqrt(distance2 + orbitalSoft2)
        }.keys
        val merged = HashSet<Int>()
        for ((first, second) in boundContacts.intersect(touchingBodies).sortedWith(compareBy({ it.first }, { it.second }))) {
            if (first in merged || second in merged) continue
            val a = centersById.getValue(first)
            val b = centersById.getValue(second)
            val winner = if (a.mass >= b.mass) first else second
            val loser = if (winner == first) second else first
            for (p in grains) if (p.owner == loser) p.owner = winner
            merged.add(loser)
        }
        touchingBodies = boundContacts
        val retained = bodies.filterNot { it.id in merged || it.id in orphans }
        if (retained.size >= maxBodies) return retained

        val groups = HashMap<Int, FormationGroup>()
        for (i in grains.indices) {
            val p = grains[i]
            if (p.owner >= 0 || p.material.gas) continue
            val group = groups.getOrPut(surfaceContacts.root(i)) { FormationGroup() }
            val mass = p.mass.toDouble()
            group.count++
            group.mass += mass
            group.x += p.x * mass
            group.y += p.y * mass
            group.vx += p.vx * mass
            group.vy += p.vy * mass
            group.kinetic += .5 * mass * (p.vx.toDouble() * p.vx + p.vy.toDouble() * p.vy)
            val radius = p.packingRadius
            group.area += radius * radius
        }
        val newborns = ArrayList<CelestialBody>()
        val candidates = groups.entries.filter { it.value.count >= 16 && it.value.mass >= .05 }
        for ((root, group) in candidates.sortedByDescending { it.value.mass }) {
            val radius = sqrt(group.area / .72)
            val speed2 = (group.vx * group.vx + group.vy * group.vy) / (group.mass * group.mass)
            val kinetic = group.kinetic - .5 * group.mass * speed2
            val binding = .5 * gConstant * currentGravity * group.mass * group.mass /
                sqrt(radius * radius + orbitalSoft2)
            if (kinetic >= binding) continue
            val id = nextId()
            for (i in grains.indices) {
                val p = grains[i]
                if (p.owner < 0 && !p.material.gas && surfaceContacts.root(i) == root) p.owner = id
            }
            newborns.add(CelestialBody(id, 2, group.mass.toFloat(), 1f,
                (group.x / group.mass).toFloat(), (group.y / group.mass).toFloat(),
                (group.vx / group.mass).toFloat(), (group.vy / group.mass).toFloat(),
                material = grains[root].material, lifetime = 3600f))
            if (retained.size + newborns.size >= maxBodies) break
        }
        return retained + newborns
    }

    /** Count orbiting grains separately, using the external softened potential.
     * Each free grain contributes to its strongest qualifying host. */
    private fun measureOrbits(surfaces: Map<Int, SurfaceReading>, hosts: Set<Int>,
        incoming: Set<Int>): Map<Int, SurfaceReading> {
        val candidates = centers.filter { c ->
            c.id in hosts && (surfaces[c.id]?.connectedMass ?: 0.0) > max(.05, .6 * c.mass)
        }
        if (candidates.isEmpty()) return surfaces
        val orbits = HashMap<Int, OrbitReading>()
        for (i in grains.indices) {
            val p = grains[i]
            if (p.owner >= 0 || p.material.gas || i in incoming) continue
            var best = 0.0
            var host = -1
            var distance = 0.0
            for (c in candidates) {
                val reference = surfaces.getValue(c.id).radius
                val dx = p.x - c.x
                val dy = p.y - c.y
                val r2 = dx * dx + dy * dy
                val inner = 1.45 * reference
                val outer = 8 * reference
                if (r2 < inner * inner || r2 > outer * outer) continue
                val vx = p.vx - c.vx
                val vy = p.vy - c.vy
                val softened2 = r2 + orbitalSoft2
                val mu = gConstant * currentGravity * c.mass
                val potential = mu / sqrt(softened2)
                val binding = potential - .5 * (vx * vx + vy * vy)
                val angular = dx * vy - dy * vx
                val circularAngular2 = potential * r2 * r2 / softened2
                if (binding > best && angular * angular >= .55 * circularAngular2) {
                    best = binding
                    host = c.id
                    distance = sqrt(r2)
                }
            }
            if (host < 0) continue
            val orbit = orbits.getOrPut(host) { OrbitReading() }
            orbit.mass += p.mass
            orbit.inner = min(orbit.inner, distance)
            orbit.outer = max(orbit.outer, distance)
        }
        if (orbits.isEmpty()) return surfaces
        return surfaces.mapValues { (id, surface) ->
            val orbit = orbits[id]
            if (orbit == null) surface else surface.copy(orbitingMass = orbit.mass,
                innerOrbit = orbit.inner, outerOrbit = orbit.outer)
        }
    }

    private class OrbitReading {
        var mass = 0.0
        var inner = Double.POSITIVE_INFINITY
        var outer = 0.0
    }

    private class FormationGroup {
        var count = 0
        var mass = 0.0
        var x = 0.0
        var y = 0.0
        var vx = 0.0
        var vy = 0.0
        var area = 0.0
        var kinetic = 0.0
    }

    fun relabelCaptured(bodies: List<CelestialBody>) {
        if (tick % 12 != 0) return
        val compactIds = bodies.asSequence().filter { it.nature == CelestialNature.BLACK_HOLE }.map { it.id }.toSet()
        buildCenters()
        for (p in grains) {
            if (p.owner >= 0) continue
            var candidate = -1
            var best = Double.POSITIVE_INFINITY
            for (c in centers) {
                if (c.id in compactIds) continue
                val dx = p.x-c.x; val dy = p.y-c.y
                val d2 = dx*dx+dy*dy
                val reach = c.r * 1.8
                if (d2 >= reach*reach || d2 >= best) continue
                val vx = p.vx-c.vx; val vy = p.vy-c.vy
                val bound = .5*(vx*vx+vy*vy)<gConstant*currentGravity*c.mass/sqrt(d2+orbitalSoft2)
                if (vx*vx+vy*vy < .052*.052 && (!continuumPhysics || bound)) {
                    candidate = c.id; best = d2
                }
            }
            if (candidate >= 0) p.owner = candidate
        }
    }

    fun mergeCaptureLabels(bodies: List<CelestialBody>): List<CelestialBody> {
        if (tick % 42 != 0) return bodies
        val retained = bodies.toMutableList()
        for (i in retained.indices) for (j in i+1 until retained.size) {
            val a = retained[i]; val b = retained[j]
            if (a.mass <= 0 || b.mass <= 0 ||
                a.nature == CelestialNature.BLACK_HOLE || b.nature == CelestialNature.BLACK_HOLE) continue
            val d = hypot(a.x-b.x,a.y-b.y)
            val dv = hypot(a.vx-b.vx,a.vy-b.vy)
            if (d > .010f || dv > .028f) continue
            val winner = if (a.mass >= b.mass) a.id else b.id
            val loser = if (winner == a.id) b.id else a.id
            for (p in grains) if (p.owner == loser) p.owner = winner
            if (winner == a.id) retained[j] = b.copy(mass=0f)
            else retained[i] = a.copy(mass=0f)
        }
        return retained.filter { it.mass > 0 }
    }

    /** Cloud discovery is merely naming of physically captured debris. */
    fun discoverClumps(
        bodies: List<CelestialBody>, maxBodies: Int, nextId: () -> Int
    ): List<CelestialBody> {
        if (!clumpCheckDue || bodies.size >= maxBodies) return emptyList()
        val loose = grains.filter { it.owner < 0 }
        if (loose.size < 16) return emptyList()
        val discovered = ArrayList<CelestialBody>()
        val candidates = loose.take(160)
        for (seed in candidates) {
            if (seed.owner >= 0) continue
            val neighbor = loose.filter {
                it.owner < 0 &&
                    abs(it.x-seed.x) < .010f &&
                    abs(it.y-seed.y) < .010f &&
                    abs(it.vx-seed.vx) < .030f &&
                    abs(it.vy-seed.vy) < .030f
            }
            if (neighbor.size < 16) continue
            val total = neighbor.sumOf { it.mass.toDouble() }
            if (total < .05) continue
            if(continuumPhysics) {
                val vx=neighbor.sumOf {it.mass.toDouble()*it.vx}/total
                val vy=neighbor.sumOf {it.mass.toDouble()*it.vy}/total
                val kinetic=neighbor.sumOf {.5*it.mass*((it.vx-vx)*(it.vx-vx)+(it.vy-vy)*(it.vy-vy))}
                val binding=gConstant*currentGravity*total*total/(2*.012)
                if(kinetic>=binding)continue
            }
            val id = nextId()
            for (p in neighbor) p.owner = id
            val mx = neighbor.sumOf { it.x*it.mass.toDouble() }/total
            val my = neighbor.sumOf { it.y*it.mass.toDouble() }/total
            val vx = neighbor.sumOf { it.vx*it.mass.toDouble() }/total
            val vy = neighbor.sumOf { it.vy*it.mass.toDouble() }/total
            centralRadius[id] = .015
            discovered.add(CelestialBody(id, 2,total.toFloat(),1f,
                mx.toFloat(),my.toFloat(),vx.toFloat(),vy.toFloat(),
                material=seed.material,lifetime=3600f))
            if (bodies.size+discovered.size >= maxBodies) break
        }
        return discovered
    }
}
