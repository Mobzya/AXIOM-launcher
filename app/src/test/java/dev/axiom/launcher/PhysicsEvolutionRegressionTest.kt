package dev.axiom.launcher

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class PhysicsEvolutionRegressionTest {
    private fun grain(i:Int,x:Float,y:Float,m:Float=.02f,owner:Int=-1)=
        SandGrain(i,x,y,0f,0f,m,0.0,MatterMaterial.ROCK,owner)

    @Test fun freeGravityUsesLocalMassAndPreservesNetForceAndTorque(){
        val p=listOf(grain(1,.2f,.4f),grain(2,.21f,.4f,.1f),grain(3,.8f,.6f))
        val x=DoubleArray(3);val y=DoubleArray(3)
        val g=FreeMatterGravity()
        assertTrue(g.evaluate(p,OrbitMechanics.G,x,y)<0)
        assertTrue(x[0]>0 && x[1]<0)
        assertEquals(0.0,p.indices.sumOf{p[it].mass*x[it]},1e-12)
        assertEquals(0.0,p.indices.sumOf{p[it].mass*y[it]},1e-12)
        assertEquals(0.0,p.indices.sumOf{p[it].mass*(p[it].x*y[it]-p[it].y*x[it])},1e-12)
    }
    @Test fun distantClumpsDoNotAttractTowardArtificialSharedCenter(){
        val p=listOf(grain(1,.2f,.4f),grain(2,.21f,.4f),grain(3,.78f,.6f),grain(4,.79f,.6f))
        val x=DoubleArray(4);val y=DoubleArray(4)
        FreeMatterGravity().evaluate(p,OrbitMechanics.G,x,y)
        assertTrue(x[0]>0 && x[1]<0 && x[2]>0 && x[3]<0)
    }
    @Test fun treeApproximationStaysFiniteWithCoincidentAndDistributedPackets(){
        val p=List(1000){i->grain(i+1,if(i<400).5f else .1f+.8f*((i*73%997)/997f),.1f+.8f*((i*137%997)/997f),.001f)}
        val x=DoubleArray(p.size);val y=DoubleArray(p.size)
        val e=FreeMatterGravity().evaluate(p,OrbitMechanics.G,x,y)
        assertTrue(e.isFinite() && x.all{it.isFinite()} && y.all{it.isFinite()})
        assertEquals(0.0,p.indices.sumOf{p[it].mass*x[it]},1e-10)
    }
    @Test fun overlappingColdContactDoesNotInventKineticEnergy(){
        val sand=AstronomicalUniverse().apply{continuumPhysics=true;advancedMatter=true}
        sand.grains.add(grain(1,.5f,.5f,owner=1))
        sand.grains.add(grain(2,.501f,.5f,owner=1))
        sand.step(1f/60,0f)
        assertEquals(0.0,sand.totals().kinetic,1e-12)
        assertEquals(0.0,sand.totals().internal,1e-12)
        assertTrue(sand.grains[1].x-sand.grains[0].x>.001f)
    }
    @Test fun mixedWaterChangesPhaseWithoutChangingSpeciesOrEnergy(){
        val p=grain(1,.5f,.5f).apply{material=MatterMaterial.WATER;mixture=MixtureChemistry.pure(this);heat=mass*.001}
        val energy:(MatterMaterial)->Double={when(it){MatterMaterial.STEAM->.0001;MatterMaterial.ICE->-.0001;else->0.0}}
        val before=p.heat+MixtureChemistry.chemical(p,energy)!!
        assertTrue(MixtureChemistry.equilibrate(p,energy))
        assertEquals(1.0,MixtureChemistry.waterFraction(p),1e-12)
        assertEquals(1.0,p.mixture!!.sum(),1e-12)
        assertEquals(before,p.heat+MixtureChemistry.chemical(p,energy)!!,1e-12)
    }
}
