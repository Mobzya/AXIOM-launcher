package dev.axiom.launcher

import kotlin.math.*

internal data class ObjectInfo(val id: Int,val x: Float,val y: Float,val mass: Double,
    val vx: Double,val vy: Double,val radius: Double,val label: String,val detail: String)

internal fun LivingWorld.inspect(): List<ObjectInfo> = packets.filter { it.owner>0 }
    .groupBy { it.owner }.map { (id,group) ->
        val m = group.sumOf { it.mass }
        val cx = group.sumOf { it.x*it.mass }/m
        val cy = group.sumOf { it.y*it.mass }/m
        val vx = group.sumOf { it.vx*it.mass }/m
        val vy = group.sumOf { it.vy*it.mass }/m
        val angular = group.sumOf { it.intrinsicSpin+it.mass*((it.x-cx)*(it.vy-vy)-(it.y-cy)*(it.vx-vx)) }
        val r = group.maxOf { hypot(it.x-cx,it.y-cy)+it.radius }
        val mean = group.sumOf { it.mass*it.temperature }/m
        val gas = group.sumOf { if (it.phase>=2) it.mass else .0 }/m
        val type = group.firstOrNull { it.isCompact }?.compact?.title ?: when {
            gas>.6 -> "газовое облако"
            gas<.2 -> "плотный сгусток"
            else -> "смешанный сгусток"
        }
        val amounts=DoubleArray(MatterMaterial.entries.size)
        group.forEach { p -> p.compositionMass().forEachIndexed { i,mass -> amounts[i]+=mass } }
        val composition=MatterMaterial.entries.associateWith { amounts[it.ordinal] }
        val fractions = composition.entries.filter { it.value>.005*m }.sortedByDescending { it.value }
            .joinToString(" · ") { "${it.key.symbol()} ${(100*it.value/m).roundToInt()}%" }
        ObjectInfo(id,cx.toFloat(),cy.toFloat(),m,vx,vy,r,"AX-$id · $type",
            ("M %.3f · R %.4f · ρ %.2f · |v| %.4f\nT ср. %.1f · макс. %.1f · газ %.1f%%\n"+
                "L %.3g · ${group.size} пак.\n$fractions").format(m,r,m/(PI*r*r),hypot(vx,vy),
                    mean,group.maxOf { it.temperature },gas*100,angular))
    }.sortedByDescending { it.mass }

internal fun MatterMaterial.symbol() = when (this) {
    MatterMaterial.HYDROGEN -> "H₂"
    MatterMaterial.HELIUM -> "He"
    MatterMaterial.WATER -> "H₂O"
    MatterMaterial.OXYGEN -> "O₂"
    MatterMaterial.IRON -> "Fe"
    MatterMaterial.SILICATE -> "Силикат"
    else -> name
}

internal fun ObjectInfo.orbit(primary: ObjectInfo,gravity: Float): String {
    val r = hypot(x-primary.x,y-primary.y).toDouble()
    if (r<max(.04,radius+primary.radius)) return "Близкое сближение"
    val mu = G0*gravity*(mass+primary.mass)
    val energy = .5*((vx-primary.vx).pow(2)+(vy-primary.vy).pow(2))-mu/r
    if (energy>=0) return "Мгновенная оценка · открытая орбита"
    val a = -.5*mu/energy
    val l = (x-primary.x)*(vy-primary.vy)-(y-primary.y)*(vx-primary.vx)
    val e = sqrt(max(.0,1-l*l/(a*mu)))
    return "Оценка относительно AX-${primary.id} · a %.3f · e %.2f · период %.1f".format(a,e,2*PI*sqrt(a*a*a/mu))
}
