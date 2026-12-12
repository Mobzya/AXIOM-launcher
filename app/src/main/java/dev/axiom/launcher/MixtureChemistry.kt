package dev.axiom.launcher

import kotlin.math.*

/** Partial-packet stoichiometry for explicitly known H2, O2 and H2O.
 * Other minerals remain opaque material types; never infer their formula.
 * Concentrations are mass fractions, not extra gravitational matter. */
internal object MixtureChemistry {
    const val H=0
    const val O=1
    const val WATER=2
    fun pure(p:SandGrain):DoubleArray? = when(p.material) {
        MatterMaterial.HYDROGEN,MatterMaterial.PLASMA -> doubleArrayOf(1.0,0.0,0.0)
        MatterMaterial.OXYGEN -> doubleArrayOf(0.0,1.0,0.0)
        MatterMaterial.WATER,MatterMaterial.ICE,MatterMaterial.STEAM -> doubleArrayOf(0.0,0.0,1.0)
        else -> null
    }
    fun fractions(p:SandGrain)=p.mixture ?: pure(p)
    fun chemical(p:SandGrain):Double? {
        val c=p.mixture ?: return null
        return p.mass*(c[H]*.000080+c[O]*.000160+c[WATER]*.000030)
    }
    fun react(a:SandGrain,b:SandGrain,potential:(MatterMaterial)->Double):Boolean {
        val ca=fractions(a) ?: return false
        val cb=fractions(b) ?: return false
        val t=.5*(a.heat/a.mass+b.heat/b.mass)/.000001
        if(t<700)return false
        val hydrogen=a.mass*ca[H]+b.mass*cb[H]
        val oxygen=a.mass*ca[O]+b.mass*cb[O]
        val water=a.mass*ca[WATER]+b.mass*cb[WATER]
        val burned=min(hydrogen,oxygen/8)*.16
        if(burned<1e-12)return false
        val total=a.mass.toDouble()+b.mass
        val c=doubleArrayOf((hydrogen-burned)/total,(oxygen-8*burned)/total,(water+9*burned)/total)
        val before=(chemical(a) ?: a.mass*potential(a.material))+(chemical(b) ?: b.mass*potential(b.material))
        val after=total*(c[H]*.000080+c[O]*.000160+c[WATER]*.000030)
        val released=before-after
        if(released<0 && a.heat+b.heat< -released)return false
        // Mix only supported species. Canonical phases are display labels.
        val oldHeat=a.heat+b.heat
        for(p in listOf(a,b)) {
            p.mixture=c.copyOf()
            p.heat=(p.heat+released*(if(released>=0)p.mass/total else p.heat/oldHeat.coerceAtLeast(1e-20))).coerceAtLeast(0.0)
            val dominant=c.indices.maxByOrNull{c[it]} ?: H
            p.material=when(dominant){H->MatterMaterial.HYDROGEN;O->MatterMaterial.OXYGEN;else->MatterMaterial.STEAM}
        }
        return true
    }
}
