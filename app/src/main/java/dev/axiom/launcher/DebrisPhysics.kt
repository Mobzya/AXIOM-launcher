package dev.axiom.launcher

import kotlin.math.*

/** Mutual gravity for unowned debris. Existing owner/particle force remains
 * authoritative for bound objects. A bounded grid aggregates only loose
 * matter; each cell pair exchanges equal/opposite force at its COM.
 * This is a conservative-in-cell approximation, not an exact N-body tree. */
internal class DebrisGravity {
    private val side=12
    private val n=side*side
    private val mass=DoubleArray(n)
    private val x=DoubleArray(n);private val y=DoubleArray(n)
    private val ax=DoubleArray(n);private val ay=DoubleArray(n)
    private val occupied=IntArray(n)
    private fun cell(p:SandGrain):Int {
        val ix=((p.x+1f)*4f).toInt().coerceIn(0,side-1)
        val iy=((p.y+1f)*4f).toInt().coerceIn(0,side-1)
        return iy*side+ix
    }
    fun evaluate(grains:List<SandGrain>,g:Double,fx:DoubleArray?=null,fy:DoubleArray?=null):Double {
        mass.fill(0.0);x.fill(0.0);y.fill(0.0);ax.fill(0.0);ay.fill(0.0)
        var count=0
        for(p in grains)if(p.owner<0) {
            val k=cell(p);val m=p.mass.toDouble()
            if(mass[k]==0.0)occupied[count++]=k
            mass[k]+=m;x[k]+=m*p.x;y[k]+=m*p.y
        }
        if(count==0)return 0.0
        var energy=0.0
        for(i in 0 until count){val k=occupied[i];x[k]/=mass[k];y[k]/=mass[k]}
        val soft2=.045*.045
        for(i in 0 until count) {
            val a=occupied[i]
            for(j in i+1 until count) {
                val b=occupied[j];val dx=x[b]-x[a];val dy=y[b]-y[a]
                val r2=dx*dx+dy*dy+soft2;val d=sqrt(r2)
                val f=g/(r2*d)
                ax[a]+=f*mass[b]*dx;ay[a]+=f*mass[b]*dy
                ax[b]-=f*mass[a]*dx;ay[b]-=f*mass[a]*dy
                energy-=g*mass[a]*mass[b]/d
            }
        }
        // Finite smooth inward force inside a cell, matching the local
        // harmonic approximation to softened gravity about the cell COM.
        for(i in grains.indices) {
            val p=grains[i];if(p.owner>=0)continue
            val k=cell(p);val dx=p.x-x[k];val dy=p.y-y[k]
            val stiffness=g*mass[k]/(.125*.125*.125)
            if(fx!=null && fy!=null){fx[i]+=ax[k]-stiffness*dx;fy[i]+=ay[k]-stiffness*dy}
            energy+=.5*p.mass*stiffness*(dx*dx+dy*dy)
        }
        return energy
    }
}

/** Finite thermal work between nearby gas packets. Central impulses preserve
 * linear/angular momentum; the increase in relative kinetic energy is
 * paid from the two packets' heat. No force or temperature is invented. */
internal fun gasPressure(a:SandGrain,b:SandGrain,dt:Double) {
    if(!a.material.gas && !b.material.gas)return
    val dx=(b.x-a.x).toDouble();val dy=(b.y-a.y).toDouble()
    val d=hypot(dx,dy);if(d<1e-8 || d>=.006)return
    val nx=dx/d;val ny=dy/d
    val v=(b.vx-a.vx)*nx+(b.vy-a.vy)*ny
    if(v<0)return // closing pairs already exchange momentum in the contact solver
    val availableA=if(a.material.gas)a.heat else 0.0
    val availableB=if(b.material.gas)b.heat else 0.0
    val total=availableA+availableB
    if(total<=1e-15)return
    val energy=total*(.018*dt*(1-d/.006)).coerceIn(0.0,.01)
    val inv=1.0/a.mass+1.0/b.mass
    val j=2*energy/(sqrt(v*v+2*energy*inv)+v)
    a.vx=(a.vx-j*nx/a.mass).toFloat();a.vy=(a.vy-j*ny/a.mass).toFloat()
    b.vx=(b.vx+j*nx/b.mass).toFloat();b.vy=(b.vy+j*ny/b.mass).toFloat()
    a.heat=(a.heat-energy*availableA/total).coerceAtLeast(0.0)
    b.heat=(b.heat-energy*availableB/total).coerceAtLeast(0.0)
}
