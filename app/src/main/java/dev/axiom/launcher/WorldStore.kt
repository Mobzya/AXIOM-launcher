package dev.axiom.launcher

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.util.UUID
import java.util.zip.CRC32

private class UnknownFormat : IOException("Несовместимая версия мира")
private fun checksum(data: ByteArray) = CRC32().apply { update(data) }.value
private fun binary(body: DataOutputStream.() -> Unit): ByteArray =
    ByteArrayOutputStream().also { DataOutputStream(it).use(body) }.toByteArray()

internal object Checkpoint {
    const val LIMIT = 1024*1024
    fun encode(w: LivingWorld): ByteArray {
        val data = binary {
            writeInt(6) // schema
            writeInt(1) // engine
            writeInt(1) // genesis
            writeUTF(w.id)
            writeLong(w.seed)
            writeLong(w.created)
            writeLong(w.saved)
            writeUTF(w.name)
            writeLong(w.tick)
            writeDouble(w.speed)
            writeDouble(w.gravity)
            writeDouble(w.emitted)
            writeDouble(w.work)
            writeDouble(w.initialEnergy)
            writeInt(w.nextBody)
            writeBoolean(w.live)
            writeInt(w.history.size)
            w.history.forEach { writeUTF(it) }
            writeInt(w.packets.size)
            for (p in w.packets) {
                writeInt(p.id)
                writeDouble(p.x)
                writeDouble(p.y)
                writeDouble(p.vx)
                writeDouble(p.vy)
                writeDouble(p.mass)
                writeDouble(p.heat)
                writeUTF(p.species.name)
                writeDouble(p.water)
                writeInt(p.owner)
                writeInt(p.streak)
                writeDouble(p.fused);writeUTF(p.compact?.name ?: "");writeDouble(p.intrinsicSpin);writeDouble(p.binding)
                writeBoolean(p.mixture!=null);p.mixture?.forEach { writeDouble(it) }
            }
            LifeCheckpoint.write(this,w)
            val g=w.gravityLearner.snapshot()
            writeDouble(g.xx);writeDouble(g.xy);writeDouble(g.errors);writeDouble(g.signals);writeInt(g.count)
            val q=w.quantum.snapshot()
            writeDouble(q.x);writeDouble(q.y);writeDouble(q.z);writeInt(q.count);writeInt(q.left);writeInt(q.last ?: -1)
            val radiation=w.radiation.snapshot()
            writeInt(radiation.pulses.size)
            for(pulse in radiation.pulses) { writeInt(pulse.source);writeDouble(pulse.x);writeDouble(pulse.y);writeDouble(pulse.radius);writeDouble(pulse.energy);writeDouble(pulse.age) }
            writeInt(radiation.sources.size)
            for((id,source) in radiation.sources.toSortedMap()) { writeInt(id);source.forEach { writeDouble(it) } }
            writeInt(radiation.doses.size)
            for((id,dose) in radiation.doses.toSortedMap()) { writeInt(id);writeFloat(dose) }
            writeBoolean(w.lifeConfig.colonization);writeBoolean(w.lifeConfig.defense);writeBoolean(w.lifeConfig.routes);writeFloat(w.lifeConfig.pace);writeBoolean(w.lifeLearning)
            writeInt(w.nextPacket);writeInt(w.compactStreak.size)
            for((id,streak) in w.compactStreak.toSortedMap()) { writeInt(id);writeInt(streak) }
        }
        return binary { writeLong(checksum(data)); write(data) }
    }

    fun decode(bytes: ByteArray, copy: Boolean = false): LivingWorld {
        require(bytes.size in 20..LIMIT)
        return DataInputStream(bytes.inputStream()).run {
            require(readLong() == checksum(bytes.copyOfRange(8,bytes.size))) { "Ошибка CRC" }
            val schema=readInt()
            if (schema !in 1..6 || readInt()!=1 || readInt()!=1) throw UnknownFormat()
            val id = readUTF().also { require(UUID.fromString(it).toString()==it) }
            val w = LivingWorld(readLong(),ArrayList(),if (copy) UUID.randomUUID().toString() else id,readLong())
            w.saved = readLong()
            w.name = readUTF().also { require(it.length in 1..64) }
            w.tick = readLong().also { require(it in 0..Long.MAX_VALUE/2) }
            w.speed = readDouble().also { require(it in 0.0..4.0) }
            w.gravity = readDouble().also { require(it in .1..3.0) }
            w.emitted = readDouble().also { require(it.isFinite()) }
            w.work = readDouble().also { require(it.isFinite()) }
            w.initialEnergy = readDouble().also { require(it.isFinite()) }
            w.nextBody = readInt().also { require(it in 1..1000000000) }
            w.live = readBoolean()
            repeat(readInt().also { require(it in 0..256) }) {
                w.history.add(readUTF().also { require(it.length<=512) })
            }
            repeat(readInt().also { require(it in 1..4800) }) { index ->
                var p = Packet(readInt(),readDouble(),readDouble(),readDouble(),readDouble(),
                    readDouble(),readDouble(),MatterMaterial.valueOf(readUTF()),readDouble(),readInt(),readInt())
                if(schema>=6) {
                    val fused=readDouble();val nature=readUTF().takeIf { it.isNotEmpty() }?.let { CelestialNature.valueOf(it) }
                    val spin=readDouble();val binding=readDouble()
                    val mixture=if(readBoolean()) DoubleArray(MatterMaterial.entries.size) { readDouble() } else null
                    require(fused in 0.0..(p.mass-p.water) && spin.isFinite() && binding.isFinite())
                    require(nature==null || nature in listOf(CelestialNature.BLACK_HOLE,CelestialNature.WHITE_DWARF,CelestialNature.NEUTRON_STAR))
                    require((nature==null)==(mixture==null))
                    if(mixture!=null) require(mixture.all { it.isFinite() && it>=-1e-12 } && kotlin.math.abs(mixture.sum()-p.mass)<1e-8 && p.owner>0)
                    p=p.copy(fused=fused,compact=nature,intrinsicSpin=spin,binding=binding,mixture=mixture)
                }
                require((if(schema<6) p.id==index+1 else p.id in 1..16_000_000 && p.id>(w.packets.lastOrNull()?.id ?: 0)) && p.mass in .0001..(if(p.isCompact) 50.0 else 1.0) && p.heat in 0.0..p.mass*10)
                require(p.x in -1e10..1e10 && p.y in -1e10..1e10 && p.vx in -10.0..10.0 && p.vy in -10.0..10.0)
                require(p.water in 0.0..p.mass && p.owner in 0 until w.nextBody && p.streak in -5..5)
                w.packets.add(p)
            }
            if (schema>=2) LifeCheckpoint.read(this,w)
            if(schema>=3) {
                val g=GravityLearner.Snapshot(readDouble(),readDouble(),readDouble(),readDouble(),readInt())
                require(g.xx.isFinite() && g.xx>0 && g.xy.isFinite() && g.errors.isFinite() && g.errors>=0 && g.signals.isFinite() && g.signals>=0 && g.count>=0)
                w.gravityLearner.restore(g)
                val x=readDouble();val y=readDouble();val z=readDouble();val count=readInt();val left=readInt();val last=readInt()
                require(x.isFinite() && y.isFinite() && z.isFinite() && x*x+y*y+z*z<=1.000001 && count>=0 && left in 0..count && last in -1..1)
                w.quantum.restore(QuantumExperiment.Snapshot(x,y,z,count,left,last.takeIf { it>=0 }))
            }
            if(schema>=4) {
                fun finite()=readDouble().also { require(it.isFinite()) }
                fun pos()=finite().also { require(it>=0) }
                fun sourceId()=readInt().also { require(it in 1 until w.nextBody) }
                val pulses=List(readInt().also { require(it in 0..32) }) {
                    RadiationPulse(sourceId(),finite(),finite(),pos(),pos(),pos())
                }
                val sources=buildMap { repeat(readInt().also { require(it in 0..4800) }) { put(sourceId(),doubleArrayOf(pos(),finite(),finite())) } }
                val doses=buildMap { repeat(readInt().also { require(it in 0..4800) }) { put(sourceId(),readFloat().also { require(it in 0f..5f) }) } }
                require(pulses.sumOf { it.energy }+sources.values.sumOf { it[0] }<=w.emitted+1e-8)
                w.radiation.restore(RadiationTransport.Snapshot(pulses,sources,doses))
            }
            if(schema>=5) {
                w.lifeConfig=CivilizationConfig(colonization=readBoolean(),defense=readBoolean(),routes=readBoolean(),pace=readFloat().also { require(it in .5f..3f) })
                w.lifeLearning=readBoolean()
            }
            w.nextPacket=(w.packets.lastOrNull()?.id ?: 0)+1
            if(schema>=6) {
                w.nextPacket=readInt().also { require(it>=w.nextPacket && it<=16_000_001) }
                repeat(readInt().also { require(it in 0..4800) }) {
                    val id=readInt().also { require(it in 1 until w.nextBody) };val streak=readInt().also { require(it in 1..5) };w.compactStreak[id]=streak
                }
            }
            require(available()==0)
            w
        }
    }
}

internal data class Archive(val id: String,val title: String)

internal class WorldStore(private val dir: File) {
    private val active = File(dir,"active")
    private fun file(id: String): File {
        require(UUID.fromString(id).toString()==id)
        return File(dir,"$id.ax")
    }
    private fun atomic(target: File, data: ByteArray) {
        val temp = File(dir,target.name+".tmp")
        FileOutputStream(temp).use { it.write(data); it.fd.sync() }
        check(temp.readBytes().contentEquals(data))
        Files.move(temp.toPath(),target.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
    }
    fun open(): LivingWorld {
        check(dir.isDirectory || dir.mkdirs())
        if (!active.exists()) {
            check(dir.listFiles()!!.none { it.extension=="ax" }) { "Нет указателя активного мира" }
            return switch(null,genesis(java.security.SecureRandom().nextLong()).apply {
                initialEnergy = Gravity(packets).evaluate()+packets.sumOf {
                    .5*it.mass*(it.vx*it.vx+it.vy*it.vy)+it.heat
                }
            })
        }
        return load(active.readText())
    }
    private fun read(f: File): LivingWorld {
        require(f.length()<=Checkpoint.LIMIT)
        return Checkpoint.decode(f.readBytes())
    }
    fun load(id: String): LivingWorld {
        val f = file(id)
        return try { read(f) } catch (e: UnknownFormat) {
            throw e
        } catch (_: Exception) {
            read(File(dir,"$id.bak")).apply { record("Восстановлен резервный снимок") }
        }.also { require(it.id==id) }
    }
    fun save(w: LivingWorld) {
        val f = file(w.id)
        val old = w.saved
        try {
            w.saved = System.currentTimeMillis()
            val bytes = Checkpoint.encode(w)
            Checkpoint.decode(bytes)
            if (f.exists()) {
                val valid = try { read(f).id==w.id } catch (e: UnknownFormat) {
                    throw e
                } catch (_: Exception) { false }
                if (valid) atomic(File(dir,w.id+".bak"),f.readBytes())
            }
            atomic(f,bytes)
        } catch (e: Exception) { w.saved = old; throw e }
    }
    fun switch(old: LivingWorld?, next: LivingWorld): LivingWorld {
        if (old!=null) save(old)
        save(next)
        atomic(active,next.id.toByteArray())
        return next
    }
    fun size(id: String) = file(id).length()
    fun catalog() = archives().map { id ->
        val title = runCatching {
            val item = load(id)
            "${item.name} · ${item.tick/60} с · ${item.packets.size} пак."
        }.getOrElse { "Недоступен · ${id.take(6)}" }
        Archive(id,title)
    }
    fun archives(): List<String> = dir.listFiles()!!.filter {
        it.extension=="ax" && it.nameWithoutExtension!=active.readText()
    }.sortedByDescending { it.lastModified() }.map { it.nameWithoutExtension }
}
