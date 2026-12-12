package dev.axiom.launcher

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class AdvancedContinuumTest {
    private fun grain(id:Int,x:Float,y:Float,m:Float,material:MatterMaterial,heat:Double=.001,owner:Int=-1)=
        SandGrain(id,x,y,0f,0f,m,heat,material,owner)
    @Test fun fluidPressureBalancesHeatAndMomentum() {
        val a=grain(1,.5f,.5f,.02f,MatterMaterial.HYDROGEN)
        val b=grain(2,.506f,.5f,.04f,MatterMaterial.WATER)
        fun energy()=a.heat+b.heat+.5*a.mass*(a.vx*a.vx+a.vy*a.vy)+.5*b.mass*(b.vx*b.vx+b.vy*b.vy)
        val before=energy()
        FluidDynamics().step(listOf(a,b),.016)
        assertTrue(a.vx<0 && b.vx>0)
        assertEquals(0.0,(a.mass*a.vx+b.mass*b.vx).toDouble(),1e-9)
        assertEquals(before,energy(),1e-10)
    }
    @Test fun partialChemistryPreservesHydrogenAndOxygenAndEnergy() {
        val sand=AstronomicalUniverse().apply{continuumPhysics=true;advancedMatter=true}
        val a=grain(1,.5f,.5f,.1f,MatterMaterial.HYDROGEN)
        val b=grain(2,.502f,.5f,.1f,MatterMaterial.OXYGEN)
        sand.grains.addAll(listOf(a,b))
        fun elements():Pair<Double,Double>{
            var h=0.0;var o=0.0
            for(p in sand.grains){val c=MixtureChemistry.fractions(p)!!;h+=p.mass*(c[0]+c[2]/9);o+=p.mass*(c[1]+8*c[2]/9)}
            return h to o
        }
        val before=elements();val e=sand.totals().let{it.internal+it.chemical}
        assertTrue(sand.reactPair(a,b))
        assertTrue(a.mixture!![2]>0 && a.mixture!![0]>0 && a.mixture!![1]>0)
        assertEquals(before.first,elements().first,1e-9)
        assertEquals(before.second,elements().second,1e-9)
        assertEquals(e,sand.totals().let{it.internal+it.chemical},1e-10)
        val snapshot=sand.snapshot();sand.restore(snapshot)
        assertArrayEquals(snapshot.mixtures[1]!!,sand.grains[0].mixture!!,0.0)
    }
    @Test fun habitatUsesMeasuredWaterAndSpin() {
        val p=listOf(grain(1,.49f,.5f,.2f,MatterMaterial.WATER,owner=1),
            grain(2,.51f,.5f,.2f,MatterMaterial.IRON,owner=1))
        p[0].vy=-.04f;p[1].vy=.04f
        val b=CelestialBody(1,2,.4f,1f,.5f,.5f,0f,0f,temperature=292f,stellarClass=StellarClass.PLANET)
        val d=LivingDiscovery()
        val e=d.sample(listOf(b),p,mapOf(1 to .2f)).single()
        assertEquals(.5,e.water,1e-6);assertTrue(e.shielding>0);assertTrue(e.radiation<.2)
        repeat(30){d.step(.1f,it*.1f,listOf(b),p,emptyMap(),emptyList(),1f,SpaceBounds(),true)}
        assertTrue(d.state.biospheres.single().biomass>0)
        val state=d.state;d.restore(state);assertEquals(state,d.state)
    }
    @Test fun fieldMapsAreFiniteAndEmptyWorldTransparent() {
        val f=ScienceFields()
        val empty=f.sample(ScienceField.DENSITY,emptyList(),emptyList(),emptyList(),SpaceBounds(),1f)!!
        assertTrue(empty.pixels.all{it ushr 24==0})
        val p=listOf(grain(1,.5f,.5f,.2f,MatterMaterial.WATER))
        val full=f.sample(ScienceField.TEMPERATURE,p,emptyList(),emptyList(),SpaceBounds(),1f)!!
        assertEquals(48*48,full.pixels.size);assertTrue(full.pixels.any{it ushr 24>0})
    }
}
