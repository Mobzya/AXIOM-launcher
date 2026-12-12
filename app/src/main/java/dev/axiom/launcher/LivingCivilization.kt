package dev.axiom.launcher

import kotlin.math.*
import kotlin.random.Random

/** Adapter only: the particles remain the sole gravitational mass.
 * The old civilization model consumes measured group properties rather than presets. */
internal fun LivingWorld.civilizationBodies(): List<CelestialBody> =
    packets.asSequence().filter { it.owner>0 }.groupBy { it.owner }.map { (id,group) ->
        val m=group.sumOf { it.mass }
        val cx=group.sumOf { it.mass*it.x }/m
        val cy=group.sumOf { it.mass*it.y }/m
        val vx=group.sumOf { it.mass*it.vx }/m
        val vy=group.sumOf { it.mass*it.vy }/m
        val t=group.sumOf { it.mass*it.temperature }/m
        val gas=group.sumOf { if(it.phase>=2) it.mass else 0.0 }/m
        val r=group.maxOf { hypot(it.x-cx,it.y-cy)+it.radius }
        val material=group.filter { it.phase<2 }.groupBy { it.species }
            .maxByOrNull { (_,items)->items.sumOf { it.mass } }?.key ?: MatterMaterial.HYDROGEN
        val core=group.firstOrNull { it.isCompact }
        val stellar=when {
            core!=null -> StellarClass.STAR
            gas>.65 && t>2500 && m>.5 -> StellarClass.STAR
            gas>.65 -> StellarClass.CLOUD
            else -> StellarClass.PLANET
        }
        val nature=core?.compact ?: if(stellar==StellarClass.PLANET && m<.10) CelestialNature.ASTEROID else CelestialNature.ORDINARY
        val base=CelestialBody(id,2,m.toFloat(),1f,cx.toFloat(),cy.toFloat(),vx.toFloat(),vy.toFloat(),
            material=material,temperature=t.toFloat(),stellarClass=stellar,nature=nature,
            spinAngularMomentum=group.sumOf { it.intrinsicSpin+it.mass*((it.x-cx)*(it.vy-vy)-(it.y-cy)*(it.vx-vx)) })
        base.copy(sizeFactor=(r/structureRadius(base)).toFloat().coerceIn(.1f,30f))
    }.sortedBy { it.id }

internal fun LivingWorld.advanceLife() {
    if (!lifeEnabled || tick%6L!=0L) return
    val bodies=civilizationBodies()
    // Deterministic substream: checkpoint/rewind needs no opaque Kotlin RNG state.
    civilization.reseed(seed xor (tick * -7046029254386353131L))
    val before=civilization.reading.history
    val radius=max(1.0,packets.maxOfOrNull { max(abs(it.x),abs(it.y)) } ?: 1.0)
        .coerceAtMost(1e8).toFloat()+.5f
    val hits=civilization.step((DT*6).toFloat(),bodies,gravity.toFloat(),if(lifeLearning && gravityLearner.reading.samples>=24) gravityLearner.reading.gravity.toFloat().coerceIn(.25f,2.2f) else 1f,
        radiation.doses,lifeConfig,lifeLearning,SpaceBounds(-radius,-radius,radius,radius))
    // Agent energy is an explicit external work source in the effective model.
    // No extra gravitational mass, no deletion or teleportation of the target.
    for(hit in hits) {
        val targets=packets.filter { it.owner==hit.bodyId }
        val mass=targets.sumOf { it.mass }
        if(mass<=0 || !hit.energy.isFinite() || hit.energy<=0) continue
        val energy=min(hit.energy,mass*.002)
        var added=0.0
        for(p in targets) {
            val q=min(energy*p.mass/mass,max(0.0,p.mass*10-p.heat))
            p.heat+=q; added+=q
        }
        work+=added
        record("Перехват AX-${hit.bodyId} · внешняя энергия %.3g".format(added))
    }
    val after=civilization.reading.history
    val overlap=(min(before.size,after.size) downTo 0).first { before.takeLast(it)==after.take(it) }
    after.drop(overlap).forEach { record(it) }
}
