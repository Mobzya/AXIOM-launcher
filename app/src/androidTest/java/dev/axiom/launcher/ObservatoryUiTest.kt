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
            val measurementStart = android.os.SystemClock.elapsedRealtime()
            android.os.SystemClock.sleep(1200)
            val a=store.open()!!
            android.os.SystemClock.sleep(6000)
            click("Сохранить мир")
            android.os.SystemClock.sleep(1500)
            val b=store.open()!!
            assertEquals(a.id,b.id)
            assertTrue("Physics stopped: ${a.elapsed} -> ${b.elapsed}",b.elapsed>a.elapsed+1)
            android.os.SystemClock.sleep(10_000)
            click("Сохранить мир")
            val measurementEnd = android.os.SystemClock.elapsedRealtime()
            android.os.SystemClock.sleep(1500)
            val later = store.open()!!
            val wallSeconds = (measurementEnd - measurementStart) / 1000.0
            val simSeconds = later.elapsed - a.elapsed
            android.util.Log.i("AXIOM_UI", "simulationSeconds=$simSeconds wallSeconds=$wallSeconds " +
                "ratio=${simSeconds / wallSeconds} seed=${a.seed} grains=${a.particles.heat.size}->${later.particles.heat.size}")
            assertEquals(a.id, later.id)
            assertTrue("Simulation stopped during extended observation", later.elapsed > b.elapsed + 1)
            click("Пауза")
            assertTrue(visible("На паузе"))
            click("Сохранить мир")
            android.os.SystemClock.sleep(1200)
            val pause = store.open()!!
            assertEquals(0f, pause.speed, 0f)
            click("Сохранить мир")
            android.os.SystemClock.sleep(1200)
            assertEquals(pause.elapsed, store.open()!!.elapsed, 0f)
            click("1×")
            click("Сохранить мир")
            android.os.SystemClock.sleep(1200)
            assertEquals(1f, store.open()!!.speed, 0f)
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
    @Test fun searchCalculatorTerminalAtlasAndAppearanceAreUsable() {
        device.setOrientationNatural()
        val prefs = instrumentation.targetContext.getSharedPreferences("axiom_prefs", android.content.Context.MODE_PRIVATE)
        val oldTheme = prefs.getString("theme_mode", null)
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTrue(visible("Космос"))
                click("Найти приложение или вычислить…")
                val query = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10_000)
                assertNotNull(query)
                query!!.setText("=21*2")
                assertTrue(device.wait(Until.hasObject(By.textStartsWith("= 42")), 10_000))
                click("×")

                click("Приложения")
                assertTrue(visible("AXIOM / FLUID INDEX"))
                click("×")

                click("Консоль")
                assertTrue(visible("AXIOM / TERMINAL"))
                val command = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10_000)
                assertNotNull(command)
                command!!.setText("depth 0.5")
                click("↵")
                assertTrue(visible("Перспектива фиксирована"))
                click("×")

                click("Настройки AXIOM")
                assertTrue(visible("AXIOM / НАСТРОЙКИ"))
                click("Дневная")
                device.waitForIdle(1_000)
                assertEquals("LIGHT", prefs.getString("theme_mode", null))
                snapshot("09-settings")
                click("×")
                assertTrue(visible("Космос"))
            }
        } finally {
            prefs.edit().putString("theme_mode", oldTheme).commit()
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
    @Test fun densePlanetAndOrbitingRingInBothThemes() {
        val prefs = instrumentation.targetContext.getSharedPreferences("axiom_prefs", android.content.Context.MODE_PRIVATE)
        val oldTheme = prefs.getString("theme_mode", null)
        val disk = store
        val previous = disk.open() ?: run {
            CosmicWorld(store = disk)
            checkNotNull(disk.open())
        }
        try {
            val planet = CelestialBody(101, 2, 6f, 1f, .29f, .60f, 0f, 0f, temperature = 220f)
            val host = CelestialBody(102, 2, 4f, 1f, .69f, .60f, 0f, 0f,
                temperature = 170f, material = MatterMaterial.ICE)
            val universe = AstronomicalUniverse().apply { continuumPhysics = true; advancedMatter = true }
            universe.seed(planet, 520)
            universe.seed(host, 200)
            universe.seedOrbitalDisk(host.x, host.y, host.mass, 128, .086f, .128f, rocky = true, totalMass = .22f)
            repeat(480) { universe.step(1f / 60, 1f) }
            val fixture = previous.copy(
                id = java.util.UUID.randomUUID().toString(), elapsed = 8f, speed = 0f,
                nextBody = 103, episode = CosmicEpisode(), particles = universe.snapshot(),
                bodies = universe.summarizeBodies(listOf(planet, host)), fronts = emptyList(),
                accretion = emptyMap(), compactMergers = emptyList(), discovery = DiscoveryState()
            )
            for (theme in listOf("DARK", "LIGHT")) {
                disk.save(fixture)
                assertTrue(prefs.edit().putString("theme_mode", theme).commit())
                ActivityScenario.launch(MainActivity::class.java).use {
                    assertTrue(visible("Космос"))
                    assertTrue(device.wait(Until.hasObject(By.descStartsWith("Время ")), 10_000))
                    device.waitForIdle(1_000)
                    snapshot("08-packing-${theme.lowercase(java.util.Locale.ROOT)}")
                }
                android.os.SystemClock.sleep(350)
            }
        } finally {
            disk.save(previous)
            prefs.edit().putString("theme_mode", oldTheme).commit()
        }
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
