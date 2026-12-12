package dev.axiom.launcher

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class ThermalTest {
    @Test fun conductionAndLatentHeat() {
        val a = rock(1,.0)
        val b = rock(2,.0).apply { heat *= 3 }
        val sum = a.heat+b.heat
        a.properties()
        b.properties()
        conduct(a,b,.1)
        assertTrue(a.heat>1e-6 && a.heat<b.heat)
        assertEquals(sum,a.heat+b.heat,1e-17)
        val ice = a.copy(species=MatterMaterial.WATER)
        for (t in listOf(168,195,211)) {
            ice.heat = ice.mass*.000002*t
            ice.properties()
            assertEquals(160.0,ice.temperature,1e-10)
        }
        ice.heat *= 4
        ice.properties()
        assertEquals(2,ice.phase)
    }

    @Test fun limitingOxygen() {
        val h = rock(1,.0).copy(species=MatterMaterial.HYDROGEN)
        val o = rock(2,.0).copy(species=MatterMaterial.OXYGEN)
        h.temperature = 1000.0
        val before = h.heat+o.heat
        react(h,o,1.0)
        assertEquals(o.mass,o.water,1e-14)
        assertEquals(o.water/8,h.water,1e-14)
        assertEquals(before+.001*(h.water+o.water),h.heat+o.heat,1e-14)
    }

    @Test fun contact() {
        val a = rock(1,-.01,1.0)
        val b = rock(2,.01,-1.0)
        val w = LivingWorld(0,mutableListOf(a,b)).apply { gravity = .0 }
        val before = a.mass+a.heat+b.heat
        Dynamics(w).step()
        assertTrue(a.x<b.x && a.vx<0 && b.vx>0)
        assertEquals(.0,a.vx+b.vx,1e-12)
        assertEquals(before,a.mass*a.vx*a.vx+a.heat+b.heat+w.emitted,1e-12)
    }

    @Test fun gasPressure() {
        val a = rock(1,-.006).copy(species=MatterMaterial.HYDROGEN)
        val b = a.copy(id=2,x=.006)
        val w = LivingWorld(0,mutableListOf(a,b)).apply { gravity = .0 }
        Dynamics(w).step()
        assertTrue(a.vx<0 && b.vx>0 && a.density>0)
    }
}
