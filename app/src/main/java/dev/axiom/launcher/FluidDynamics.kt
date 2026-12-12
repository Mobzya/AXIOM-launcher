package dev.axiom.launcher

import kotlin.math.*

/** Reduced SPH: compact-support density kernel, symmetric pressure impulses
 * and radial artificial viscosity. Heat pays for mechanical work. Existing
 * KDK gravity and swept solid contacts remain authoritative. */
internal class FluidDynamics {
    private val h=.014
    private val head=IntArray(16384)
    private var next=IntArray(0)
    private var ix=IntArray(0);private var iy=IntArray(0)
    private var density=DoubleArray(0)
    private var active=IntArray(0)
    private fun fluid(p:SandGrain)=p.material.gas || p.material==MatterMaterial.WATER || p.material==MatterMaterial.MAGMA
    private fun hash(x:Int,y:Int)=((x*73856093) xor (y*19349663)) and (head.size-1)
    private fun kernel(r:Double):Double {val q=(1-r/h).coerceIn(0.0,1.0);return q*q*q}
    fun step(p:List<SandGrain>,dt:Double) {
        if(p.isEmpty() || dt<=0)return
        if(next.size<p.size){val n=p.size+128;next=IntArray(n);ix=IntArray(n);iy=IntArray(n);density=DoubleArray(n);active=IntArray(n)}
        head.fill(-1);var count=0
        for(i in p.indices){
            val a=p[i]
            if(!fluid(a))continue
            val x=floor(a.x/h).toInt();val y=floor(a.y/h).toInt()
            ix[i]=x;iy[i]=y;val k=hash(x,y);next[i]=head[k];head[k]=i
            density[i]=a.mass.toDouble();active[count++]=i
        }
        // All pairs visited once for density; capped per particle under extreme
        // overlap. This is a bounded numerical approximation, not exact SPH.
        fun pairs(action:(Int,Int,Double,Double,Double)->Unit) {
            for(k in 0 until count){
                val i=active[k];val a=p[i];var visits=0
                loop@ for(dy in -1..1)for(dx in -1..1){
                    val x=ix[i]+dx;val y=iy[i]+dy
                    var j=head[hash(x,y)]
                    while(j>=0){
                        val b=j;j=next[j]
                        if(b<=i)break
                        if(++visits>96)break@loop
                        if(ix[b]!=x || iy[b]!=y)continue
                        val rx=(p[b].x-a.x).toDouble();val ry=(p[b].y-a.y).toDouble()
                        val r2=rx*rx+ry*ry
                        if(r2>1e-14 && r2<h*h)action(i,b,rx,ry,sqrt(r2))
                    }
                }
            }
        }
        pairs{i,j,_,_,r->val w=kernel(r);density[i]+=p[j].mass*w;density[j]+=p[i].mass*w}
        pairs{i,j,dx,dy,r->
            val a=p[i];val b=p[j];val nx=dx/r;val ny=dy/r
            val inv=1.0/a.mass+1.0/b.mass
            val v=(b.vx-a.vx)*nx+(b.vy-a.vy)*ny
            val w=kernel(r)
            // Compression damping is paid back as heat.
            val damp=if(v<0)(.7*dt*w).coerceIn(0.0,.2) else 0.0
            val visc=-v*damp/inv
            val loss=.5*v*v*(2*damp-damp*damp)/inv
            val v1=v+visc*inv
            val ea=a.heat;val eb=b.heat;val available=ea+eb+loss
            val compression=(density[i]/a.mass+density[j]/b.mass-2).coerceIn(0.0,20.0)
            val work=available*(dt*.022*(1+compression*.2)*w).coerceIn(0.0,.008)
            // Solve kinetic energy change exactly for the separating impulse.
            val pressure=if(work>0 && v1>=0)2*work/(sqrt(v1*v1+2*work*inv)+v1)
                else if(v1<0) min(-v1*.12/inv,available*dt*.04/(abs(v1)+1e-9)) else 0.0
            val delta=v1*pressure+.5*inv*pressure*pressure
            val impulse=visc+pressure
            a.vx=(a.vx-impulse*nx/a.mass).toFloat();a.vy=(a.vy-impulse*ny/a.mass).toFloat()
            b.vx=(b.vx+impulse*nx/b.mass).toFloat();b.vy=(b.vy+impulse*ny/b.mass).toFloat()
            val remaining=(available-delta).coerceAtLeast(0.0)
            val fraction=if(ea+eb>0)ea/(ea+eb) else .5
            a.heat=remaining*fraction;b.heat=remaining*(1-fraction)
        }
    }
}
