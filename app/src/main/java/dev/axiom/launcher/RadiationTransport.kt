package dev.axiom.launcher

import kotlin.math.*

/** Finite-energy outgoing radiation pulses. The energy has already left the
 * matter ledger (w.emitted); absorption returns a bounded share to matter.
 * Radius uses model units, not the physical speed of light. */
internal data class RadiationPulse(val source:Int,val x:Double,val y:Double,
    val radius:Double,val energy:Double,val age:Double=0.0)

internal class RadiationTransport {
    val pulses=ArrayList<RadiationPulse>()
    private val sources=HashMap<Int,DoubleArray>()
    val doses=HashMap<Int,Float>()
    fun emitted(p:Packet,q:Double) {
        if(p.owner<=0 || p.temperature<800 || q<=0) return
        val s=sources.getOrPut(p.owner) { DoubleArray(3) }
        s[0]+=q; s[1]+=q*p.x; s[2]+=q*p.y
    }
    fun step(w:LivingWorld) {
        val dt=DT
        if(w.tick%30L==0L) {
            for((id,s) in sources.toSortedMap()) if(s[0]>1e-10 && pulses.size<32) {
                val energy=s[0]*.5
                pulses.add(RadiationPulse(id,s[1]/s[0],s[2]/s[0],0.0,energy))
            }
            sources.clear()
        }
        if(w.tick%6L!=0L) return
        if(w.tick%60L==0L && doses.isNotEmpty()) {
            val owners=w.packets.mapTo(HashSet<Int>()) { it.owner }
            doses.keys.retainAll(owners)
        }
        val h=dt*6
        val entries=doses.entries.iterator()
        while(entries.hasNext()) {
            val e=entries.next(); val value=e.value*exp(-h*.025).toFloat()
            if(value<1e-5f) entries.remove() else e.setValue(value)
        }
        for(i in pulses.lastIndex downTo 0) {
            val pulse=pulses[i]
            val outer=pulse.radius+.18*h
            var remaining=pulse.energy
            // A packet receives energy only while the front crosses its area.
            // Geometric dilution and optical depth are effective 2D quantities.
            for(p in w.packets) {
                if(p.owner==pulse.source || remaining<=0) continue
                val distance=hypot(p.x-pulse.x,p.y-pulse.y)
                if(distance<pulse.radius || distance>=outer) continue
                val fraction=(p.radius/(PI*max(distance,p.radius))).coerceIn(0.0,.2)
                val heat=min(min(remaining,pulse.energy*fraction),max(0.0,p.mass*10-p.heat))
                if(heat<=0) continue
                p.heat+=heat; remaining-=heat; w.emitted-=heat
                p.properties()
                if(p.owner>0) doses[p.owner]=((doses[p.owner] ?: 0f)+
                    (heat/p.mass*30).toFloat()).coerceAtMost(5f)
            }
            if(pulse.age+h>=8.0 || remaining<=1e-12) pulses.removeAt(i)
            else pulses[i]=pulse.copy(radius=outer,energy=remaining,age=pulse.age+h)
        }
    }
    data class Snapshot(val pulses:List<RadiationPulse>,val sources:Map<Int,DoubleArray>,val doses:Map<Int,Float>)
    fun snapshot()=Snapshot(pulses.toList(),sources.mapValues { it.value.copyOf() },doses.toMap())
    fun restore(s:Snapshot) { pulses.clear();pulses.addAll(s.pulses);sources.clear();sources.putAll(s.sources);doses.clear();doses.putAll(s.doses) }
}
