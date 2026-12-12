package dev.axiom.launcher

import androidx.compose.runtime.*
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.*

internal data class Readings(
    val name: String = "Загрузка…", val tick: Long = 0, val mass: Double = .0,
    val count: Int = 0, val bound: Int = 0, val bodies: Int = 0,
    val speed: Float = 1f, val gravity: Float = 1f, val history: List<String> = emptyList(),
    val cost: Float = 0f, val tps: Float = 0f, val backlog: Double = .0,
    val dropped: Double = .0, val live: Boolean = false, val saved: Long = 0,
    val balance: Double = .0, val radiated: Double = .0, val angular: Double = .0
)

internal class UniverseSession(dir: File) {
    private val worker = ScheduledThreadPoolExecutor(1)
    private val store = WorldStore(dir)
    private lateinit var engine: Dynamics
    private val w get() = engine.w
    private var clock = SimulationClock()
    private val replay = ArrayDeque<Pair<Long,ByteArray>>()
    private var visible = false
    private var running = false
    private var last = 0L
    private var lastSave = 0L
    private var lastStats = 0L
    private var lastFrame = 0L
    private var counted = 0
    private var tps = 0f
    private var cost = 0f
    private var dirty = false
    private var failed = false
    var stats by mutableStateOf(Readings())
        private set
    var archives by mutableStateOf(emptyList<String>())
        private set
    var message by mutableStateOf("")
        private set
    var detailed by mutableStateOf(false)
    var dim by mutableStateOf(false)
    var mathMoment by mutableStateOf(MathMoment())
    val frames = SkyFrames()

    init {
        worker.execute {
            try { install(store.open()) }
            catch (e: Exception) { message = "Ошибка открытия мира · ${e.message}" }
        }
    }

    private fun install(next: LivingWorld) {
        engine = Dynamics(next)
        if (w.tick==0L && w.initialEnergy==.0) w.initialEnergy = energy()
        clock = SimulationClock()
        replay.clear()
        rememberTick()
        archives = store.archives()
        lastSave = System.nanoTime()
        counted = 0
        lastStats = lastSave
        dirty = false
        failed = false
        publish(true)
    }

    private fun energy() = engine.gravity.potential + w.packets.sumOf {
        .5*it.mass*(it.vx*it.vx+it.vy*it.vy)+it.heat-it.water*.001
    }

    private fun publish(force: Boolean) {
        val now = System.nanoTime()
        if (force || now-lastFrame >= (if (dim) 66 else if (detailed) 16 else 32)*1000000L) {
            frames.pack(w,now)
            lastFrame = now
        }
        if (now-lastStats>=500000000L) {
            tps = counted*1e9f/(now-lastStats)
            lastStats = now
            counted = 0
        } else if (!force) return
        stats = Readings(w.name,w.tick,w.packets.sumOf { it.mass },w.packets.size,
            w.packets.count { it.owner>0 },w.packets.map { it.owner }.distinct().count { it>0 },
            w.speed.toFloat(),w.gravity.toFloat(),w.history.toList(),cost,
            if (w.speed==.0) 0f else tps,clock.backlog,clock.dropped,w.live,w.saved,
            energy()+w.emitted-w.work-w.initialEnergy,w.emitted,
            w.packets.sumOf { it.mass*(it.x*it.vy-it.y*it.vx) })
    }

    private fun rememberTick() {
        replay.addLast(w.tick to Checkpoint.encode(w))
        if (replay.size>18) replay.removeFirst()
    }

    private fun tick() {
        engine.step()
        dirty = true
        counted++
        if (w.tick%30L==0L) rememberTick()
    }

    private fun save() {
        lastSave = System.nanoTime()
        if (!dirty || failed) return
        try { store.save(w); dirty = false }
        catch (e: Exception) { message = "Сохранение не удалось · ${e.message}" }
    }

    private fun schedule() {
        if (running || !visible || failed || w.speed==.0) return
        running = true
        worker.schedule({
            running = false
            if (visible && !failed && w.speed>0) {
                try {
                    val now = System.nanoTime()
                    val ticks = clock.advance((now-last)/1e9,w.speed,6,::tick)
                    last = now
                    if (ticks>0) cost = (System.nanoTime()-now)/1e6f/ticks
                    if (now-lastSave>20000000000L) save()
                    publish(false)
                    schedule()
                } catch (e: Exception) {
                    failed = true
                    message = "Расчёт остановлен · ${e.message}"
                }
            }
        },if (dim) 30L else 12L,TimeUnit.MILLISECONDS)
    }

    fun visibility(show: Boolean) = worker.execute {
        if (!::engine.isInitialized || visible==show) return@execute
        visible = show
        if (!show) { save(); publish(true); return@execute }
        val start = System.nanoTime()
        if (w.live && w.speed>0 && w.saved>0) {
            val gap = (System.currentTimeMillis()-w.saved).coerceIn(0,86400000)
            val requested = (gap*.06*w.speed).toInt()
            var n = 0
            while (n<min(60,requested) && System.nanoTime()-start<120000000) {
                tick()
                n++
            }
            if (requested>0) message = "При возврате +$n тиков из $requested"
        }
        last = System.nanoTime()
        lastStats = last
        counted = 0
        schedule()
    }

    private fun command(action: () -> Unit) = worker.execute {
        if (!::engine.isInitialized || failed) return@execute
        try {
            message = ""
            action()
            publish(true)
            schedule()
        } catch (e: Exception) { message = e.message ?: "Не удалось выполнить действие" }
    }
    fun speed(value: Float) = command {
        if (w.speed==.0) last = System.nanoTime()
        w.speed = value.toDouble().coerceIn(.0,4.0)
        dirty = true
        save()
    }
    fun live() = command { w.live = !w.live; dirty = true; save() }
    fun checkpoint() = command { dirty = true; save() }
    fun switch(id: String? = null) = command {
        val next = if (id==null) genesis(java.security.SecureRandom().nextLong()) else store.load(id)
        install(store.switch(w,next))
        last = System.nanoTime()
    }
    fun rewind(seconds: Int) = command {
        val target = w.tick-seconds*60
        val point = replay.lastOrNull { it.first<=target } ?: error("Недостаточно истории")
        val past = Checkpoint.decode(point.second)
        val restored = Dynamics(past)
        while (past.tick<target) restored.step()
        engine = restored
        while (replay.last().first>target) replay.removeLast()
        clock = SimulationClock()
        last = System.nanoTime()
        dirty = true
        save()
    }
    fun gravity(value: Float) = command {
        val before = energy()
        w.gravity = value.toDouble().coerceIn(.25,2.2)
        engine.gravity.evaluate(w.gravity)
        w.work += energy()-before
        w.record("Вмешательство · G × $value")
        dirty = true
        save()
    }
}
