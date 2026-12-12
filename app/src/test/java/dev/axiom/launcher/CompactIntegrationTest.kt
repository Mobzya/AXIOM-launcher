package dev.axiom.launcher

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class CompactIntegrationTest {
    @Test fun collapsePreservesMassCompositionEnergyAndSpin() {
        val w=LivingWorld(12,mutableListOf(
            Packet(1,-.002,0.0,0.0,.03,.7,.001,MatterMaterial.HYDROGEN,owner=1,fused=.2),
            Packet(2,.002,0.0,0.0,-.02,.9,.002,MatterMaterial.IRON,owner=1)))
        w.nextBody=2
        val before=w.mechanicalEnergy(Gravity(w.packets).evaluate(w.gravity))+w.emitted
        val spin=w.angularMomentum()
        val momentum=w.packets.sumOf { it.mass*it.vy }
        val core=w.coalesce(w.packets.toList(),CelestialNature.NEUTRON_STAR,Gravity(w.packets).evaluate(w.gravity))
        assertEquals(1,w.packets.size)
        assertEquals(1.6,core.mass,1e-12)
        assertEquals(momentum,core.mass*core.vy,1e-14)
        assertEquals(spin,w.angularMomentum(),1e-14)
        assertEquals(before,w.mechanicalEnergy(Gravity(w.packets).evaluate(w.gravity))+w.emitted,1e-14)
        assertEquals(.5,core.compositionMass()[MatterMaterial.HYDROGEN.ordinal],1e-12)
        assertEquals(.2,core.compositionMass()[MatterMaterial.HELIUM.ordinal],1e-12)
        assertEquals(.9,core.compositionMass()[MatterMaterial.IRON.ordinal],1e-12)
        val data=Checkpoint.encode(w)
        val restored=Checkpoint.decode(data)
        assertEquals(CelestialNature.NEUTRON_STAR,restored.packets.single().compact)
        assertArrayEquals(data,Checkpoint.encode(restored))
        val solver=Dynamics(restored)
        repeat(60) { solver.step() }
        assertEquals(1,restored.packets.single().owner)
    }
    @Test fun accretionRetainsCoreIdAndRebuildsSolver() {
        val mixture=DoubleArray(MatterMaterial.entries.size).also { it[MatterMaterial.IRON.ordinal]=3.0 }
        val core=Packet(1,0.0,0.0,0.0,0.0,3.0,.002,MatterMaterial.IRON,
            owner=1,streak=3,compact=CelestialNature.BLACK_HOLE,mixture=mixture)
        val w=LivingWorld(7,mutableListOf(core,rock(2,.003,m=.1)))
        w.nextBody=2
        val solver=Dynamics(w)
        val initial=w.mechanicalEnergy(solver.gravity.potential)+w.emitted
        solver.step()
        assertEquals(1,w.packets.size)
        assertEquals(1,w.packets.single().id)
        assertEquals(3.1,w.packets.single().mass,1e-12)
        assertEquals(initial,w.mechanicalEnergy(solver.gravity.potential)+w.emitted,1e-6)
        repeat(30) { solver.step() }
        assertTrue(w.packets.single().x.isFinite())
        assertArrayEquals(Checkpoint.encode(w),Checkpoint.encode(Checkpoint.decode(Checkpoint.encode(w))))
    }
    @Test fun finiteFuelSuppliesHeatWithoutCreatingMass() {
        val p=Packet(1,0.0,0.0,0.0,0.0,.2,.002,MatterMaterial.HYDROGEN)
        val w=LivingWorld(1,mutableListOf(p))
        p.density=500.0
        p.properties()
        val before=w.mechanicalEnergy(0.0)
        repeat(100) { w.fuse() }
        assertTrue(p.fused>0 && p.fused<=p.mass)
        assertEquals(.2,p.compositionMass().sum(),1e-14)
        assertEquals(before,w.mechanicalEnergy(0.0),1e-14)
    }
}
