package dev.axiom.launcher

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class ContinuumPhysicsTest {
    private fun grain(id:Int,x:Float,y:Float,m:Float=.02f,heat:Double=.00004,owner:Int=-1,material:MatterMaterial=MatterMaterial.HYDROGEN)=
        SandGrain(id,x,y,0f,0f,m,heat,material,owner)
    @Test fun freeDebrisAttractsWithNoNetForce() {
        val p=listOf(grain(1,.2f,.4f),grain(2,.8f,.4f,.04f),grain(3,.8f,.6f,.03f))
        val x=DoubleArray(3);val y=DoubleArray(3)
        val energy=DebrisGravity().evaluate(p,OrbitMechanics.G,x,y)
        assertTrue(x[0]>0);assertTrue(x[1]<0);assertTrue(energy<0)
        assertEquals(0.0,p.indices.sumOf{p[it].mass*x[it]},1e-12)
        assertEquals(0.0,p.indices.sumOf{p[it].mass*y[it]},1e-12)
    }
    @Test fun thermalExpansionConsumesHeatAndPreservesMomentum() {
        val a=grain(1,.5f,.5f);val b=grain(2,.504f,.5f,.04f)
        fun energy()=a.heat+b.heat+.5*a.mass*(a.vx*a.vx+a.vy*a.vy)+.5*b.mass*(b.vx*b.vx+b.vy*b.vy)
        val e=energy()
        gasPressure(a,b,.016)
        assertTrue(a.vx<0 && b.vx>0)
        assertEquals(0.0,(a.mass*a.vx+b.mass*b.vx).toDouble(),1e-10)
        assertEquals(e,energy(),1e-10)
    }
    @Test fun continuousChemistryRejectsUnbalancedReactions() {
        val sand=AstronomicalUniverse().apply{continuumPhysics=true}
        val a=grain(1,.5f,.5f,heat=.0001)
        val b=grain(2,.501f,.5f,heat=.0001,material=MatterMaterial.OXYGEN)
        assertFalse(sand.reactPair(a,b))
        val c=grain(3,.501f,.5f,.16f,.001,material=MatterMaterial.OXYGEN)
        assertTrue(sand.reactPair(a,c))
        assertEquals(MatterMaterial.STEAM,a.material)
        assertEquals(MatterMaterial.STEAM,c.material)
    }
    @Test fun remnantKeepsRealMassAndMomentum() {
        val sand=AstronomicalUniverse()
        repeat(24){i->sand.grains.add(grain(i+1,.5f+(i%6-3)*.001f,.5f+(i/6-2)*.001f,.1f,.0005,1))}
        val before=sand.totals()
        val remnant=sand.formRemnant(CelestialBody(1,2,2.4f,1f,.5f,.5f,0f,0f,stellarClass=StellarClass.STAR))!!
        assertEquals(CelestialNature.WHITE_DWARF,remnant.nature)
        assertEquals(1,sand.grains.count{it.owner==1})
        assertTrue(sand.grains.any{it.owner<0})
        val after=sand.totals()
        assertEquals(before.mass,after.mass,1e-6)
        assertEquals(before.momentumX,after.momentumX,1e-7)
        assertEquals(before.momentumY,after.momentumY,1e-7)
    }
    @Test fun randomStateRoundTrip() {
        val random=WorldRandom(87)
        repeat(21){random.nextInt()}
        val restored=WorldRandom(random.state)
        repeat(100){assertEquals(random.nextInt(),restored.nextInt())}
    }
}
