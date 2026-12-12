package dev.axiom.launcher

import org.junit.Assert.*
import org.junit.Test

class RadiationIntegrationTest {
    @Test fun outgoingFrontReturnsOnlyPreviouslyEmittedEnergy() {
        val w=LivingWorld(7,mutableListOf(
            Packet(1,0.0,0.0,0.0,0.0,.2,.002,MatterMaterial.HYDROGEN,owner=1),
            Packet(2,.012,0.0,0.0,0.0,.1,.00003,MatterMaterial.ROCK,owner=2)))
        w.nextBody=3
        w.packets.forEach { it.properties() }
        val source=w.packets[0]
        val target=w.packets[1]
        val energy=1e-4
        source.heat-=energy
        w.emitted+=energy
        w.radiation.emitted(source,energy)
        val before=w.emitted+w.packets.sumOf { it.heat }
        val previous=target.heat
        w.tick=30
        w.radiation.step(w)
        assertTrue(target.heat>previous)
        assertTrue(w.emitted<energy)
        assertEquals(before,w.emitted+w.packets.sumOf { it.heat },1e-14)
        val bytes=Checkpoint.encode(w)
        assertArrayEquals(bytes,Checkpoint.encode(Checkpoint.decode(bytes)))
    }
    @Test fun scienceStateSurvivesCheckpoint() {
        val w=genesis(42,16)
        w.quantum.resetSuperposition()
        w.quantum.step(.2f)
        w.quantum.reseed(22)
        w.quantum.measure()
        val g=GravityLearner.Snapshot(2.0,2.1,.2,.7,36)
        w.gravityLearner.restore(g)
        val bytes=Checkpoint.encode(w)
        val restored=Checkpoint.decode(bytes)
        assertEquals(w.quantum.snapshot(),restored.quantum.snapshot())
        assertEquals(g,restored.gravityLearner.snapshot())
        assertArrayEquals(bytes,Checkpoint.encode(restored))
    }
}
