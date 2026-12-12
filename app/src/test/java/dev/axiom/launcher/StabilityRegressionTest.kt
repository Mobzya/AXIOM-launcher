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
    @Test fun exportedWorldRestoresCurrentStateAndPreservesPreviousWorld() {
        val dir = Files.createTempDirectory("axiom-portable-world").toFile()
        try {
            val sourceStore = ObservatoryStore(dir.resolve("source"))
            val targetStore = ObservatoryStore(dir.resolve("target"))
            val original = CosmicWorld(store = sourceStore)
            val target = CosmicWorld(store = targetStore)
            val previousId = target.worldId
            repeat(14) { original.step(1f / 60) }
            val content = java.io.ByteArrayOutputStream().also(original::exportWorld).toByteArray()
            val portable = ObservatoryCodec.read(content.inputStream())
            val beforeImport = targetStore.nextSequence()
            val old = targetStore.open()!!
            target.importWorld(portable)
            assertEquals(original.worldId, target.worldId)
            assertEquals(original.elapsed, target.elapsed, 0f)
            assertEquals(original.sand.totals().mass, target.sand.totals().mass, 0.0)
            assertEquals(previousId, targetStore.load(previousId).id)
            assertFalse(targetStore.save(old, beforeImport))
            val corrupted = content.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
            assertTrue(runCatching { ObservatoryCodec.read(corrupted.inputStream()) }.isFailure)
            assertEquals(portable.id, targetStore.open()!!.id)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun gasPressureAndFlowMapsUseMeasuredState() {
        val rock = SandGrain(1, .2f, .5f, 0f, 0f, .02f, .00001, MatterMaterial.ROCK)
        val gas = SandGrain(2, .8f, .5f, .1f, 0f, .01f, .00001, MatterMaterial.METHANE)
        val sampler = ScienceFields()
        for (mode in listOf(ScienceField.FLOW, ScienceField.GAS_PRESSURE)) {
            val result = sampler.sample(mode, listOf(rock, gas), emptyList(), emptyList(), SpaceBounds(), 1f)!!
            val rockPixel = (result.size / 2) * result.size + (.2 * result.size).toInt()
            val gasPixel = (result.size / 2) * result.size + (.8 * result.size).toInt()
            assertEquals(0, result.pixels[rockPixel] ushr 24)
            assertTrue(result.pixels[gasPixel] ushr 24 > 0)
        }
    }

    @Test fun occultationReducesStellarHeatingWithoutAddingEnergy() {
        val star = CelestialBody(1, 8, 8f, 1f, .22f, .5f, 0f, 0f, temperature = 6200f,
            stellarClass = StellarClass.STAR)
        val world = CelestialBody(2, 2, 1f, 1f, .78f, .5f, 0f, 0f, temperature = 90f)
        fun after(blockerY: Float): Double {
            val blocker = CelestialBody(3, 2, 3f, 1f, .5f, blockerY, 0f, 0f)
            val u = AstronomicalUniverse().apply { continuumPhysics = true; advancedMatter = true }
            u.seed(star, 60)
            u.seed(world, 60)
            u.seed(blocker, 60)
            val before = u.totals().internal
            u.exchangeStellarRadiation(listOf(star, world, blocker), 1f)
            assertEquals(before, u.totals().internal + u.radiatedHeat, 1e-9)
            return u.grains.filter { it.owner == world.id }.sumOf { it.heat }
        }
        assertTrue(after(.5f) < after(.65f))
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
