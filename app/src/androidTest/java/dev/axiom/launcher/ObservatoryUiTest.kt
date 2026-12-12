package dev.axiom.launcher

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ObservatoryUiTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private val device get()=UiDevice.getInstance(instrumentation)
    private val store get()=ObservatoryStore(java.io.File(instrumentation.targetContext.filesDir,"observatory-worlds"))
    private fun visible(text:String)=device.wait(Until.hasObject(By.text(text)),20_000)
    private fun click(text:String) {
        device.wait(Until.hasObject(By.text(text)),2500)
        for(i in 0..3) {
            val node=device.findObject(By.text(text)) ?: device.findObject(By.desc(text))
            if(node!=null){node.click();return}
            if(i<3) {
                device.swipe(device.displayWidth/2,device.displayHeight*4/5,device.displayWidth/2,device.displayHeight*2/5,22)
                android.os.SystemClock.sleep(350)
            }
        }
        snapshot("missing-control")
        assertTrue("Missing UI: $text",false)
    }
    private fun snapshot(name:String) {
        val dir="/sdcard/Download/axiom-ui"
        device.executeShellCommand("mkdir -p $dir")
        device.executeShellCommand("screencap -p $dir/$name.png")
    }
    @Test fun liveHomeAndArchiveAndScience() {
        device.setOrientationNatural()
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue(visible("Космос"))
            assertTrue(device.wait(Until.hasObject(By.descStartsWith("Время ")),10000))
            snapshot("01-home")
            click("Космос")
            assertTrue(visible("Живая вселенная"))
            click("Сохранить мир")
            android.os.SystemClock.sleep(1200)
            val a=store.open()!!
            android.os.SystemClock.sleep(6000)
            click("Сохранить мир")
            android.os.SystemClock.sleep(1500)
            val b=store.open()!!
            assertEquals(a.id,b.id)
            assertTrue("Physics stopped: ${a.elapsed} -> ${b.elapsed}",b.elapsed>a.elapsed+1)
            assertTrue(visible("Новая вселенная"))
            click("Новая вселенная")
            click("Создать")
            android.os.SystemClock.sleep(1800)
            val c=store.open()!!
            assertNotEquals(a.id,c.id)
            assertNotNull(store.load(a.id))
            snapshot("02-new-world")
            click("Жизнь")
            snapshot("03-life")
            click("Наука")
            snapshot("04-science")
            click("Объекты")
            snapshot("05-objects")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue(visible("Космос"))
            assertNotNull(store.open())
            snapshot("06-reopened")
        }
    }
    @Test fun compactLandscapeKeepsLauncherNavigationUsable() {
        device.setOrientationLeft()
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTrue(visible("Приложения"));assertTrue(visible("Космос"))
                snapshot("07-landscape")
            }
        } finally {device.setOrientationNatural()}
    }
    @Test fun collisionFieldUsesTheActualRenderedClockInk() {
        val raster=rasterClock("08:08",108f,-4f)
        val w=raster.bitmap.width;val h=raster.bitmap.height
        val field=GlyphDistanceField.fromAlpha(w,h,raster.alpha)
        var solid=0;var empty=0
        for(y in 0 until h step 2)for(x in 0 until w step 2) {
            val alpha=raster.alpha[y*w+x].toInt() and 255
            if(alpha>=128){assertTrue(field.distance(x.toFloat(),y.toFloat())<0);solid++}
            if(alpha==0){assertTrue(field.distance(x.toFloat(),y.toFloat())>0);empty++}
        }
        assertTrue(solid>50);assertTrue(empty>solid)
    }
}
