package dev.axiom.launcher

import kotlin.math.*

internal enum class ScienceField(val title: String) {
    OFF("Нет"), DENSITY("Плотность"), TEMPERATURE("Тепло"), GRAVITY("Гравитация"),
    MAGNETIC("Магнитное поле"), FLOW("Скорость"), GAS_PRESSURE("Давление газа")
}
internal data class FieldFrame(val mode:ScienceField,val size:Int,val pixels:IntArray,
    val left:Float,val top:Float,val right:Float,val bottom:Float)

/** Low-resolution physical maps. One bounded CPU sampling pass; Android
 * hardware Canvas composites a single filtered texture. Not GPU compute. */
internal class ScienceFields {
    private val n=48
    private val mass=DoubleArray(n*n)
    private val heat=DoubleArray(n*n)
    private val field=DoubleArray(n*n)
    fun sample(mode:ScienceField,p:List<SandGrain>,bodies:List<CelestialBody>,
        habitats:List<Habitat>,bounds:SpaceBounds,gravity:Float):FieldFrame?{
        if(mode==ScienceField.OFF)return null
        mass.fill(0.0);heat.fill(0.0);field.fill(0.0)
        val width=bounds.right-bounds.left;val height=bounds.bottom-bounds.top
        if (mode != ScienceField.GRAVITY && mode != ScienceField.MAGNETIC) {
            for(g in p){
                if (mode == ScienceField.GAS_PRESSURE && !g.material.gas) continue
                val value = when (mode) {
                    ScienceField.FLOW -> g.mass * sqrt(g.vx.toDouble() * g.vx + g.vy.toDouble() * g.vy)
                    ScienceField.TEMPERATURE, ScienceField.GAS_PRESSURE -> g.heat
                    else -> 0.0
                }
                if(!bounds.contains(g.x,g.y))continue
                val x=((g.x-bounds.left)/width*n).toInt().coerceIn(0,n-1)
                val y=((g.y-bounds.top)/height*n).toInt().coerceIn(0,n-1)
                for(dy in -1..1)for(dx in -1..1){
                    val ix=x+dx;val iy=y+dy;if(ix !in 0 until n || iy !in 0 until n)continue
                    val k=iy*n+ix;val w=if(dx==0 && dy==0)1.0 else .30
                    mass[k] += w * g.mass
                    heat[k] += w * value
                }
            }
            val peak=mass.maxOrNull()?.coerceAtLeast(.0001) ?: .0001
            val peakHeat = heat.maxOrNull()?.coerceAtLeast(1e-10) ?: 1e-10
            for (i in field.indices) {
                if (mass[i] <= 1e-10) continue
                val coverage = sqrt(mass[i] / peak)
                field[i] = when (mode) {
                    ScienceField.DENSITY -> coverage
                    ScienceField.TEMPERATURE -> (ln(1 + heat[i] / mass[i] / .000001) / ln(10001.0))
                        .coerceIn(0.0, 1.0) * coverage.coerceIn(.25, 1.0)
                    ScienceField.FLOW -> (heat[i] / mass[i] / .2).coerceIn(0.0, 1.0) * coverage
                    // Ideal-gas proxy: pressure is proportional to internal
                    // energy per cell area. The map shows relative magnitude.
                    ScienceField.GAS_PRESSURE -> sqrt(heat[i] / peakHeat)
                    else -> 0.0
                }
            }
        }else {
            val magnetic=habitats.associateBy{it.id}
            for(y in 0 until n)for(x in 0 until n){
                val px=bounds.left+(x+.5)/n*width;val py=bounds.top+(y+.5)/n*height
                var ax=0.0;var ay=0.0;var bfield=0.0
                for(b in bodies){
                    val dx=b.x-px;val dy=b.y-py;val r2=dx*dx+dy*dy+.0001
                    if(mode==ScienceField.GRAVITY){
                        val a=OrbitMechanics.G*gravity*b.mass/(r2*sqrt(r2));ax+=a*dx;ay+=a*dy
                    }else {
                        val e=magnetic[b.id] ?: continue
                        val r=structureRadius(b).toDouble().coerceAtLeast(.005)
                        bfield+=e.shielding*r*r*r/(r2*sqrt(r2))*sqrt(1+3*dy*dy/r2)
                    }
                }
                field[y*n+x]=if(mode==ScienceField.GRAVITY)ln(1+sqrt(ax*ax+ay*ay)*200) else ln(1+bfield*20)
            }
            val peak=field.maxOrNull()?.coerceAtLeast(.1) ?: .1
            for(i in field.indices)field[i]=(field[i]/peak).coerceIn(0.0,1.0)
        }
        val colors=IntArray(n*n){i->
            val t=field[i].coerceIn(0.0,1.0);val alpha=(t*126).toInt()
            val rgb=when(mode){
                ScienceField.TEMPERATURE->((100+155*t).toInt() shl 16) or ((55+140*t*t).toInt() shl 8) or (190*(1-t)).toInt()
                ScienceField.MAGNETIC->0x65b9a2
                ScienceField.GRAVITY->0x9681dc
                ScienceField.FLOW->0xe5b470
                ScienceField.GAS_PRESSURE->0x5abdd1
                else->0x729ed0
            }
            (alpha shl 24) or rgb
        }
        return FieldFrame(mode,n,colors,bounds.left,bounds.top,bounds.right,bounds.bottom)
    }
}
