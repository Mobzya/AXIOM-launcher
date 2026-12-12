package dev.axiom.launcher

import kotlin.math.*

/** Internal self-gravity of a bound cloud. Small groups use exact reciprocal
 * softened pairs; large groups use a fixed local 8×8 mass grid.
 * No owner-centre spring, fixed silhouette, or additional gravitating mass.
 * The grid is a bounded approximation; cell crossings can produce a small
 * potential discontinuity, reported by the model's energy diagnostic. */
internal class BoundGravity {
    private val side=8
    private val n=side*side
    private val mass=DoubleArray(n)
    private val massSquared=DoubleArray(n)
    private val x=DoubleArray(n);private val y=DoubleArray(n)
    private val ax=DoubleArray(n);private val ay=DoubleArray(n)
    private val occupied=IntArray(n)
    private var cells=IntArray(0)
    private val epsilon=.004
    fun evaluate(p:List<SandGrain>,indices:IntArray,count:Int,g:Double,cx:Double,cy:Double,
        radius:Double,fx:DoubleArray?=null,fy:DoubleArray?=null):Double {
        if(count<2)return 0.0
        if(count<=48) {
            var energy=0.0
            for(a in 0 until count)for(b in a+1 until count) {
                val i=indices[a];val j=indices[b]
                val u=p[i];val v=p[j]
                val dx=(v.x-u.x).toDouble();val dy=(v.y-u.y).toDouble()
                val r2=dx*dx+dy*dy+epsilon*epsilon;val r=sqrt(r2)
                val f=g/(r2*r)
                if(fx!=null && fy!=null) {
                    fx[i]+=f*v.mass*dx;fy[i]+=f*v.mass*dy
                    fx[j]-=f*u.mass*dx;fy[j]-=f*u.mass*dy
                }
                energy-=g*u.mass*v.mass/r
            }
            return energy
        }
        if(cells.size<count)cells=IntArray(count+128)
        mass.fill(0.0);massSquared.fill(0.0);x.fill(0.0);y.fill(0.0);ax.fill(0.0);ay.fill(0.0)
        var used=0
        // Cover the whole current cloud, not a prescribed planet outline.
        var span=radius.coerceAtLeast(.008)
        for(i in 0 until count) {
            val u=p[indices[i]]
            span=max(span,max(abs(u.x-cx),abs(u.y-cy)))
        }
        val step=2.00001*span/side
        for(i in 0 until count) {
            val u=p[indices[i]]
            val a=((u.x-cx+span)/step).toInt().coerceIn(0,side-1)
            val b=((u.y-cy+span)/step).toInt().coerceIn(0,side-1)
            val k=b*side+a;cells[i]=k
            val m=u.mass.toDouble()
            if(mass[k]==0.0)occupied[used++]=k
            mass[k]+=m;massSquared[k]+=m*m;x[k]+=m*u.x;y[k]+=m*u.y
        }
        for(i in 0 until used){val k=occupied[i];x[k]/=mass[k];y[k]/=mass[k]}
        val local=sqrt(epsilon*epsilon+step*step*.25)
        var energy=0.0
        for(i in 0 until used) {
            val a=occupied[i]
            energy-=g*(mass[a]*mass[a]-massSquared[a])/(2*local)
            for(j in i+1 until used) {
                val b=occupied[j];val dx=x[b]-x[a];val dy=y[b]-y[a]
                val r2=dx*dx+dy*dy+epsilon*epsilon;val r=sqrt(r2)
                val f=g/(r2*r)
                ax[a]+=f*mass[b]*dx;ay[a]+=f*mass[b]*dy
                ax[b]-=f*mass[a]*dx;ay[b]-=f*mass[a]*dy
                energy-=g*mass[a]*mass[b]/r
            }
        }
        for(i in 0 until count) {
            val index=indices[i];val u=p[index];val k=cells[i]
            val dx=u.x-x[k];val dy=u.y-y[k]
            val stiffness=g*mass[k]/(local*local*local)
            if(fx!=null && fy!=null){fx[index]+=ax[k]-stiffness*dx;fy[index]+=ay[k]-stiffness*dy}
            energy+=.5*u.mass*stiffness*(dx*dx+dy*dy)
        }
        return energy
    }
}
