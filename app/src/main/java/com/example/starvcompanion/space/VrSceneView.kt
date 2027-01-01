package com.example.starvcompanion.space

import android.content.Context
import android.opengl.GLES20 as G
import android.opengl.GLSurfaceView
import android.os.SystemClock
import com.example.starvcompanion.ui.screens.SpaceQuat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

data class VrScene(val orientation:SpaceQuat?=null,val ipdMm:Float=0f,val swap:Boolean=false,val zUp:Boolean=true)
data class VrRenderStats(val width:Int=0,val height:Int=0,val frames:Long=0,val elapsedMs:Long=0,val error:String=""){
    val drawRate:Double get()=if(elapsedMs>0)(frames-1).coerceAtLeast(0)*1000.0/elapsedMs else 0.0
}
class VrSceneView(context:Context):GLSurfaceView(context){
    private val engine=Engine()
    @Volatile private var detached=false
    init{
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8,8,8,8,16,0)
        setRenderer(engine)
        renderMode=RENDERMODE_WHEN_DIRTY
    }
    fun update(scene:VrScene){if(!detached){engine.scene=scene;requestRender()}}
    fun stats()=engine.stats()
    override fun onDetachedFromWindow(){detached=true;super.onDetachedFromWindow()}
    private data class V(val x:Double,val y:Double,val z:Double)
    private data class Mesh(val points:List<V>,val mode:Int,val r:Float,val g:Float,val b:Float)
    private fun grid():List<Mesh>{
        val floor=mutableListOf<V>()
        for(i in -8..8){
            floor.add(V(i.toDouble(),-1.4,-8.0));floor.add(V(i.toDouble(),-1.4,8.0))
            floor.add(V(-8.0,-1.4,i.toDouble()));floor.add(V(8.0,-1.4,i.toDouble()))
        }
        val out=mutableListOf(Mesh(floor,G.GL_LINES,.22f,.32f,.41f))
        fun box(x:Double,y:Double,z:Double,size:Double,r:Float,g:Float,b:Float){
            val h=size/2
            val v=listOf(V(x-h,y-h,z-h),V(x+h,y-h,z-h),V(x+h,y+h,z-h),V(x-h,y+h,z-h),
                V(x-h,y-h,z+h),V(x+h,y-h,z+h),V(x+h,y+h,z+h),V(x-h,y+h,z+h))
            val faces=listOf(intArrayOf(0,1,2,0,2,3),intArrayOf(4,6,5,4,7,6),intArrayOf(0,3,7,0,7,4),
                intArrayOf(1,5,6,1,6,2),intArrayOf(3,2,6,3,6,7),intArrayOf(0,4,5,0,5,1))
            faces.forEachIndexed{i,f->val k=if(i==0)1f else .55f+i*.06f;out.add(Mesh(f.map{v[it]},G.GL_TRIANGLES,r*k,g*k,b*k))}
        }
        box(0.0,0.0,4.0,.75,.2f,.82f,.75f)
        box(-2.0,.25,5.0,.9,.9f,.57f,.24f)
        box(2.0,.3,6.0,1.05,.25f,.55f,.9f)
        box(0.0,0.0,-5.0,.8,.65f,.45f,.85f)
        box(-5.0,0.0,0.0,.85,.45f,.78f,.35f)
        box(5.0,0.0,0.0,.85,.8f,.4f,.5f)
        return out
    }
    private inner class Engine:Renderer{
        @Volatile var scene=VrScene()
        @Volatile private var width=0
        @Volatile private var height=0
        @Volatile private var failure=""
        private val frames=AtomicLong(0)
        private val first=AtomicLong(0)
        private val last=AtomicLong(0)
        private var program=0
        private var pos=-1
        private var color=-1
        private val geometry=grid()
        private val buffer=ByteBuffer.allocateDirect(136*4*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fun stats()=VrRenderStats(width,height,frames.get(),(last.get()-first.get()).coerceAtLeast(0),failure)
        private fun shader(type:Int,code:String):Int{
            val id=G.glCreateShader(type)
            G.glShaderSource(id,code);G.glCompileShader(id)
            val status=IntArray(1);G.glGetShaderiv(id,G.GL_COMPILE_STATUS,status,0)
            if(status[0]==0){val msg=G.glGetShaderInfoLog(id);G.glDeleteShader(id);error(msg)}
            return id
        }
        override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?){
            program=0;failure=""
            try{
                val vs=shader(G.GL_VERTEX_SHADER,"attribute vec4 aPos; void main(){gl_Position=aPos;}")
                val fs=shader(G.GL_FRAGMENT_SHADER,"precision mediump float; uniform vec4 uColor; void main(){gl_FragColor=uColor;}")
                val p=G.glCreateProgram();G.glAttachShader(p,vs);G.glAttachShader(p,fs);G.glLinkProgram(p)
                G.glDeleteShader(vs);G.glDeleteShader(fs)
                val st=IntArray(1);G.glGetProgramiv(p,G.GL_LINK_STATUS,st,0)
                if(st[0]==0){val msg=G.glGetProgramInfoLog(p);G.glDeleteProgram(p);error(msg)}
                program=p;pos=G.glGetAttribLocation(p,"aPos");color=G.glGetUniformLocation(p,"uColor")
                G.glEnable(G.GL_DEPTH_TEST);G.glDepthFunc(G.GL_LEQUAL)
            }catch(e:Exception){failure="GL initialization: "+e.message}
        }
        override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int){width=w;height=h}
        private fun clip(v:V,s:VrScene,eye:Double):FloatArray{
            val q=s.orientation ?: SpaceQuat(1.0,0.0,0.0,0.0)
            val sensor=if(s.zUp)SpaceQuat(0.0,v.x,v.z,v.y)else SpaceQuat(0.0,v.x,v.y,v.z)
            val r=q.inverse()*sensor*q
            val x=r.x-eye;val y=if(s.zUp)r.z else r.y;val z=if(s.zUp)r.y else r.z
            val f=1/tan(PI/8);val near=.08;val far=100.0
            return floatArrayOf((x*f).toFloat(),(y*f*1920.0/1080.0).toFloat(),
                (((far+near)*z-2*far*near)/(far-near)).toFloat(),z.toFloat())
        }
        override fun onDrawFrame(gl:GL10?){
            G.glClearColor(.025f,.045f,.07f,1f);G.glClear(G.GL_COLOR_BUFFER_BIT or G.GL_DEPTH_BUFFER_BIT)
            if(program==0 || width!=3840 || height!=1080)return
            val s=scene
            if(s.orientation==null)return
            G.glUseProgram(program);G.glEnableVertexAttribArray(pos)
            for(slot in 0..1){
                val left=if(s.swap)slot==1 else slot==0
                val eye=(if(left)-1.0 else 1.0)*s.ipdMm.coerceIn(0f,70f)/2000.0
                G.glViewport(slot*1920,0,1920,1080)
                for(m in geometry){
                    buffer.clear();m.points.forEach{buffer.put(clip(it,s,eye))};buffer.flip()
                    G.glVertexAttribPointer(pos,4,G.GL_FLOAT,false,0,buffer)
                    G.glUniform4f(color,m.r,m.g,m.b,1f);G.glDrawArrays(m.mode,0,m.points.size)
                }
            }
            G.glDisableVertexAttribArray(pos)
            val now=SystemClock.elapsedRealtime();first.compareAndSet(0,now);last.set(now);frames.incrementAndGet()
            val err=G.glGetError();if(err!=G.GL_NO_ERROR)failure="GL draw error: "+err
        }
    }
}
