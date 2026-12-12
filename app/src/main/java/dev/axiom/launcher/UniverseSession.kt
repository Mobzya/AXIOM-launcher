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
    val balance: Double = .0, val radiated: Double = .0, val angular: Double = .0,
    val objects: List<ObjectInfo> = emptyList(), val created: Long = 0, val bytes: Long = 0,
    val civilization: CivilizationReading = CivilizationReading(), val lifeEnabled: Boolean = true,
    val learning: LearningReading = LearningReading(), val quantum: QuantumReading = QuantumReading(),
    val lifeConfig: CivilizationConfig = CivilizationConfig(), val lifeLearning:Boolean = true
)

internal data class OrbitVisual(val id:Int,val x:Float,val y:Float,val vx:Float,val vy:Float,val points:List<OrbitPoint>)

internal class UniverseSession(dir: File) {
    private val worker = ScheduledThreadPoolExecutor(1) { task ->
        Thread(task,"AXIOM physics").apply { priority = Thread.NORM_PRIORITY-1 }
    }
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
    private val tracks=HashMap<Int,ArrayDeque<OrbitPoint>>()
    private var lastTrackTick=-6L
    @Volatile var orbitVisuals:List<OrbitVisual> = emptyList()
        private set
    private var counted = 0
    private var tps = 0f
    private var cost = 0f
    private var dirty = false
    private var failed = false
    var stats by mutableStateOf(Readings())
        private set
    var archives by mutableStateOf(emptyList<Archive>())
        private set
    var message by mutableStateOf("")
        private set
    var detailed by mutableStateOf(false)
    var dim by mutableStateOf(false)
    var mathMoment by mutableStateOf(MathMoment())
    val frames = SkyFrames()
    val field = SkyField()
    @Volatile private var view = Viewport(0f,0f,1f,0)
    fun viewport(next: Viewport) {
        view = next
        if (stats.speed==0f) worker.execute {
            if (visible && view==next) field.update(w,next,System.nanoTime())
        }
    }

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
        tracks.clear();orbitVisuals=emptyList();lastTrackTick=w.tick-6
        rememberTick()
        archives = store.catalog()
        lastSave = System.nanoTime()
        counted = 0
        lastStats = lastSave
        dirty = false
        failed = false
        publish(true)
    }

    private fun energy() = w.mechanicalEnergy(engine.gravity.potential)

    private fun updateTracks() {
        if(w.tick-lastTrackTick<6) return
        lastTrackTick=w.tick
        val bodies=w.civilizationBodies().sortedByDescending { it.mass }.take(32)
        tracks.keys.retainAll(bodies.map { it.id }.toSet())
        orbitVisuals=bodies.map { body ->
            val track=tracks.getOrPut(body.id) { ArrayDeque() }
            track.addLast(OrbitPoint(body.x,body.y))
            if(track.size>72)track.removeFirst()
            OrbitVisual(body.id,body.x,body.y,body.vx,body.vy,track.toList())
        }
    }
    private fun publish(force: Boolean) {
        val now = System.nanoTime()
        if (force || now-lastFrame >= (if (dim) 66 else if (detailed) 16 else 32)*1000000L) {
            updateTracks()
            frames.pack(w,now)
            if (!dim) field.update(w,view,now)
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
            w.angularMomentum(),w.inspect(),w.created,store.size(w.id),w.civilization.reading,w.lifeEnabled,w.gravityLearner.reading,w.quantum.reading,w.lifeConfig,w.lifeLearning)
    }

    private fun rememberTick() {
        if (replay.lastOrNull()?.first==w.tick) replay.removeLast()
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
                    val budget = (10f / cost.coerceAtLeast(1f)).toInt().coerceIn(1,6)
                    val ticks = clock.advance((now-last)/1e9,w.speed,budget,::tick)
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
        if (!show) { if (w.live) dirty=true; save(); publish(true); return@execute }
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
        rememberTick()
        dirty = true
        save()
    }
    fun live() = command { w.live = !w.live; rememberTick(); dirty = true; save() }
    fun quantumMeasure() = command {
        w.quantum.reseed(w.seed xor w.tick xor (w.quantum.reading.measurements.toLong()*-7046029254386353131L))
        val result=w.quantum.measure()
        w.record("Квантовый эксперимент · результат $result")
        rememberTick();dirty=true;save()
    }
    fun quantumReset() = command { w.quantum.resetSuperposition(); rememberTick();dirty=true;save() }
    fun configureLife(key:String) = command {
        w.lifeConfig=when(key) {
            "colonization" -> w.lifeConfig.copy(colonization=!w.lifeConfig.colonization)
            "defense" -> w.lifeConfig.copy(defense=!w.lifeConfig.defense)
            "routes" -> w.lifeConfig.copy(routes=!w.lifeConfig.routes)
            "pace" -> w.lifeConfig.copy(pace=when(w.lifeConfig.pace) { .5f->1f; 1f->2f; 2f->3f; else->.5f })
            else -> w.lifeConfig
        }
        if(key=="learning") w.lifeLearning=!w.lifeLearning
        rememberTick();dirty=true;save()
    }
    fun toggleLife() = command {
        w.lifeEnabled = !w.lifeEnabled
        w.record(if(w.lifeEnabled) "Эволюция жизни включена" else "Эволюция жизни приостановлена")
        rememberTick(); dirty=true; save()
    }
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
        tracks.clear();orbitVisuals=emptyList();lastTrackTick=w.tick-6
        while (replay.isNotEmpty() && replay.last().first>target) replay.removeLast()
        clock = SimulationClock()
        last = System.nanoTime()
        rememberTick()
        dirty = true
        save()
    }
    fun gravity(value: Float) = command {
        val before = energy()
        w.gravity = value.toDouble().coerceIn(.25,2.2)
        engine.gravity.evaluate(w.gravity)
        w.work += energy()-before
        w.record("Вмешательство · G × $value")
        rememberTick()
        dirty = true
        save()
    }
    fun export(open: () -> java.io.OutputStream?) = command {
        val data = Checkpoint.encode(w)
        checkNotNull(open()).use { it.write(data) }
        message = "Экспортировано ${data.size} байт"
    }

    fun importFile(open: () -> java.io.InputStream?) = command {
        val bytes = checkNotNull(open()).use { input ->
            val buffer = ByteArray(8192)
            val output = java.io.ByteArrayOutputStream()
            while (true) {
                val n = input.read(buffer)
                if (n<0) break
                require(n>0 && output.size()+n<=Checkpoint.LIMIT) { "Файл слишком большой" }
                output.write(buffer,0,n)
            }
            output.toByteArray()
        }
        val copy = Checkpoint.decode(bytes,true)
        require(copy.packets.sumOf { it.mass }<=50 &&
            copy.packets.all { abs(it.vx)<=1 && abs(it.vy)<=1 }) { "Вне диапазона модели" }
        store.save(copy)
        archives = store.catalog()
        message = "Импортировано в архив · ${copy.name}"
    }

    fun duplicate(label: String) = command {
        val copy = Checkpoint.decode(Checkpoint.encode(w),true)
        copy.name = label.trim().take(48).ifBlank { "Копия · ${copy.id.take(6)}" }
        copy.record("Копия ${w.id} · тик ${w.tick}")
        store.save(copy)
        archives = store.catalog()
    }

    fun createRecipe(recipe:BodyRecipe,x:Float,y:Float,mass:Float,style:LaunchStyle) = command {
        val before=energy()
        val count=w.insertRecipe(recipe,x.toDouble(),y.toDouble(),mass.toDouble(),style)
        engine=Dynamics(w)
        w.work+=energy()-before
        w.record("Внешнее создание · ${recipe.title} · $count пак.")
        rememberTick();dirty=true;save()
    }
    fun createCompact(nature:CelestialNature,x:Float,y:Float,mass:Float,velocity:Float) = command {
        require(nature in listOf(CelestialNature.BLACK_HOLE,CelestialNature.NEUTRON_STAR,CelestialNature.WHITE_DWARF))
        require(mass.isFinite() && mass in .6f..5f && w.packets.sumOf { it.mass }+mass<=50 && w.packets.size<4800 && w.nextPacket<16_000_000)
        require(w.packets.count { it.isCompact }<64 && w.packets.none { hypot(it.x-x,it.y-y)<it.radius+.02 }) { "Выберите свободную точку" }
        val before=energy()
        val m=mass.toDouble();val mix=DoubleArray(MatterMaterial.entries.size).also { it[MatterMaterial.IRON.ordinal]=m }
        val core=Packet(w.nextPacket++,x.toDouble(),y.toDouble(),velocity.toDouble(),0.0,m,m*.0005,MatterMaterial.IRON,
            owner=w.nextBody++,streak=3,compact=nature,mixture=mix)
        w.packets.add(core);engine=Dynamics(w)
        w.work+=energy()-before
        w.record("Внешнее создание · ${nature.title} · AX-${core.owner}")
        rememberTick();dirty=true;save()
    }
    fun intervene(action: String, x: Float, y: Float, species: MatterMaterial, amount: Float,
                  heat: Float, velocity: Float) = command {
        val before = energy()
        if (action=="Добавить") {
            require(w.nextPacket<16_000_000 && w.packets.size<4800 && w.packets.sumOf { it.mass }+amount<=50) { "Достигнут предел вещества" }
            require(w.packets.none { hypot(it.x-x,it.y-y)<it.radius }) { "Выберите свободную точку" }
            val mass = amount.toDouble()
            w.packets.add(Packet(w.nextPacket++,x.toDouble(),y.toDouble(),velocity.toDouble(),
                .0,mass,mass*heat*.000001,species))
            engine = Dynamics(w)
        } else {
            var affected = 0
            for (p in w.packets) {
                val dx = p.x-x
                val dy = p.y-y
                val r = hypot(dx,dy)
                if (r>=.09) continue
                val weight = 1-r/.09
                when (action) {
                    "Нагреть" -> p.heat += weight*.001*p.mass
                    "Охладить" -> p.heat *= 1-.7*weight
                    "Импульс" -> if (r>0) {
                        p.vx += .05*weight*dx/r
                        p.vy += .05*weight*dy/r
                    }
                }
                p.properties()
                affected++
            }
            require(affected>0) { "Здесь нет вещества" }
        }
        val change = energy()-before
        w.work += change
        w.record("Вмешательство · $action (%.3f, %.3f) ΔE %.3g".format(x,y,change))
        rememberTick()
        dirty = true
        save()
    }
}
