package dev.axiom.launcher

import kotlin.math.*

/** Information layer only: these are not additional gravitating particles.
 * Water/metal/spin are measured from the real world, population units are
 * abstract biomass, and the magnetic moment is a qualitative dynamo proxy. */
internal data class Habitat(val id:Int,val water:Double,val metal:Double,val spin:Double,
    val shielding:Double,val temperature:Double,val radiation:Double,val suitability:Double)
internal data class Biosphere(val id:Int,val biomass:Double=0.0,val diversity:Double=0.0,
    val tolerance:Double=35.0,val age:Double=0.0,val extinctions:Int=0)
internal data class ResearchProbe(val id:Int,val source:Int,val target:Int,val x:Float,val y:Float,
    val vx:Float,val vy:Float,val fuel:Float=12f,val age:Float=0f)
internal data class ProbeReading(val probeId:Int,val bodyId:Int,val time:Float,val temperature:Double,
    val water:Double,val radiation:Double,val shielding:Double)
internal data class DiscoveryState(val biospheres:List<Biosphere> = emptyList(),
    val probes:List<ResearchProbe> = emptyList(),val readings:List<ProbeReading> = emptyList(),
    val nextProbe:Int=1,val lost:Int=0,val clock:Float=0f,val cooldown:Float=0f)
internal class LivingDiscovery {
    var state=DiscoveryState()
        private set
    var habitats:List<Habitat> = emptyList()
        private set
    private fun probeGravity(x:Float,y:Float,bodies:List<CelestialBody>,gravity:Float):Pair<Float,Float>{
        var ax=0.0;var ay=0.0
        for(b in bodies){val dx=(b.x-x).toDouble();val dy=(b.y-y).toDouble();val r2=dx*dx+dy*dy+OrbitMechanics.SOFTENING*OrbitMechanics.SOFTENING;val a=OrbitMechanics.G*gravity*b.mass/(r2*sqrt(r2));ax+=a*dx;ay+=a*dy}
        return ax.toFloat() to ay.toFloat()
    }
    fun restore(s:DiscoveryState){state=s;habitats=emptyList()}
    fun sample(bodies:List<CelestialBody>,grains:List<SandGrain>,doses:Map<Int,Float>):List<Habitat>{
        val byOwner=grains.filter{it.owner>=0}.groupBy{it.owner}
        habitats=bodies.filter{it.stellarClass==StellarClass.PLANET && it.nature==CelestialNature.ORDINARY}.mapNotNull{b->
            val group=byOwner[b.id] ?: return@mapNotNull null
            val mass=group.sumOf{it.mass.toDouble()}.coerceAtLeast(1e-12)
            val water=group.sumOf{p->p.mass*(p.mixture?.get(MixtureChemistry.WATER) ?: if(p.material in listOf(MatterMaterial.WATER,MatterMaterial.ICE,MatterMaterial.STEAM))1.0 else 0.0)}/mass
            val metal=group.sumOf{if(it.material==MatterMaterial.IRON || it.material==MatterMaterial.NICKEL)it.mass.toDouble() else 0.0}/mass
            val angular=group.sumOf{p->p.mass.toDouble()*((p.x-b.x)*(p.vy-b.vy)-(p.y-b.y)*(p.vx-b.vx))}
            val inertia=group.sumOf{p->p.mass.toDouble()*((p.x-b.x).pow(2)+(p.y-b.y).pow(2))}
            val spin=abs(angular)/inertia.coerceAtLeast(1e-10)
            val shield=(metal*spin*.8).coerceIn(0.0,.90)
            val dose=(doses[b.id] ?: 0f)*(1-shield)
            val t=b.temperature.toDouble()
            val fit=(1-abs(t-292)/125).coerceIn(0.0,1.0)*(water*12).coerceIn(0.0,1.0)*exp(-dose)
            Habitat(b.id,water,metal,spin,shield,t,dose,fit)
        }
        return habitats
    }
    fun step(dt:Float,elapsed:Float,bodies:List<CelestialBody>,grains:List<SandGrain>,
        doses:Map<Int,Float>,colonies:List<Colony>,gravity:Float,bounds:SpaceBounds,
        lifeEnabled:Boolean):List<String>{
        val notes=ArrayList<String>()
        val clock=state.clock+dt
        val measure=clock>=.5f
        val h=if(measure)clock else 0f
        val env=if(measure || habitats.isEmpty())sample(bodies,grains,doses) else habitats
        val map=env.associateBy{it.id}
        var bios=state.biospheres
        if(measure && lifeEnabled){
            val old=bios.associateBy{it.id}
            bios=env.map{e->
                val s=old[e.id] ?: Biosphere(e.id)
                val tolerance=s.tolerance
                val fit=(1-abs(e.temperature-292)/max(35.0,tolerance*2)).coerceIn(0.0,1.0)*(e.water*12).coerceIn(0.0,1.0)*exp(-e.radiation)
                val seed=if(fit>.65 && s.biomass==0.0) .0001*h else 0.0
                val growth=s.biomass*(.045*fit*(1-s.biomass)-.025*(1-fit)-.09*e.radiation)*h
                val biomass=(s.biomass+growth+seed).coerceIn(0.0,1.0)
                val extinct=s.biomass>0 && biomass<1e-6
                if(s.biomass==0.0 && biomass>0)notes.add("Биосфера №${e.id}: первые формы")
                if(extinct)notes.add("Биосфера №${e.id}: вымирание")
                s.copy(biomass=if(extinct)0.0 else biomass,diversity=(s.diversity+h*(biomass*fit*.012-(1-fit)*.01*s.diversity)).coerceIn(0.0,1.0),
                    tolerance=(tolerance+h*.006*biomass*(abs(e.temperature-292)-tolerance)).coerceIn(20.0,90.0),
                    age=s.age+h,extinctions=s.extinctions+if(extinct)1 else 0)
            }.take(64)
        }
        var cooldown=(state.cooldown-dt).coerceAtLeast(0f);var next=state.nextProbe
        var lost=state.lost;var reports=state.readings
        val byId=bodies.associateBy{it.id}
        val flying=ArrayList<ResearchProbe>()
        for(p in state.probes){
            val target=byId[p.target]
            if(target==null || p.age>45f){lost++;continue}
            val dx=target.x-p.x;val dy=target.y-p.y;val distance=hypot(dx,dy).coerceAtLeast(.0001f)
            if(distance<structureRadius(target)+.009f){
                val e=map[target.id]
                reports=(reports+ProbeReading(p.id,target.id,elapsed,target.temperature.toDouble(),e?.water ?: 0.0,e?.radiation ?: 0.0,e?.shielding ?: 0.0)).takeLast(32)
                notes.add("Зонд №${p.id}: измерения тела №${target.id}");continue
            }
            val field=probeGravity(p.x,p.y,bodies,gravity)
            val speed=min(.12f,sqrt(distance*.12f))
            var ax=(target.vx+dx/distance*speed-p.vx)*2-field.first
            var ay=(target.vy+dy/distance*speed-p.vy)*2-field.second
            val force=hypot(ax,ay);val limit=if(p.fuel>0).06f else 0f
            if(force>limit){ax*=limit/force;ay*=limit/force}
            val vx=p.vx+(ax+field.first)*dt;val vy=p.vy+(ay+field.second)*dt
            val x=p.x+vx*dt;val y=p.y+vy*dt
            if(!x.isFinite() || !y.isFinite() || !bounds.contains(x,y)){lost++;continue}
            flying.add(p.copy(x=x,y=y,vx=vx,vy=vy,fuel=(p.fuel-dt*hypot(ax,ay)/.06f).coerceAtLeast(0f),age=p.age+dt))
        }
        if(lifeEnabled && cooldown<=0 && flying.size<6){
            val colony=colonies.firstOrNull{it.technology>.4 && it.age>15 && it.population>8000}
            val source=colony?.let{byId[it.bodyId]}
            val target=if(source==null)null else env.filter{it.id!=source.id && flying.none{p->p.target==it.id}}
                .minByOrNull{e->reports.count{it.bodyId==e.id}*10-e.suitability}?.let{byId[it.id]}
            if(source!=null && target!=null){
                flying.add(ResearchProbe(next++,source.id,target.id,source.x,source.y,source.vx,source.vy))
                cooldown=25f;notes.add("Исследовательский зонд отправлен к №${target.id}")
            }
        }
        state=DiscoveryState(bios,flying,reports,next,lost,if(measure)0f else clock,cooldown)
        return notes
    }
}
