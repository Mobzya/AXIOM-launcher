package dev.axiom.launcher

import kotlin.math.*
import dev.axiom.launcher.MatterMaterial.*

private val Packet.metal get() = species==IRON || species==NICKEL
private val Packet.aqueous get() = species==WATER || species==ICE || species==STEAM || water>mass*.5
private val Packet.cv get() = when {
    aqueous -> .000002
    metal -> .0000006
    species.gas -> .0000015
    else -> .000001
}

// Specific enthalpy in model units. Two plateaus reserve latent heat.
internal fun Packet.properties() {
    if(isCompact) {
        radius=compactRadius();temperature=heat/(mass*.000001)
        phase=3;return
    }
    val capacity = cv
    val melt = when { aqueous -> 160.0; species.gas -> 0.0; else -> 750.0 }
    val boil = when {
        aqueous -> 250.0+25*ln(1+density/10)
        species.gas -> 0.0
        else -> 1700.0
    }
    var t = heat/(mass*capacity)
    phase = 0
    if (t>=melt) {
        val latent = if (melt>0) 60.0 else .0
        if (t>=melt+latent) phase = 1
        t = max(melt,t-latent)
    }
    if (t>=boil) {
        val latent = if (boil>0) 240.0 else .0
        if (t>=boil+latent) phase = 2
        t = max(boil,t-latent)
    }
    if (t>3000) phase = 3
    temperature = t
    radius = (.0026*sqrt(mass/.01)*(if (metal) .8 else 1.0)*
        when (phase) { 0 -> 1.0; 1 -> 1.1; else -> 1.45 }).coerceIn(.00065,.0045)
}

internal fun conduct(a: Packet,b: Packet,dt: Double) {
    val rate = if (a.metal && b.metal) 8.0 else 1.4
    val q = (a.temperature-b.temperature)*min(1.0,rate*dt) /
        (1/(a.mass*a.cv)+1/(b.mass*b.cv))
    val transfer = q.coerceIn(-b.heat,a.heat)
    a.heat -= transfer
    b.heat += transfer
}

// Hydrogen and oxygen packets retain the product locally in their original mass shares.
internal fun react(h: Packet,o: Packet,dt: Double) {
    if (h.species!=HYDROGEN || o.species!=OXYGEN) return
    val activation = ((h.temperature+o.temperature)*.5-180)/300
    if (activation<=0) return
    val consumed = max(0.0,min(h.mass-h.water-h.fused,(o.mass-o.water)/8))*min(1.0,activation*dt*4)
    h.water += consumed
    o.water += consumed*8
    h.heat += consumed*.001
    o.heat += consumed*.008
}

internal class Continuum(val w: LivingWorld, val grid: Neighbors) {
    private val p = w.packets
    private val h2 = grid.h*grid.h
    private val norm = 4/(PI*h2)

    fun measure() {
        grid.build()
        for (a in p) a.density = a.mass*norm
        grid.pairs { i,j,_,_,r2 ->
            if(p[i].isCompact || p[j].isCompact) return@pairs
            val t = 1-r2/h2
            val weight = norm*t*t*t
            p[i].density += p[j].mass*weight
            p[j].density += p[i].mass*weight
        }
        for (a in p) a.properties()
    }

    private fun pressureTerm(a: Packet): Double = when (a.phase) {
        2,3 -> .32*a.heat/a.mass
        1 -> .005*max(0.0,1-90/a.density)
        else -> 0.0
    } / a.density

    fun advance() {
        var remaining = DT
        while (remaining>1e-12) {
            var dt = remaining
            // Relative motion determines contacts. Removing a shared translation
            // avoids needless tiny steps when a cloud drifts across the world.
            val reference=p.firstOrNull()
            val vx0=reference?.vx ?: 0.0; val vy0=reference?.vy ?: 0.0
            for (a in p) {
                val dx=a.vx-vx0; val dy=a.vy-vy0
                val speed=sqrt(dx*dx+dy*dy)
                dt = min(dt,.65*a.radius/(speed+1e-12))
            }
            for (a in p) {
                a.x += .5*dt*a.vx
                a.y += .5*dt*a.vy
            }
            measure()
            grid.pairs { i,j,dx,dy,r2 ->
                val a = p[i]
                val b = p[j]
                if(a.isCompact || b.isCompact) return@pairs
                val r = sqrt(r2)
                val nx = if (r==.0) 1.0 else dx/r
                val ny = if (r==.0) .0 else dy/r
                val t = 1-r2/h2
                val reduced = a.mass*b.mass/(a.mass+b.mass)
                val rel = (b.vx-a.vx)*nx+(b.vy-a.vy)*ny
                val touching = a.radius+b.radius
                val gas = a.phase>=2 || b.phase>=2
                val liquid = a.phase==1 || b.phase==1
                val viscosity = when { gas -> .8; liquid -> 6.0; else -> .0 }
                var impulse = dt*a.mass*b.mass*(pressureTerm(a)+pressureTerm(b))*6*norm*r*t*t/h2
                impulse -= reduced*rel*min(.25,viscosity*dt*t*t)
                if (r<touching) {
                    val restitution = when { gas -> .12; liquid -> .22; else -> .58 }
                    val rebound = -min(0.0,rel)*(1+restitution)
                    impulse = max(impulse,reduced*max(rebound,dt*550*(touching-r)))
                } else if (!gas && r<touching*1.5) {
                    val strength = if (liquid) 12.0 else 85.0
                    impulse -= reduced*dt*strength*(r-touching)*(3-2*r/touching)
                }
                // Bound positive work by the available heat of this pair.
                val available = .25*(a.heat+b.heat)
                val limit = sqrt(rel*rel+2*available/reduced)
                impulse = impulse.coerceIn(reduced*(-limit-rel),reduced*(limit-rel))
                val change = impulse*(rel+.5*impulse/reduced)
                val share = if (change>0) a.heat/(a.heat+b.heat) else .5
                a.heat = max(.0,a.heat-change*share)
                b.heat = max(.0,b.heat-change*(1-share))
                a.vx -= impulse*nx/a.mass
                a.vy -= impulse*ny/a.mass
                b.vx += impulse*nx/b.mass
                b.vy += impulse*ny/b.mass
                if (r<2*touching) {
                    a.properties()
                    b.properties()
                    conduct(a,b,dt)
                    if (a.species==HYDROGEN) react(a,b,dt) else react(b,a,dt)
                }
            }
            for (a in p) {
                a.properties()
                val power = if(a.compact==CelestialNature.BLACK_HOLE) 0.0 else 2e-12*a.radius*a.radius*a.temperature.pow(4)/(1+a.density/80)
                val q = min(.1*a.heat,dt*power)
                a.heat -= q
                w.emitted += q
                w.radiation.emitted(a,q)
                a.x += .5*dt*a.vx
                a.y += .5*dt*a.vy
            }
            remaining -= dt
        }
    }
}
