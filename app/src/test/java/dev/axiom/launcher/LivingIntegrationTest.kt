package dev.axiom.launcher

import org.junit.Assert.*
import org.junit.Test

class LivingIntegrationTest {
    private fun habitable(): LivingWorld {
        val w=LivingWorld(123L,mutableListOf(
            Packet(1,-.002,0.0,0.0,0.0,.12,.12*.000292,MatterMaterial.ROCK,owner=1),
            Packet(2,.002,0.0,0.0,0.0,.12,.12*.000292,MatterMaterial.ROCK,owner=1)))
        w.nextBody=2
        w.packets.forEach { it.properties() }
        return w
    }
    @Test fun lifeReadsActualBoundMatterAndRoundTrips() {
        val w=habitable()
        val bodies=w.civilizationBodies()
        assertEquals(1,bodies.size)
        assertEquals(.24,bodies.single().mass.toDouble(),1e-6)
        assertTrue(w.civilization.seed(bodies.single(),bodies))
        val snapshot=Checkpoint.encode(w)
        val restored=Checkpoint.decode(snapshot)
        assertEquals(w.civilization.reading.colonies,restored.civilization.reading.colonies)
        assertEquals(w.civilization.reading.history,restored.civilization.reading.history)
        assertArrayEquals(snapshot,Checkpoint.encode(restored))
        restored.packets.forEach { it.properties() }
        restored.tick=6
        restored.advanceLife()
        assertEquals(1,restored.civilization.reading.colonies.size)
        assertEquals(.24,restored.packets.sumOf { it.mass },1e-12)
    }
    @Test fun vanishedWorldCausesExtinctionAndDisabledLifeFreezes() {
        val w=habitable()
        val bodies=w.civilizationBodies()
        assertTrue(w.civilization.seed(bodies.single(),bodies))
        w.packets.forEach { it.owner=0 }
        w.tick=6; w.lifeEnabled=false; w.advanceLife()
        assertEquals(1,w.civilization.reading.colonies.size)
        w.lifeEnabled=true; w.tick=12; w.advanceLife()
        assertEquals(0,w.civilization.reading.colonies.size)
        assertEquals(1,w.civilization.reading.extinct)
        assertEquals(.24,w.packets.sumOf { it.mass },1e-12)
    }
    @Test fun replayUsesSameLifeRandomSubstream() {
        val w=habitable()
        val b=w.civilizationBodies()
        assertTrue(w.civilization.seed(b.single(),b))
        val restored=Checkpoint.decode(Checkpoint.encode(w))
        restored.packets.forEach { it.properties() }
        for(t in 6L..120L step 6) {
            w.tick=t; restored.tick=t
            w.advanceLife(); restored.advanceLife()
        }
        assertArrayEquals(Checkpoint.encode(w),Checkpoint.encode(restored))
    }
}
