package dev.axiom.launcher

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ObservatoryContinuumTest {
    @Test fun openBoundaryRetainsOnlyVisibleMatter() {
        val sand=AstronomicalUniverse()
        sand.grains.add(SandGrain(sand.nextGrainId(),.5f,.5f,0f,0f,.1f,.0002,MatterMaterial.ROCK))
        sand.grains.add(SandGrain(sand.nextGrainId(),1.1f,.5f,1f,0f,.2f,.0003,MatterMaterial.ROCK))
        val before=sand.totals()
        val escaped=sand.escape(SpaceBounds(0f,0f,1f,1f))
        assertEquals(1,sand.grains.size)
        assertEquals(before.mass,sand.totals().mass+escaped.first,1e-10)
        assertEquals(before.internal,sand.totals().internal+escaped.second,1e-12)
    }
    @Test fun shortTimingBacklogIsRecoveredButDoesNotCarryAcrossPause() {
        val root = Files.createTempDirectory("axiom-clock-budget").toFile()
        try {
            val world = CosmicWorld(store = ObservatoryStore(root))
            world.step(.1f, maxSubsteps = 1)
            assertEquals(1f / 60, world.elapsed, 1e-6f)
            repeat(5) { world.step(.000001f, maxSubsteps = 1) }
            assertEquals(.1f, world.elapsed, 1e-6f)

            world.step(.1f, maxSubsteps = 1)
            world.updateTimeScale(0f)
            val pausedAt = world.elapsed
            world.step(.1f)
            world.updateTimeScale(1f)
            world.step(.001f)
            assertEquals(pausedAt, world.elapsed, 1e-6f)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun savedWorldSurvivesRestartAndNeverChangesWithDetailOrPreset() {
        val root=Files.createTempDirectory("axiom-observatory").toFile()
        try {
            val store=ObservatoryStore(root)
            val world=CosmicWorld(store=store)
            val id=world.worldId
            world.updateViewport(1080f,1920f)
            assertFalse(world.automaticEvents)
            world.updateTimeScale(1f)
            repeat(360){world.step(1f/60f)}
            assertTrue(world.elapsed>5.5f)
            val count=world.sand.grains.size
            assertTrue(count>0)
            world.updateMatterMode(MatterMode.DETAILED)
            world.loadPreset(CosmicPreset.SOLAR_SYSTEM)
            assertEquals(id,world.worldId)
            assertEquals(count,world.sand.grains.size)
            assertTrue(world.saveWorld())
            val s=store.open()!!
            assertArrayEquals(ObservatoryCodec.encode(s),ObservatoryCodec.encode(ObservatoryCodec.decode(ObservatoryCodec.encode(s))))
            val reopened=CosmicWorld(store=store)
            assertEquals(id,reopened.worldId)
            assertEquals(world.elapsed,reopened.elapsed,1e-6f)
            assertEquals(world.sand.grains.size,reopened.sand.grains.size)
            reopened.branchWorld()
            val branch=reopened.worldId
            assertNotEquals(id,branch)
            assertEquals(world.elapsed,reopened.elapsed,1e-6f)
            assertTrue(reopened.archiveIds.contains(id))
            reopened.reset()
            assertNotEquals(branch,reopened.worldId)
            assertTrue(reopened.archiveIds.contains(id))
            reopened.restoreArchive(id)
            assertEquals(id,reopened.worldId)
            assertEquals(world.elapsed,reopened.elapsed,1e-6f)
            assertEquals(count,reopened.sand.grains.size)
        } finally {root.deleteRecursively()}
    }
}
