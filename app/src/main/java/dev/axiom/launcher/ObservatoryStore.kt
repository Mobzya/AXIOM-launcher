package dev.axiom.launcher

import java.io.*
import java.util.UUID
import java.util.zip.CRC32
import kotlin.math.*

/** Versioned private world archive, independent of launcher preferences.
 * No object deserialization, no dependencies on the abandoned engine. */
internal data class ObservatorySnapshot(
    val id:String,val seed:Long,val elapsed:Float,val speed:Float,val nextBody:Int,
    val eventSerial:Int,val particles:AstronomicalUniverse.Snapshot,val bodies:List<CelestialBody>,
    val life:CivilizationSimulation.Snapshot,val quantum:QuantumExperiment.Snapshot,
    val episode:CosmicEpisode,val radiation:Map<Int,Float>,val doseSerial:Int,val exposed:Set<Int>,
    val history:List<String>,val escapedMass:Double,val escapedHeat:Double,
    val gravity:Float,val learner:GravityLearner.Snapshot,val stellarFuel:Map<Int,Double>,
    val randomState:Long=seed,val lifeState:Long=seed+725,val quantumState:Long=seed+251,
    val waves:Int=0,val waveAt:Float=0f,val nextCausal:Float=elapsed+1f,
    val compactMergers:List<CompactMerger> = emptyList(),val mergerCount:Int=0,
    val accretion:Map<Int,Float> = emptyMap(),val fronts:List<ThermalFront> = emptyList(),val discovery:DiscoveryState=DiscoveryState()
)
internal object ObservatoryCodec {
    private const val MAGIC=0x41584f32
    private const val LIMIT=2_000_000
    fun encode(s:ObservatorySnapshot):ByteArray {
        val bytes=ByteArrayOutputStream()
        DataOutputStream(bytes).use { o -> with(o) {
            writeInt(MAGIC);writeInt(6);writeUTF(s.id);writeLong(s.seed)
            writeFloat(s.elapsed);writeFloat(s.speed);writeInt(s.nextBody);writeInt(s.eventSerial)
            val p=s.particles
            writeInt(p.heat.size);p.values.forEach { writeFloat(it) };p.heat.forEach { writeDouble(it) };p.metadata.forEach { writeInt(it) }
            writeInt(p.tick);writeInt(p.pulseKey);writeInt(p.radii.size)
            p.radii.toSortedMap().forEach { (k,v)->writeInt(k);writeDouble(v) }
            writeInt(p.reactions);writeInt(p.phaseTransitions);writeDouble(p.radiatedHeat);writeDouble(p.externalEnergy)
            writeInt(p.exposureSerial);writeInt(p.exposedIds.size);p.exposedIds.sorted().forEach { writeInt(it) };writeDouble(p.externalFrontEnergy)
            writeInt(s.bodies.size)
            for(b in s.bodies) {
                writeInt(b.id);writeInt(b.kind);listOf(b.mass,b.depth,b.x,b.y,b.vx,b.vy,b.rotation,b.age,b.lifetime,b.sizeFactor).forEach { writeFloat(it) }
                writeUTF(b.material.name);writeFloat(b.temperature);writeUTF(b.stellarClass.name);writeUTF(b.nature.name)
                writeDouble(b.spinAngularMomentum);writeFloat(b.climateFactor);writeBoolean(b.subsurfaceOcean)
            }
            val l=s.life;val a=l.reading
            writeInt(l.nextId);listOf(l.emergence,l.studyTimer,l.aimX,l.aimY).forEach { writeFloat(it) };writeDouble(l.aimError)
            listOf(a.launches,a.interceptions,a.misses,a.extinct,a.aimSamples,a.settlements).forEach { writeInt(it) }
            writeInt(a.colonies.size)
            for(c in a.colonies) { writeInt(c.id);writeInt(c.faction);writeInt(c.bodyId);writeDouble(c.population);writeDouble(c.resources);writeDouble(c.technology);writeFloat(c.age);writeFloat(c.cooldown) }
            writeInt(a.ships.size)
            for(t in a.ships) {
                listOf(t.id,t.faction,t.source,t.target).forEach { writeInt(it) };writeUTF(t.mission.name)
                listOf(t.x,t.y,t.vx,t.vy,t.fuel).forEach { writeFloat(it) };writeDouble(t.passengers);writeDouble(t.energy)
                listOf(t.age,t.aimX,t.aimY,t.closest,t.missX,t.missY).forEach { writeFloat(it) }
            }
            writeInt(a.flashes.size);for(f in a.flashes) {writeFloat(f.x);writeFloat(f.y);writeBoolean(f.success);writeFloat(f.age)}
            writeInt(a.history.size);a.history.forEach {writeUTF(it)}
            writeInt(l.pending.size);l.pending.toSortedMap().forEach { (k,v)->writeInt(k);v.first.forEach {writeDouble(it)};writeDouble(v.second) }
            l.learner.weights.forEach {writeDouble(it)};writeInt(l.learner.samples);writeDouble(l.learner.errors)
            val q=s.quantum;writeDouble(q.x);writeDouble(q.y);writeDouble(q.z);writeInt(q.count);writeInt(q.left);writeInt(q.last ?: -1)
            val e=s.episode;writeUTF(e.kind.name);writeFloat(e.age);writeFloat(e.duration);writeFloat(e.x);writeFloat(e.y);writeInt(e.serial);writeUTF(e.intensity.name);writeFloat(e.axis);writeInt(e.sourceOwner)
            writeInt(s.radiation.size);s.radiation.toSortedMap().forEach { (k,v)->writeInt(k);writeFloat(v) }
            writeInt(s.doseSerial);writeInt(s.exposed.size);s.exposed.sorted().forEach {writeInt(it)}
            writeInt(s.history.size);s.history.forEach {writeUTF(it)}
            writeDouble(s.escapedMass);writeDouble(s.escapedHeat);writeFloat(s.gravity)
            val g=s.learner;writeDouble(g.xx);writeDouble(g.xy);writeDouble(g.errors);writeDouble(g.signals);writeInt(g.count)
            writeInt(s.stellarFuel.size);s.stellarFuel.toSortedMap().forEach { (k,v)->writeInt(k);writeDouble(v) }
            writeInt(p.nextId);writeLong(s.randomState);writeLong(s.lifeState);writeLong(s.quantumState)
            writeInt(s.waves);writeFloat(s.waveAt);writeFloat(s.nextCausal);writeInt(s.mergerCount)
            writeInt(s.compactMergers.size);for(m in s.compactMergers){writeFloat(m.x);writeFloat(m.y);writeFloat(m.mass);writeDouble(m.releasedEnergy);writeFloat(m.age);writeFloat(m.duration)}
            writeInt(s.accretion.size);s.accretion.toSortedMap().forEach{(k,v)->writeInt(k);writeFloat(v)}
            writeInt(s.fronts.size);for(f in s.fronts){writeFloat(f.x);writeFloat(f.y);writeFloat(f.radius);writeDouble(f.energy)}
            writeInt(p.mixtures.size);p.mixtures.toSortedMap().forEach{(id,c)->writeInt(id);c.forEach{writeDouble(it)}}
            val z=s.discovery;writeInt(z.nextProbe);writeInt(z.lost);writeFloat(z.clock);writeFloat(z.cooldown)
            writeInt(z.biospheres.size);for(b in z.biospheres){writeInt(b.id);writeDouble(b.biomass);writeDouble(b.diversity);writeDouble(b.tolerance);writeDouble(b.age);writeInt(b.extinctions)}
            writeInt(z.probes.size);for(p in z.probes){writeInt(p.id);writeInt(p.source);writeInt(p.target);listOf(p.x,p.y,p.vx,p.vy,p.fuel,p.age).forEach{writeFloat(it)}}
            writeInt(z.readings.size);for(p in z.readings){writeInt(p.probeId);writeInt(p.bodyId);writeFloat(p.time);writeDouble(p.temperature);writeDouble(p.water);writeDouble(p.radiation);writeDouble(p.shielding)}
        } }
        val payload=bytes.toByteArray();require(payload.size<LIMIT)
        return ByteArrayOutputStream().also { b->DataOutputStream(b).use {it.writeLong(CRC32().apply {update(payload)}.value);it.write(payload)} }.toByteArray()
    }
    fun read(input: InputStream): ObservatorySnapshot {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(16_384)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(bytes.size() + count <= LIMIT) { "Файл мира слишком большой" }
            bytes.write(buffer, 0, count)
        }
        return decode(bytes.toByteArray())
    }

    fun decode(bytes:ByteArray):ObservatorySnapshot {
        require(bytes.size in 24..LIMIT)
        return DataInputStream(ByteArrayInputStream(bytes)).use { i -> with(i) {
            require(readLong()==CRC32().apply {update(bytes,8,bytes.size-8)}.value)
            require(readInt()==MAGIC);val version=readInt();require(version in 1..6)
            fun count(max:Int)=readInt().also {require(it in 0..max)}
            fun f()=readFloat().also {require(it.isFinite())}
            fun d()=readDouble().also {require(it.isFinite())}
            fun pos()=d().also {require(it>=0)}
            val id=readUTF().also {require(UUID.fromString(it).toString()==it)}
            val seed=readLong();val elapsed=f();val speed=f();val next=readInt();val serial=readInt()
            require(elapsed>=0 && speed in 0f..2f && next>0)
            val n=count(4800);val values=FloatArray(n*5){f()};val heat=DoubleArray(n){pos()};val meta=IntArray(n*3){readInt()}
            for(k in 0 until n){require(values[k*5+4]>0 && meta[k*3]>0 && meta[k*3+2] in MatterMaterial.entries.indices)}
            require((0 until n).map {meta[it*3]}.distinct().size==n)
            val tick=readInt();val pulse=readInt();val radii=buildMap {repeat(count(4800)){put(readInt(),pos())}}
            val reactions=readInt();val phases=readInt();val radiated=pos();val external=d();val es=readInt()
            val ids=IntArray(count(4800)){readInt()};val front=d()
            val p=AstronomicalUniverse.Snapshot(values,heat,meta,tick,pulse,radii,reactions,phases,radiated,external,es,ids,front)
            val bodies=List(count(4800)){
                CelestialBody(readInt(),readInt(),f(),f(),f(),f(),f(),f(),f(),f(),f(),f(),MatterMaterial.valueOf(readUTF()),f(),
                    StellarClass.valueOf(readUTF()),CelestialNature.valueOf(readUTF()),d(),f(),readBoolean())
            }
            val lid=readInt();val emergence=f();val study=f();val ax=f();val ay=f();val aim=pos()
            val launches=readInt();val interceptions=readInt();val misses=readInt();val extinct=readInt();val samples=readInt();val settlements=readInt()
            val colonies=List(count(16)){Colony(readInt(),count(3),readInt(),pos(),pos(),pos(),f(),f())}
            val ships=List(count(64)){Starship(readInt(),count(3),readInt(),readInt(),Mission.valueOf(readUTF()),f(),f(),f(),f(),f(),pos(),pos(),f(),f(),f(),readFloat().also {require(!it.isNaN())},f(),f())}
            val flashes=List(count(16)){LifeFlash(f(),f(),readBoolean(),f())}
            val history=List(count(14)){readUTF()}
            val pending=buildMap {repeat(count(16)){put(readInt(),DoubleArray(5){d()} to d())}}
            val sl=SurvivalLearner.Snapshot(DoubleArray(5){d()},readInt(),pos())
            val life=CivilizationSimulation.Snapshot(CivilizationReading(colonies,ships,flashes,history,launches,interceptions,misses,extinct,sl.samples,null,samples,null,settlements),lid,emergence,study,ax,ay,aim,pending,sl)
            val q=QuantumExperiment.Snapshot(d(),d(),d(),readInt(),readInt(),readInt().takeIf {it>=0})
            val e=CosmicEpisode(CosmicEventKind.valueOf(readUTF()),f(),f(),f(),f(),readInt(),CosmicEventIntensity.valueOf(readUTF()),f(),readInt())
            require(e.duration>0)
            val dose=buildMap {repeat(count(4800)){put(readInt(),f())}}
            val ds=readInt();val exposed=List(count(4800)){readInt()}.toSet()
            val events=List(count(256)){readUTF()}
            val lost=pos();val lostHeat=pos();val gravity=f()
            val learner=GravityLearner.Snapshot(d(),d(),pos(),pos(),readInt())
            val fuel=buildMap {repeat(count(4800)){put(readInt(),pos())}}
            val old=ObservatorySnapshot(id,seed,elapsed,speed,next,serial,p,bodies,life,q,e,dose,ds,exposed,events,lost,lostHeat,gravity,learner,fuel)
            val result=if(version==1)old else {
                val nextGrain=readInt().also{require(it>=0)}
                val random=readLong();val lifeRng=readLong();val quantumRng=readLong()
                val waves=count(32);val waveAt=f();val causal=f();val mergers=count(Int.MAX_VALUE)
                val compact=List(count(4)){CompactMerger(f(),f(),f(),pos(),f(),f())}
                val accretion=buildMap{repeat(count(4800)){put(readInt(),f())}}
                val fronts=if(version>=3)List(count(4)){ThermalFront(f(),f(),f(),pos())} else emptyList()
                val mixtures=if(version>=4)buildMap{repeat(count(n)){val key=readInt();val c=DoubleArray(if(version>=6)MixtureChemistry.size else 3){pos()}.copyOf(MixtureChemistry.size);require(kotlin.math.abs(c.sum()-1)<1e-6);put(key,c)}} else emptyMap()
                val grainIds=(0 until n).mapTo(HashSet()){meta[it*3]}
                require(mixtures.keys.all{it in grainIds})
                val discovery=if(version>=5){
                    val nextProbe=count(Int.MAX_VALUE);val lostProbes=count(Int.MAX_VALUE);val clock=f();val cooldown=f()
                    val bios=List(count(64)){Biosphere(readInt(),pos(),pos(),pos(),pos(),count(Int.MAX_VALUE))}
                    val probes=List(count(6)){ResearchProbe(readInt(),readInt(),readInt(),f(),f(),f(),f(),f(),f())}
                    val reports=List(count(32)){ProbeReading(readInt(),readInt(),f(),pos(),pos(),pos(),pos())}
                    DiscoveryState(bios,probes,reports,nextProbe,lostProbes,clock,cooldown)
                }else DiscoveryState()
                old.copy(discovery=discovery,fronts=fronts,particles=p.copy(nextId=nextGrain,mixtures=mixtures),randomState=random,lifeState=lifeRng,quantumState=quantumRng,waves=waves,waveAt=waveAt,nextCausal=causal,compactMergers=compact,mergerCount=mergers,accretion=accretion)
            }
            require(available()==0);result
        } }
    }
}
internal class ObservatoryStore(private val dir:File) {
    private val active=File(dir,"active")
    private val sequence=java.util.concurrent.atomic.AtomicLong()
    private var lastWritten=0L
    fun nextSequence():Long=sequence.incrementAndGet()
    private fun file(id:String):File {require(UUID.fromString(id).toString()==id);return File(dir,"$id.ax27")}
    @Synchronized fun save(s:ObservatorySnapshot,order:Long=nextSequence()):Boolean {
        if(order<lastWritten)return false
        check(dir.isDirectory || dir.mkdirs())
        atomic(file(s.id),ObservatoryCodec.encode(s))
        if(!active.exists() || active.readText()!=s.id)atomic(active,s.id.toByteArray())
        lastWritten=order;return true
    }
    @Synchronized fun replaceCurrent(incoming: ObservatorySnapshot, previous: ObservatorySnapshot?) {
        check(dir.isDirectory || dir.mkdirs())
        if (previous != null) {
            val recovery = if (incoming.id == previous.id) File(dir, "previous-world.bak") else file(previous.id)
            atomic(recovery, ObservatoryCodec.encode(previous))
        }
        check(save(incoming))
    }

    @Synchronized fun open():ObservatorySnapshot? = if(active.exists()) load(active.readText()) else null
    @Synchronized fun load(id:String):ObservatorySnapshot {val f=file(id);require(f.length() in 24..2_000_000);return ObservatoryCodec.decode(f.readBytes())}
    @Synchronized fun archiveIds():List<String> = dir.listFiles()?.filter {it.extension=="ax27"}?.sortedByDescending {it.lastModified()}?.map {it.nameWithoutExtension} ?: emptyList()
    private fun atomic(f:File,bytes:ByteArray) {
        val tmp=File(dir,f.name+".tmp");FileOutputStream(tmp).use {it.write(bytes);it.fd.sync()}
        java.nio.file.Files.move(tmp.toPath(),f.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }
}
