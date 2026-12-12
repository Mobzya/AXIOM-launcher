package dev.axiom.launcher

import kotlin.math.*

/** Independent free-matter gravity. Tight bounding boxes are used only to
 * decide whether to open a node: force depends on the target position, not
 * on its grid cell. Small leaves use exact softened interactions.
 * The far-field approximation is balanced for net force and torque. */
internal class FreeMatterGravity(private val epsilon:Double=.045,private val theta:Double=.5) {
    private var order=IntArray(0)
    private var rank=IntArray(0)
    private var lo=IntArray(0);private var hi=IntArray(0)
    private var child=IntArray(0)
    private var mass=DoubleArray(0);private var cx=DoubleArray(0);private var cy=DoubleArray(0);private var width=DoubleArray(0)
    private var ax=DoubleArray(0);private var ay=DoubleArray(0)
    private var nodes=0
    private var count=0
    private val soft2=epsilon*epsilon
    private fun ensure(n:Int) {
        if(order.size>=n)return
        val capacity=n+128;val nc=2*capacity+8
        order=IntArray(capacity);rank=IntArray(capacity);ax=DoubleArray(capacity);ay=DoubleArray(capacity)
        lo=IntArray(nc);hi=IntArray(nc);child=IntArray(nc*4)
        mass=DoubleArray(nc);cx=DoubleArray(nc);cy=DoubleArray(nc);width=DoubleArray(nc)
    }
    private fun partition(p:List<SandGrain>,start:Int,end:Int,cut:Double,x:Boolean):Int {
        var i=start;var j=end-1
        while(i<=j){
            val a=p[order[i]]
            if((if(x)a.x.toDouble() else a.y.toDouble())<cut)i++ else {
                val k=order[i];order[i]=order[j];order[j--]=k
            }
        }
        return i
    }
    private fun build(p:List<SandGrain>,start:Int,end:Int,depth:Int):Int{
        val n=nodes++;lo[n]=start;hi[n]=end
        for(k in 0..3)child[4*n+k]=-1
        var m=0.0;var x=0.0;var y=0.0
        var xmin=Double.POSITIVE_INFINITY;var ymin=xmin;var xmax=Double.NEGATIVE_INFINITY;var ymax=xmax
        for(i in start until end){
            val a=p[order[i]];val w=a.mass.toDouble();m+=w;x+=w*a.x;y+=w*a.y
            xmin=min(xmin,a.x.toDouble());xmax=max(xmax,a.x.toDouble())
            ymin=min(ymin,a.y.toDouble());ymax=max(ymax,a.y.toDouble())
        }
        mass[n]=m;cx[n]=x/m;cy[n]=y/m;width[n]=max(xmax-xmin,ymax-ymin)
        if(end-start<=12 || depth>=24 || width[n]<1e-8)return n
        val mid=partition(p,start,end,(xmin+xmax)*.5,true)
        val a=partition(p,start,mid,(ymin+ymax)*.5,false)
        val b=partition(p,mid,end,(ymin+ymax)*.5,false)
        if(a>start)child[4*n]=build(p,start,a,depth+1)
        if(mid>a)child[4*n+1]=build(p,a,mid,depth+1)
        if(b>mid)child[4*n+2]=build(p,mid,b,depth+1)
        if(end>b)child[4*n+3]=build(p,b,end,depth+1)
        return n
    }
    private fun visit(p:List<SandGrain>,node:Int,i:Int,g:Double):Double{
        val a=p[i];val dx=cx[node]-a.x;val dy=cy[node]-a.y
        val r2=dx*dx+dy*dy+soft2
        val contains=rank[i] in lo[node] until hi[node]
        val leaf=(0..3).all{child[node*4+it]<0}
        if(!contains && width[node]*width[node]<theta*theta*r2){
            val f=g*mass[node]/(r2*sqrt(r2));ax[i]+=f*dx;ay[i]+=f*dy
            return -g*a.mass*mass[node]/sqrt(r2)
        }
        if(leaf){
            // Near-coincident leaves need no quadratic repeated exact sums.
            // Subtract the target mass from the aggregate, including its COM.
            if(width[node]<1e-8 && hi[node]-lo[node]>12){
                val m=mass[node]-(if(contains)a.mass.toDouble() else 0.0)
                if(m<=0)return 0.0
                val x=dx*mass[node]/m;val y=dy*mass[node]/m
                val d2=x*x+y*y+soft2;val d=sqrt(d2);val f=g*m/(d2*d)
                ax[i]+=f*x;ay[i]+=f*y;return -g*a.mass*m/d
            }
            var e=0.0
            for(k in lo[node] until hi[node]){
                val j=order[k];if(i==j)continue
                val b=p[j];val x=(b.x-a.x).toDouble();val y=(b.y-a.y).toDouble()
                val d2=x*x+y*y+soft2;val d=sqrt(d2);val f=g*b.mass/(d2*d)
                ax[i]+=f*x;ay[i]+=f*y;e-=g*a.mass*b.mass/d
            }
            return e
        }
        var e=0.0
        for(k in 0..3){val c=child[node*4+k];if(c>=0)e+=visit(p,c,i,g)}
        return e
    }
    fun evaluate(p:List<SandGrain>,g:Double,fx:DoubleArray?=null,fy:DoubleArray?=null):Double{
        if(g==0.0 || p.size<2)return 0.0
        ensure(p.size);count=0;nodes=0
        for(i in p.indices)if(p[i].owner<0){order[count++]=i;ax[i]=0.0;ay[i]=0.0}
        if(count<2)return 0.0
        build(p,0,count,0)
        for(k in 0 until count)rank[order[k]]=k
        var energy=0.0;var forceX=0.0;var forceY=0.0
        for(k in 0 until count){
            val i=order[k];energy+=visit(p,0,i,g)
            forceX+=p[i].mass*ax[i];forceY+=p[i].mass*ay[i]
        }
        if(fx!=null && fy!=null){
            val rx=forceX/mass[0];val ry=forceY/mass[0]
            var torque=0.0;var inertia=0.0
            for(k in 0 until count){
                val i=order[k];val a=p[i];val x=a.x-cx[0];val y=a.y-cy[0]
                torque+=a.mass*(x*(ay[i]-ry)-y*(ax[i]-rx));inertia+=a.mass*(x*x+y*y)
            }
            val w=if(inertia>1e-20)torque/inertia else 0.0
            for(k in 0 until count){
                val i=order[k];val a=p[i]
                fx[i]+=ax[i]-rx+w*(a.y-cy[0]);fy[i]+=ay[i]-ry-w*(a.x-cx[0])
            }
        }
        return energy*.5
    }
}
