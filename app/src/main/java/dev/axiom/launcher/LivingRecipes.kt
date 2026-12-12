package dev.axiom.launcher

import kotlin.math.*

/** All Observatory recipes are explicit user interventions. They create real
 * packets, not hidden bodies or replacement scenes. Large old recipe masses
 * are rescaled to the current world budget by the UI. */
internal fun LivingWorld.insertRecipe(recipe:BodyRecipe, x:Double,y:Double,
    mass:Double,style:LaunchStyle,capacity:Int=4800):Int {
    require(x.isFinite() && y.isFinite() && mass.isFinite() && mass in .02..40.0)
    require(packets.sumOf { it.mass }+mass<=50.0)
    val left=min(capacity,4800)-packets.size
    require(left>0 && nextPacket<16_000_000-left)
    val primary=civilizationBodies().maxByOrNull { it.mass }
    val total=packets.sumOf { it.mass }
    val px=primary?.x?.toDouble() ?: if(total>0) packets.sumOf { it.x*it.mass }/total else x
    val py=primary?.y?.toDouble() ?: if(total>0) packets.sumOf { it.y*it.mass }/total else y
    val pvx=primary?.vx?.toDouble() ?: if(total>0) packets.sumOf { it.vx*it.mass }/total else 0.0
    val pvy=primary?.vy?.toDouble() ?: if(total>0) packets.sumOf { it.vy*it.mass }/total else 0.0
    val dx=x-px;val dy=y-py;val d=hypot(dx,dy)
    val v=if(d>.005) OrbitMechanics.circularSpeed((primary?.mass ?: total.toFloat()),d.toFloat(),gravity.toFloat()).toDouble() else 0.0
    val nx=if(d>.005) dx/d else 1.0;val ny=if(d>.005) dy/d else 0.0
    val (vx,vy)=when(style) {
        LaunchStyle.REST -> 0.0 to 0.0
        LaunchStyle.ORBIT -> (pvx-ny*v) to (pvy+nx*v)
        LaunchStyle.RETROGRADE -> (pvx+ny*v) to (pvy-nx*v)
        LaunchStyle.ESCAPE -> (pvx+nx*v*1.6) to (pvy+ny*v*1.6)
        LaunchStyle.ECCENTRIC -> (pvx-ny*v*.65) to (pvy+nx*v*.65)
        LaunchStyle.INFALL -> (pvx-nx*v*.45) to (pvy-ny*v*.45)
    }
    val compact=recipe.nature.takeIf { it==CelestialNature.BLACK_HOLE || it==CelestialNature.NEUTRON_STAR || it==CelestialNature.WHITE_DWARF }
    if(compact!=null) {
        require(packets.count { it.isCompact }<64)
        require(packets.none { hypot(it.x-x,it.y-y)<it.radius+.025 }) { "Выберите свободную точку" }
        val mix=DoubleArray(MatterMaterial.entries.size).also { it[recipe.material.ordinal]=mass }
        packets.add(Packet(nextPacket++,x,y,vx,vy,mass,mass*.000001*recipe.temperature,
            recipe.material,owner=nextBody++,streak=3,compact=compact,mixture=mix))
        return 1
    }
    val n=min(left,(32+40*sqrt(mass)).toInt().coerceIn(24,240)).coerceAtMost((mass/.0001).toInt())
    require(n>=max(8,ceil(mass).toInt())) { "Недостаточно свободных пакетов" }
    val rings=if(recipe.ringFraction>0 && n>=24) max(8,(n*recipe.ringFraction*2).toInt()).coerceAtMost(n/3) else 0
    val count=n-rings
    val ringMass=if(rings>0) mass*recipe.ringFraction else 0.0
    val m=(mass-ringMass)/count
    val radius=(.0055*sqrt(count.toDouble())*recipe.scale*max(1.0,sqrt(m/.018))).coerceIn(.014,.22)
    val reach=radius*if(rings>0) 2.7 else 1.0
    require(packets.none { hypot(it.x-x,it.y-y)<it.radius+reach }) { "Объект пересекается с существующей материей" }
    val owner=nextBody++
    val added=ArrayList<Packet>(n)
    for(i in 0 until n) {
        val ring=i>=count
        val ratio=if(ring) (i-count+.5)/rings else sqrt((i+.5)/count)
        val rad=if(ring) radius*(1.6+ratio*.9) else radius*ratio
        val angle=i*2.399963229728653
        val species=if(ring) { if(i%3==0) MatterMaterial.ROCK else MatterMaterial.ICE }
            else recipeLayer(recipe,ratio,i)
        val partMass=if(ring) ringMass/rings else m
        val relativeSpeed=if(ring) OrbitMechanics.circularSpeed((mass-ringMass).toFloat(),rad.toFloat(),gravity.toFloat()).toDouble()
            else sqrt(G0*gravity*mass/(radius+.008))*.22*ratio
        val t=recipe.temperature.toDouble()*(if(ring) .5 else 1.15-.3*ratio)
        val capacityHeat=when {
            species in listOf(MatterMaterial.WATER,MatterMaterial.ICE,MatterMaterial.STEAM) -> .000002
            species in listOf(MatterMaterial.IRON,MatterMaterial.NICKEL) -> .0000006
            species.gas -> .0000015
            else -> .000001
        }
        added.add(Packet(nextPacket++,x+rad*cos(angle),y+rad*sin(angle),
            vx-relativeSpeed*sin(angle),vy+relativeSpeed*cos(angle),partMass,partMass*capacityHeat*t,
            species,owner=if(ring) 0 else owner,streak=if(ring) 0 else 3))
    }
    val ax=added.sumOf { it.mass*(it.x-x) }/mass
    val ay=added.sumOf { it.mass*(it.y-y) }/mass
    val avx=added.sumOf { it.mass*(it.vx-vx) }/mass
    val avy=added.sumOf { it.mass*(it.vy-vy) }/mass
    for(p in added) { p.x-=ax;p.y-=ay;p.vx-=avx;p.vy-=avy;p.properties() }
    packets.addAll(added)
    return n
}
private fun recipeLayer(recipe:BodyRecipe,r:Double,i:Int):MatterMaterial {
    if(recipe.classification==StellarClass.STAR || recipe.classification==StellarClass.QUASAR)
        return if(i%5==0) MatterMaterial.HELIUM else recipe.material
    return when(recipe) {
        BodyRecipe.ROCKY,BodyRecipe.SUPER_EARTH -> if(r<.36) MatterMaterial.IRON else if(r<.8) MatterMaterial.SILICATE else MatterMaterial.ROCK
        BodyRecipe.IRON,BodyRecipe.METAL_DWARF -> if(i%4==0) MatterMaterial.NICKEL else MatterMaterial.IRON
        BodyRecipe.OCEAN,BodyRecipe.SUBGLACIAL -> if(r<.33) MatterMaterial.ROCK else if(recipe==BodyRecipe.SUBGLACIAL && r>.8) MatterMaterial.ICE else MatterMaterial.WATER
        BodyRecipe.ICE,BodyRecipe.COMET -> if(r<.28) MatterMaterial.ROCK else MatterMaterial.ICE
        BodyRecipe.GIANT,BodyRecipe.RING_GIANT,BodyRecipe.PUFFY_GIANT,BodyRecipe.ICE_GIANT,BodyRecipe.AMMONIA ->
            if(r<.18) MatterMaterial.ROCK else when(i%5) { 0->MatterMaterial.HELIUM;1,2->MatterMaterial.HYDROGEN;else->recipe.material }
        BodyRecipe.VOLCANIC,BodyRecipe.BASALT -> if(r<.33) MatterMaterial.IRON else if(r>.8) MatterMaterial.BASALT else recipe.material
        BodyRecipe.GRAPHITE -> if(r<.33) MatterMaterial.IRON else if(i%4==0) MatterMaterial.CRYSTAL else MatterMaterial.CARBON
        BodyRecipe.CLOUD -> when(i%5) {0->MatterMaterial.ICE;1->MatterMaterial.HYDROGEN;2->MatterMaterial.ORGANICS;else->recipe.material}
        else -> recipe.material
    }
}
