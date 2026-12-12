package dev.axiom.launcher

import kotlin.math.*

/** Scaled 2D effective model. The macro-packet is the actual gravitating mass,
 * not a second body superimposed on the particle field. Binding is a subgrid
 * energy closure, not a relativistic solution. */
internal const val FUSION_ENERGY = .004
internal val Packet.isCompact get() = compact!=null

internal fun Packet.compactRadius(): Double = when(compact) {
    CelestialNature.BLACK_HOLE -> horizonRadius(mass.toFloat()).toDouble()
    CelestialNature.NEUTRON_STAR -> (.003+.0008*sqrt(mass)).coerceAtMost(.012)
    CelestialNature.WHITE_DWARF -> (.005+.0015*sqrt(mass)).coerceAtMost(.025)
    else -> radius
}

internal fun Packet.compositionMass(): DoubleArray {
    if(mixture!=null) return mixture!!.copyOf()
    return DoubleArray(MatterMaterial.entries.size).also { m ->
        m[species.ordinal]+=mass-water-fused
        m[MatterMaterial.WATER.ordinal]+=water
        m[MatterMaterial.HELIUM.ordinal]+=fused
    }
}

internal fun LivingWorld.mechanicalEnergy(potential:Double):Double =
    potential+packets.sumOf { .5*it.mass*(it.vx*it.vx+it.vy*it.vy)+it.heat-it.water*.001-it.fused*FUSION_ENERGY+it.binding }

internal fun LivingWorld.angularMomentum():Double =
    packets.sumOf { it.mass*(it.x*it.vy-it.y*it.vx)+it.intrinsicSpin }

internal fun LivingWorld.fuse() {
    for(p in packets) {
        if(p.isCompact || p.species!=MatterMaterial.HYDROGEN || p.temperature<2500 || p.density<120) continue
        val available=max(0.0,p.mass-p.water-p.fused)
        val rate=.02*((p.temperature-2500)/2000).coerceIn(0.0,4.0)*(p.density/180).coerceIn(.0,4.0)
        val amount=min(available*(1-exp(-rate*DT)),max(0.0,p.mass*10-p.heat)/FUSION_ENERGY)
        p.fused+=amount
        p.heat+=amount*FUSION_ENERGY
        p.properties()
    }
}

/** Candidates must have consumed hydrogen and remain gravitationally compact.
 * Thresholds are model units and deliberately not claimed to be solar masses. */
internal fun LivingWorld.collapseCandidate():Pair<List<Packet>,CelestialNature>? {
    if(tick%30L!=0L) return null
    val groups=packets.filter { it.owner>0 && !it.isCompact }.groupBy { it.owner }
    compactStreak.keys.retainAll(groups.keys)
    if(packets.count { it.isCompact }>=64) return null
    for((id,g) in groups.toSortedMap()) {
        val m=g.sumOf { it.mass }
        val cx=g.sumOf { it.mass*it.x }/m
        val cy=g.sumOf { it.mass*it.y }/m
        val vx=g.sumOf { it.mass*it.vx }/m
        val vy=g.sumOf { it.mass*it.vy }/m
        val radius=g.maxOf { hypot(it.x-cx,it.y-cy)+it.radius }
        val fuel=g.filter { it.species==MatterMaterial.HYDROGEN }.sumOf { it.mass-it.water }
        val burned=g.sumOf { it.fused }
        val kin=g.sumOf { .5*it.mass*((it.vx-vx).pow(2)+(it.vy-vy).pow(2)) }
        val binding=G0*gravity*m*m/(2*sqrt(radius*radius+SOFT2))
        val eligible=m>=.6 && g.size>=8 && radius<.045 && fuel>=.12*m &&
            burned>=.75*fuel && kin<binding && radius.isFinite()
        val streak=if(eligible) (compactStreak[id] ?: 0)+1 else 0
        if(streak>0) compactStreak[id]=streak else compactStreak.remove(id)
        if(streak>=6) {
            compactStreak.remove(id)
            val nature=when { m>=3.0 -> CelestialNature.BLACK_HOLE; m>=1.6 -> CelestialNature.NEUTRON_STAR; else -> CelestialNature.WHITE_DWARF }
            return g to nature
        }
    }
    return null
}

internal fun LivingWorld.accretionCandidate():Pair<List<Packet>,CelestialNature>? {
    val cores=packets.filter { it.isCompact }
    for(core in cores) {
        val radius=core.compactRadius()
        val captured=packets.filter { p ->
            p!==core && hypot(p.x-core.x,p.y-core.y)<=radius &&
                (!p.isCompact || core.mass>=p.mass) &&
                (core.compact==CelestialNature.BLACK_HOLE ||
                    .5*((p.vx-core.vx).pow(2)+(p.vy-core.vy).pow(2)) <
                    G0*gravity*(core.mass+p.mass)/sqrt(radius*radius+SOFT2))
        }
        if(captured.isEmpty()) continue
        val total=core.mass+captured.sumOf { it.mass }
        val nature=when {
            core.compact==CelestialNature.BLACK_HOLE || captured.any { it.compact==CelestialNature.BLACK_HOLE } || total>=3.0 -> CelestialNature.BLACK_HOLE
            core.compact==CelestialNature.NEUTRON_STAR || captured.any { it.compact==CelestialNature.NEUTRON_STAR } || total>=1.6 -> CelestialNature.NEUTRON_STAR
            else -> CelestialNature.WHITE_DWARF
        }
        return (listOf(core)+captured) to nature
    }
    return null
}

/** Coalescence preserves mass, COM, momentum, elemental material ledger and
 * angular momentum (stored intrinsic spin). Relative kinetic energy becomes
 * heat; missing resolved self-potential is explicitly kept as binding. */
internal fun LivingWorld.coalesce(group:List<Packet>,nature:CelestialNature,potentialBefore:Double):Packet {
    require(group.size>=2 && group.distinctBy { it.id }.size==group.size)
    val before=mechanicalEnergy(potentialBefore)
    val m=group.sumOf { it.mass }
    val cx=group.sumOf { it.mass*it.x }/m
    val cy=group.sumOf { it.mass*it.y }/m
    val vx=group.sumOf { it.mass*it.vx }/m
    val vy=group.sumOf { it.mass*it.vy }/m
    val relative=group.sumOf { .5*it.mass*((it.vx-vx).pow(2)+(it.vy-vy).pow(2)) }
    val mix=DoubleArray(MatterMaterial.entries.size)
    for(p in group) p.compositionMass().forEachIndexed { i,value -> mix[i]+=value }
    val dominant=MatterMaterial.entries[mix.indices.maxByOrNull { mix[it] } ?: 0]
    val existing=group.firstOrNull { it.isCompact }
    val owner=existing?.owner ?: group.first().owner.takeIf { it>0 } ?: nextBody++
    val heat=group.sumOf { it.heat }+relative
    val emittedFlare=max(min(heat*.15,relative*.5),max(0.0,heat-m*10))
    val spin=group.sumOf { it.intrinsicSpin+it.mass*((it.x-cx)*(it.vy-vy)-(it.y-cy)*(it.vx-vx)) }
    val core=Packet(existing?.id ?: group.minOf { it.id },cx,cy,vx,vy,m,heat-emittedFlare,dominant,
        water=group.sumOf { it.water },owner=owner,streak=3,fused=group.sumOf { it.fused }.coerceAtMost(m-group.sumOf { it.water }),
        compact=nature,intrinsicSpin=spin,binding=group.sumOf { it.binding },mixture=mix)
    val ids=group.mapTo(HashSet<Int>()) { it.id }
    packets.removeAll { it.id in ids }
    packets.add(core)
    packets.sortBy { it.id }
    core.properties()
    val after=mechanicalEnergy(Gravity(packets).evaluate(gravity))
    core.binding+=before-after-emittedFlare
    emitted+=emittedFlare
    radiation.emitted(core,emittedFlare)
    record("AX-$owner · ${nature.title} · масса %.3f · захвачено %d пак.".format(m,group.size))
    return core
}
