package dev.axiom.launcher

import java.nio.file.Files
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class CollisionAndStellarRegressionTest {
    private fun grain(id:Int,x:Float,y:Float,owner:Int,material:MatterMaterial=MatterMaterial.ROCK,
        mass:Float=.05f,vx:Float=0f,heat:Double=0.0)=SandGrain(id,x,y,vx,0f,mass,heat,material,owner)

    @Test fun internalAndOrphanContactsCannotLaunchBodyShock() {
        for(otherOwner in listOf(1,2,-1)) {
            val a=AstronomicalUniverse().apply{continuumPhysics=true;advancedMatter=true}
            a.grains.add(grain(1,.4965f,.5f,1,vx=.10f))
            a.grains.add(grain(2,.5035f,.5f,otherOwner,vx=-.10f))
            repeat(8){
                a.step(1f/60,0f)
                assertNull(a.lastImpact)
                assertNull(a.lastImpactBodies)
            }
            assertEquals(.10,a.totals().mass,1e-8)
            assertTrue(a.grains.all{it.heat>=0 && it.heat.isFinite()})
        }
    }

    @Test fun quietContactsLoseRelativeKineticEnergy() {
        val a=AstronomicalUniverse().apply{continuumPhysics=true}
        a.grains.add(grain(1,.49697f,.5f,1,vx=.004f))
        a.grains.add(grain(2,.50303f,.5f,1,vx=-.004f))
        val before=a.totals()
        a.step(1f/60,0f)
        val after=a.totals()
        assertTrue(after.kinetic<before.kinetic*.5)
        assertTrue(after.internal>0)
        assertEquals(before.kinetic+before.internal,after.kinetic+after.internal,1e-9)
    }

    @Test fun expandingCompressedPacketsUseTheirOwnThermalEnergy() {
        val a = AstronomicalUniverse().apply { continuumPhysics = true }
        a.grains.add(grain(1, .499f, .5f, 1, heat = .00002))
        a.grains.add(grain(2, .501f, .5f, 1, heat = .00001))
        val before = a.totals()
        a.step(1f / 60, 0f)
        val after = a.totals()
        assertTrue(after.kinetic > before.kinetic)
        assertTrue(after.internal < before.internal)
        assertEquals(before.kinetic + before.internal, after.kinetic + after.internal, 1e-10)
        assertEquals(before.momentumX, after.momentumX, 1e-9)
    }

    @Test fun gasPressureReachesBeyondTheMechanicalContactGrid() {
        val a = AstronomicalUniverse().apply { continuumPhysics = true }
        a.grains.add(grain(1, .49725f, .5f, 1, MatterMaterial.HELIUM, heat = .00002))
        a.grains.add(grain(5, .50275f, .5f, 2))
        val before = a.totals()
        a.step(1f / 60, 0f)
        val after = a.totals()
        assertTrue(a.grains[0].vx < 0 && a.grains[1].vx > 0)
        assertEquals(before.kinetic + before.internal, after.kinetic + after.internal, 1e-10)
        assertEquals(before.momentumX, after.momentumX, 1e-9)
    }

    @Test fun thermalFrontCannotExceedImpactEnergyBudget() {
        val a=AstronomicalUniverse()
        a.grains.add(grain(1,.5f,.5f,1,heat=.4))
        val before=a.totals().internal
        val front=a.emitThermalFront(.5f,.5f,.000003)!!
        assertEquals(.000003,front.energy,1e-12)
        assertEquals(before,a.totals().internal+front.energy,1e-12)
    }

    @Test fun hotSteamCloudIsNotAStarOrCompactRemnant() {
        val dir=Files.createTempDirectory("axiom-steam").toFile()
        try {
            val store=ObservatoryStore(dir)
            val world=CosmicWorld(store=store)
            val snapshot=store.open()!!
            val sand=AstronomicalUniverse().apply{continuumPhysics=true;advancedMatter=true}
            repeat(40){i->
                val angle=i*2.399963;val radius=.022*sqrt((i+.5)/40)
                sand.grains.add(grain(sand.nextGrainId(),(.5+radius*cos(angle)).toFloat(),(.5+radius*sin(angle)).toFloat(),
                    1,MatterMaterial.STEAM,.1f,heat=.0004))
            }
            val body=CelestialBody(1,2,4f,1f,.5f,.5f,0f,0f,temperature=4000f,stellarClass=StellarClass.STAR)
            world.importWorld(snapshot.copy(elapsed=2f,nextCausal=1f,nextBody=2,particles=sand.snapshot(),
                bodies=listOf(body),stellarFuel=emptyMap()))
            world.causalEvolution()
            assertEquals(40,world.sand.grains.size)
            assertEquals(CelestialNature.ORDINARY,world.bodies.single().nature)
            assertEquals(StellarClass.CLOUD,world.bodies.single().stellarClass)
            assertEquals(4.0,world.sand.totals().mass,1e-6)
        }finally{dir.deleteRecursively()}
    }

    @Test fun ordinaryOrphanDoesNotBecomeASeparateBody() {
        val a=AstronomicalUniverse().apply{continuumPhysics=true}
        a.grains.add(grain(1,.5f,.5f,1))
        repeat(24){a.step(1f/60,0f)}
        val body=CelestialBody(1,2,.05f,1f,.5f,.5f,0f,0f)
        assertTrue(a.updateFormation(listOf(body),10){2}.isEmpty())
        assertEquals(-1,a.grains.single().owner)
        assertEquals(.05,a.totals().mass,1e-8)
    }
}
