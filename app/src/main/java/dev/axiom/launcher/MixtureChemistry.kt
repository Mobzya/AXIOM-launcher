package dev.axiom.launcher

import kotlin.math.*

/** Composition mass fractions. Known molecules have explicit stoichiometry;
 * remaining material IDs retain their identity as opaque mixtures. */
internal object MixtureChemistry {
    const val H=0; const val O=1; const val WATER=2
    const val CO2=3; const val N2=4; const val FE_OXIDE=5; const val NI_OXIDE=6; const val SO2=7
    private const val RAW=8
    val size=RAW+MatterMaterial.entries.size
    private fun slot(m:MatterMaterial)=when(m){
        MatterMaterial.HYDROGEN->H;MatterMaterial.OXYGEN->O;MatterMaterial.WATER->WATER
        else->RAW+m.ordinal
    }
    fun pure(p:SandGrain)=DoubleArray(size).also{it[slot(p.material)]=1.0}
    fun fractions(p:SandGrain)=p.mixture ?: pure(p)
    fun waterFraction(p:SandGrain):Double {
        val c=p.mixture ?: return if(p.material in listOf(MatterMaterial.WATER,MatterMaterial.ICE,MatterMaterial.STEAM))1.0 else 0.0
        return c[WATER]+c[slot(MatterMaterial.ICE)]+c[slot(MatterMaterial.STEAM)]
    }
    fun metalFraction(p:SandGrain):Double {
        val c=p.mixture ?: return if(p.material==MatterMaterial.IRON || p.material==MatterMaterial.NICKEL)1.0 else 0.0
        return c[slot(MatterMaterial.IRON)]+c[slot(MatterMaterial.NICKEL)]
    }
    fun hydrogenFraction(p:SandGrain):Double = p.mixture?.let{it[H]+it[slot(MatterMaterial.PLASMA)]}
        ?: if(p.material==MatterMaterial.HYDROGEN || p.material==MatterMaterial.PLASMA)1.0 else 0.0
    private fun label(i:Int):MatterMaterial=when(i){
        H->MatterMaterial.HYDROGEN;O->MatterMaterial.OXYGEN;WATER->MatterMaterial.WATER;CO2->MatterMaterial.STEAM
        N2->MatterMaterial.AMMONIA;FE_OXIDE,NI_OXIDE->MatterMaterial.OXIDE;SO2->MatterMaterial.STEAM
        else->MatterMaterial.entries[i-RAW]
    }
    fun name(i:Int):String=when(i){H->"H₂";O->"O₂";WATER->"H₂O";CO2->"CO₂";N2->"N₂";FE_OXIDE->"Fe₂O₃";NI_OXIDE->"NiO";SO2->"SO₂";else->MatterMaterial.entries[i-RAW].name}
    private fun potential(i:Int,p:(MatterMaterial)->Double):Double=when(i){
        H->p(MatterMaterial.HYDROGEN);O->p(MatterMaterial.OXYGEN);WATER->p(MatterMaterial.WATER)
        CO2->.000025;N2->.000190;FE_OXIDE->.000070;NI_OXIDE->.000070;SO2->.000040
        else->p(MatterMaterial.entries[i-RAW])
    }
    fun chemical(p:SandGrain,energy:(MatterMaterial)->Double):Double? {
        val c=p.mixture ?: return null
        return p.mass*c.indices.sumOf{c[it]*potential(it,energy)}
    }
    fun combine(group:List<SandGrain>):DoubleArray {
        val result=DoubleArray(size);var mass=0.0
        for(p in group){val m=p.mass.toDouble();mass+=m;val c=p.mixture;if(c==null)result[slot(p.material)]+=m else for(i in c.indices)result[i]+=m*c[i]}
        if(mass>0)for(i in result.indices)result[i]/=mass
        return result
    }
    /** Reversible partial phase transitions keep chemical species mass and pay latent heat. */
    fun equilibrate(p:SandGrain,energy:(MatterMaterial)->Double):Boolean {
        val c=p.mixture ?: return false
        if(p.material==MatterMaterial.CARBON)return false // compact cores retain accounting composition
        val t=p.heat/(p.mass*.000001)
        val ice=slot(MatterMaterial.ICE);val steam=slot(MatterMaterial.STEAM);val plasma=slot(MatterMaterial.PLASMA)
        val pair=when {
            t>420 && c[WATER]>1e-8 -> WATER to steam
            t<295 && c[steam]>1e-8 -> steam to WATER
            t>=290 && c[ice]>1e-8 -> ice to WATER
            t<260 && c[WATER]>1e-8 -> WATER to ice
            t>4000 && c[H]>1e-8 -> H to plasma
            t<2500 && c[plasma]>1e-8 -> plasma to H
            else -> return false
        }
        val delta=potential(pair.second,energy)-potential(pair.first,energy)
        var moved=c[pair.first]*.2
        if(delta>0)moved=min(moved,p.heat/(p.mass*delta)*.5)
        if(moved<1e-10)return false
        c[pair.first]-=moved;c[pair.second]+=moved
        p.heat=(p.heat-p.mass*moved*delta).coerceAtLeast(0.0)
        p.material=label(c.indices.maxByOrNull{c[it]} ?: H)
        return true
    }
    private data class Reaction(val a:Int,val b:Int,val ra:Double,val rb:Double,val out:Int,val amount:Double,
        val second:Int=-1,val secondAmount:Double=0.0,val threshold:Double)
    private val reactions=listOf(
        Reaction(H,O,1.0,8.0,WATER,9.0,threshold=700.0),
        Reaction(slot(MatterMaterial.METHANE),O,16.0,64.0,CO2,44.0,WATER,36.0,850.0),
        Reaction(slot(MatterMaterial.CARBON),O,12.0,32.0,CO2,44.0,threshold=1050.0),
        Reaction(slot(MatterMaterial.IRON),O,224.0,96.0,FE_OXIDE,320.0,threshold=470.0),
        Reaction(slot(MatterMaterial.NICKEL),O,59.0,16.0,NI_OXIDE,75.0,threshold=650.0),
        Reaction(slot(MatterMaterial.SULFUR),O,32.0,32.0,SO2,64.0,threshold=850.0)
    )
    fun react(a:SandGrain,b:SandGrain,potential:(MatterMaterial)->Double):Boolean {
        // Compact cores use composition for accounting, not molecular chemistry.
        if((a.material==MatterMaterial.CARBON && a.mixture!=null) || (b.material==MatterMaterial.CARBON && b.mixture!=null))return false
        val t=.5*(a.heat/a.mass+b.heat/b.mass)/.000001
        if(t<470)return false
        // Avoid allocating full concentration arrays for inert contacts.
        if(a.mixture==null && b.mixture==null && a.material!=MatterMaterial.OXYGEN && b.material!=MatterMaterial.OXYGEN && a.material!=MatterMaterial.AMMONIA && b.material!=MatterMaterial.AMMONIA)return false
        val ca=fractions(a);val cb=fractions(b)
        val total=a.mass.toDouble()+b.mass
        val m=DoubleArray(size){a.mass*ca[it]+b.mass*cb[it]}
        var changed=false
        for(r in reactions){
            if(t<r.threshold)continue
            val extent=min(m[r.a]/r.ra,m[r.b]/r.rb)*.16
            if(extent<1e-12)continue
            m[r.a]-=extent*r.ra;m[r.b]-=extent*r.rb;m[r.out]+=extent*r.amount
            if(r.second>=0)m[r.second]+=extent*r.secondAmount
            changed=true
        }
        // Ammonia decomposition: 34 NH3 mass -> 28 N2 + 6 H2.
        val ammonia=slot(MatterMaterial.AMMONIA)
        if(t>2000 && m[ammonia]>1e-10){val amount=m[ammonia]*.10;m[ammonia]-=amount;m[N2]+=amount*28/34;m[H]+=amount*6/34;changed=true}
        if(!changed)return false
        val c=DoubleArray(size){m[it]/total}
        val before=(chemical(a,potential) ?: a.mass*potential(a.material))+(chemical(b,potential) ?: b.mass*potential(b.material))
        val after=total*c.indices.sumOf{c[it]*this.potential(it,potential)}
        val released=before-after
        val oldHeat=a.heat+b.heat
        if(released< -oldHeat)return false
        for(p in listOf(a,b)){
            p.mixture=c.copyOf()
            p.heat=(p.heat+released*(if(released>=0)p.mass/total else p.heat/oldHeat.coerceAtLeast(1e-20))).coerceAtLeast(0.0)
            p.material=label(c.indices.maxByOrNull{c[it]} ?: H)
        }
        return true
    }
}
