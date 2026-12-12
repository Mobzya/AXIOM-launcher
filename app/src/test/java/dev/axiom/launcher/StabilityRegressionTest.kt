package dev.axiom.launcher

import kotlin.math.*
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class StabilityRegressionTest {
    @Test fun gravityDoesNotDependOnWorldGridAlignment() {
        fun cloud(offset:Float):AstronomicalUniverse {
            val a=AstronomicalUniverse().apply{continuumPhysics=true;advancedMatter=true}
            for(i in 0 until 60){
                val angle=i*2.399963;val radius=.022*sqrt((i+.5)/60)
                a.grains.add(SandGrain(i+1,(.4+offset+radius*cos(angle)).toFloat(),(.5+radius*sin(angle)).toFloat(),
                    0f,0f,.01f,.000002,MatterMaterial.ROCK,1))
            }
            return a
        }
        val a=cloud(0f);val b=cloud(.137f)
        repeat(5){a.step(1f/60,1f);b.step(1f/60,1f)}
        for(i in a.grains.indices){
            assertEquals(a.grains[i].vx,b.grains[i].vx,2e-4f)
            assertEquals(a.grains[i].vy,b.grains[i].vy,2e-4f)
        }
        assertEquals(0.0,a.totals().momentumX,1e-6)
        assertEquals(0.0,a.totals().momentumY,1e-6)
    }
    @Test fun wallAndOpenBoundaryAreDifferentAndRewindIsDisabled() {
        val dir=Files.createTempDirectory("axiom-stability").toFile()
        try {
            val w=CosmicWorld(store=ObservatoryStore(dir))
            w.updateViewport(1000f,1000f)
            w.updateWalls(true);assertTrue(w.wallsEnabled)
            w.sand.clear()
            w.sand.grains.add(SandGrain(w.sand.nextGrainId(),.985f,.5f,.5f,0f,.01f,.000002,MatterMaterial.ROCK))
            repeat(8){w.step(1f/60)}
            assertEquals(1,w.sand.grains.size)
            assertTrue(w.sand.grains.single().vx<0)
            w.updateWalls(false);assertFalse(w.wallsEnabled)
            val particle=w.sand.grains.single();particle.x=.99f;particle.vx=.5f
            repeat(12){w.step(1f/60)}
            assertTrue(w.sand.grains.isEmpty())
            assertFalse(w.rewind(3))
        }finally{dir.deleteRecursively()}
    }
    @Test fun hourlyAppearanceDoesNotResetWorld() {
        val dir=Files.createTempDirectory("axiom-appearance").toFile()
        try {
            val w=CosmicWorld(store=ObservatoryStore(dir))
            val id=w.worldId;val mass=w.sand.totals().mass
            w.configureCosmos(hourly=true,pool=setOf(CosmicPreset.DEEP_SPACE,CosmicPreset.BLUE_NEBULA))
            w.checkSceneHour(0);val first=w.appearancePreset
            assertTrue(w.checkSceneHour(1));assertNotEquals(first,w.appearancePreset)
            assertEquals(id,w.worldId);assertEquals(mass,w.sand.totals().mass,0.0)
        }finally{dir.deleteRecursively()}
    }
    @Test fun oldAutosaveCannotOverwriteNewWorld() {
        val dir=Files.createTempDirectory("axiom-save-order").toFile()
        try {
            val store=ObservatoryStore(dir);val w=CosmicWorld(store=store)
            val old=store.open()!!;val order=store.nextSequence()
            w.reset();val current=store.open()!!
            assertNotEquals(old.id,current.id)
            assertFalse(store.save(old,order))
            assertEquals(current.id,store.open()!!.id)
        }finally{dir.deleteRecursively()}
    }
    @Test fun boundedRuntimeAndFiniteState() {
        for(requested in listOf(120,700)){
            val a=AstronomicalUniverse().apply{continuumPhysics=true;advancedMatter=true;updateMode(MatterMode.DETAILED)}
            repeat(6){i->
                val angle=i*PI/3
                a.seed(CelestialBody(i+1,2,1.2f,1f,(.5+.25*cos(angle)).toFloat(),(.5+.25*sin(angle)).toFloat(),
                    0f,0f,temperature=300f,material=MatterMaterial.ROCK),requested)
            }
            repeat(10){a.step(1f/60,1f)}
            val ms=DoubleArray(40){val t=System.nanoTime();a.step(1f/60,1f);(System.nanoTime()-t)/1e6}.sorted()
            println("CONTINUUM_STABILITY particles=${a.grains.size} median_ms=${ms[20]} p95_ms=${ms[37]} p99_ms=${ms[39]} gravity_ms=${a.lastGravityMs} contacts_ms=${a.lastContactMs}")
            assertTrue(a.grains.all{it.x.isFinite()&&it.y.isFinite()&&it.vx.isFinite()&&it.vy.isFinite()&&it.heat.isFinite()})
            assertTrue(a.grains.all{hypot(it.vx,it.vy)<3f})
        }
    }
}
