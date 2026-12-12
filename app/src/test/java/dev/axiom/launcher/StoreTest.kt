package dev.axiom.launcher

import org.junit.Test
import org.junit.Assert.*
import java.io.File
import java.nio.file.Files

class StoreTest {
    @Test fun schedule() {
        for (rate in listOf(30,60,90,120)) for (speed in listOf(.0,.25,.5,1.0,2.0,4.0)) {
            val clock = SimulationClock()
            var ticks = 0
            repeat(rate) { clock.advance(1.0/rate,speed,10) { ticks++ } }
            assertEquals((60*speed).toInt(),ticks)
        }
        val clock = SimulationClock()
        assertEquals(2,clock.advance(86400.0,1.0,2) {})
        assertTrue(clock.dropped>86399)
        assertEquals(0,clock.advance(3.0,0.0,5) {})
    }

    @Test fun creation() {
        val w = genesis(3)
        assertEquals(w.packets,genesis(3).packets)
        assertEquals(.0,w.packets.sumOf { it.vx*it.mass },1e-14)
        val data = Checkpoint.encode(w)
        assertArrayEquals(data,Checkpoint.encode(Checkpoint.decode(data)))
        assertNotEquals(w.id,Checkpoint.decode(data,true).id)
        data[52]++
        assertTrue(runCatching { Checkpoint.decode(data) }.isFailure)
    }

    @Test fun transaction() {
        val dir = Files.createTempDirectory("axiom").toFile()
        try {
            val store = WorldStore(dir)
            val a = store.open()
            a.tick = 20
            val b = store.switch(a,genesis(44))
            assertEquals(listOf(a.id),store.archives())
            assertEquals(b.id,store.open().id)
            val restored = store.switch(b,store.load(a.id))
            assertEquals(20L,restored.tick)
            assertEquals(listOf(b.id),store.archives())
            restored.tick = 40
            store.save(restored)
            File(dir,a.id+".ax").writeText("broken")
            assertEquals(20L,store.open().tick)
            File(dir,"active.tmp").mkdir()
            assertTrue(runCatching { store.switch(restored,b) }.isFailure)
            assertEquals(a.id,store.open().id)
        } finally { dir.deleteRecursively() }
    }
}
