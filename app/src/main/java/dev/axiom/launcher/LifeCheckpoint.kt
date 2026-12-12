package dev.axiom.launcher

import java.io.DataInputStream
import java.io.DataOutputStream

/** Explicit bounded binary data, never Java object deserialization. */
internal object LifeCheckpoint {
    fun write(out: DataOutputStream, w: LivingWorld) = with(out) {
        writeBoolean(w.lifeEnabled)
        val s=w.civilization.snapshot()
        val r=s.reading
        writeInt(s.nextId); writeFloat(s.emergence); writeFloat(s.studyTimer)
        writeFloat(s.aimX); writeFloat(s.aimY); writeDouble(s.aimError)
        listOf(r.launches,r.interceptions,r.misses,r.extinct,r.aimSamples,r.settlements).forEach { writeInt(it) }
        writeInt(r.colonies.size)
        for(c in r.colonies) {
            writeInt(c.id); writeInt(c.faction); writeInt(c.bodyId)
            writeDouble(c.population); writeDouble(c.resources); writeDouble(c.technology)
            writeFloat(c.age); writeFloat(c.cooldown)
        }
        writeInt(r.ships.size)
        for(s1 in r.ships) {
            writeInt(s1.id); writeInt(s1.faction); writeInt(s1.source); writeInt(s1.target)
            writeUTF(s1.mission.name)
            listOf(s1.x,s1.y,s1.vx,s1.vy,s1.fuel).forEach { writeFloat(it) }
            writeDouble(s1.passengers); writeDouble(s1.energy)
            listOf(s1.age,s1.aimX,s1.aimY,s1.closest,s1.missX,s1.missY).forEach { writeFloat(it) }
        }
        writeInt(r.flashes.size)
        for(f in r.flashes) { writeFloat(f.x); writeFloat(f.y); writeBoolean(f.success); writeFloat(f.age) }
        writeInt(r.history.size); r.history.forEach { writeUTF(it) }
        writeInt(s.pending.size)
        for((id,pair) in s.pending.toSortedMap()) {
            writeInt(id); pair.first.forEach { writeDouble(it) }; writeDouble(pair.second)
        }
        s.learner.weights.forEach { writeDouble(it) }
        writeInt(s.learner.samples); writeDouble(s.learner.errors)
    }

    fun read(input: DataInputStream,w: LivingWorld) = with(input) {
        fun int(max:Int=Int.MAX_VALUE)=readInt().also { require(it in 0..max) }
        fun id()=readInt().also { require(it>0) }
        fun f()=readFloat().also { require(it.isFinite()) }
        fun d()=readDouble().also { require(it.isFinite()) }
        fun positive()=d().also { require(it>=0) }
        w.lifeEnabled=readBoolean()
        val next=id(); val emergence=f(); val study=f(); val ax=f(); val ay=f(); val aim=positive()
        val launches=int(); val interceptions=int(); val misses=int(); val extinct=int(); val samples=int(); val settlements=int()
        val colonies=List(int(16)) { Colony(id(),int(3),id(),positive(),positive(),positive(),f(),f()) }
        val ships=List(int(28)) {
            Starship(id(),int(3),id(),id(),Mission.valueOf(readUTF()),f(),f(),f(),f(),f(),
                positive(),positive(),f(),f(),f(),readFloat().also { require(it>=0 && !it.isNaN()) },f(),f())
        }
        val flashes=List(int(16)) { LifeFlash(f(),f(),readBoolean(),f()) }
        val history=List(int(14)) { readUTF().also { require(it.length<=512) } }
        val pending=buildMap { repeat(int(16)) { put(id(),DoubleArray(5) { d() } to positive()) } }
        val learner=SurvivalLearner.Snapshot(DoubleArray(5) { d() },int(),positive())
        require((colonies.map { it.id }+ships.map { it.id }).distinct().size==colonies.size+ships.size)
        require((colonies.map { it.id }+ships.map { it.id }).all { it<next })
        val reading=CivilizationReading(colonies,ships,flashes,history,launches,interceptions,misses,
            extinct,learner.samples,null,samples,null,settlements)
        w.civilization.restore(CivilizationSimulation.Snapshot(reading,next,emergence,study,ax,ay,aim,pending,learner))
    }
}
