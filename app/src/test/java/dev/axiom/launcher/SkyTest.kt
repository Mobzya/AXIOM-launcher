package dev.axiom.launcher

import org.junit.Test
import org.junit.Assert.*
import kotlin.math.*

class SkyTest {
    @Test fun leaseSurvivesWriter() {
        val w = genesis(17,20)
        val frames = SkyFrames()
        frames.pack(w,1)
        frames.read { _,b ->
            val copy = b.values.copyOf()
            repeat(10) {
                w.packets[0].x += 1
                w.tick++
                frames.pack(w,2+w.tick)
            }
            assertArrayEquals(copy,b.values,0f)
        }
    }

    @Test fun fieldOriginAndOpenBoundary() {
        val w = LivingWorld(5,mutableListOf(rock(1,0.0)))
        val field = SkyField()
        Dynamics(w)
        field.update(w,Viewport(0f,0f,1f,2),1)
        field.read { _,_,pixels -> assertNotEquals(0,pixels[96*128+64]) }
        field.update(w,Viewport(-5f,0f,1f,2),2)
        field.read { _,_,pixels -> assertTrue(pixels.all { it==0 }) }
        field.update(w,Viewport(0f,0f,1f,3),3)
        field.read { _,_,pixels -> assertNotEquals(pixels[0],pixels[96*128+64]) }
    }

    @Test fun hysteresisAndFlyby() {
        val group = MutableList(12) { rock(it+1,.005*it) }
        val w = LivingWorld(7,group)
        val grid = Neighbors(group)
        repeat(2) { grid.detect(w) }
        assertTrue(group.all { it.owner==0 })
        grid.detect(w)
        assertTrue(group.all { it.owner==1 })
        val copy = Checkpoint.decode(Checkpoint.encode(w),true)
        assertEquals(w.history,copy.history)
        for (i in group.indices) group[i].vx=i*.3
        repeat(3) { grid.detect(w) }
        assertTrue(group.all { it.owner==0 })
        assertEquals(2,w.history.size)
    }
}
