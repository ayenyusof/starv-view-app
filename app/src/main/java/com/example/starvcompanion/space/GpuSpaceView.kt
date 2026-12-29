package com.example.starvcompanion.space

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20 as G
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import com.example.starvcompanion.ui.screens.SpaceState
import com.example.starvcompanion.ui.screens.SpaceQuat
import kotlinx.coroutines.flow.MutableStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicInteger
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

enum class CaptureProfile(val label:String,val longEdge:Int,val fps:Int) {
    POWER("Power saving · 720p class / 30 fps",1280,30),
    BALANCED("Balanced · 1080p class / 30 fps",1920,30),
    HIGH("High · 1080p class / 60 fps",1920,60)
}
data class GpuStats(val captureFps:Double=0.0,val renderFps:Double=0.0,val coalesced:Int=0,
    val avgCaptureFps:Double=0.0,val avgRenderFps:Double=0.0,val totalCapture:Long=0,val totalRender:Long=0,val totalCoalesced:Long=0)
class CaptureTarget(val texture:SurfaceTexture,val surface:Surface) {
    @Volatile var size=Pair(2,2)
    @Volatile var fps=30
}
object GpuCapture {
    val target=MutableStateFlow<CaptureTarget?>(null)
    val stats=MutableStateFlow(GpuStats())
    val error=MutableStateFlow("")
}
class GpuSpaceView(context:Context): GLSurfaceView(context) {
    private val engine=Engine()
    private val main=Handler(Looper.getMainLooper())
    private val delayed=Runnable { requestRender() }
    @Volatile private var disposed=false
    init {
        setEGLContextClientVersion(2)
        setPreserveEGLContextOnPause(true)
        GpuCapture.error.value=""
        setRenderer(engine)
        renderMode=RENDERMODE_WHEN_DIRTY
    }
    fun update(scene:SpaceState) {
        if(engine.scene==scene)return
        engine.scene=scene
        if(!disposed) requestRender()
    }
    override fun onDetachedFromWindow() {
        disposed=true
        main.removeCallbacks(delayed)
        context.stopService(android.content.Intent(context,ScreenCaptureService::class.java))
        queueEvent { engine.release() }
        super.onDetachedFromWindow()
    }
    private inner class Engine:Renderer {
        @Volatile var scene=SpaceState()
        private var target:CaptureTarget?=null
        private var texture=0
        private var videoProgram=0
        private var colorProgram=0
        private var viewportW=1
        private var viewportH=1
        private val signals=AtomicInteger()
        private val transform=FloatArray(16)
        private var lastUpload=0L
        private var imageReady=false
        private var generation=-1
        private var statTime=0L
        private var captureFrames=0
        private var renderedFrames=0
        private var coalesced=0
        private var totalCapture=0L
        private var totalRender=0L
        private var totalCoalesced=0L
        private var sessionStart=0L
        private val vertices=ByteBuffer.allocateDirect(4*4*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        private val uvs=ByteBuffer.allocateDirect(8*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        private fun panelClip(panel:SpacePanel,x:Double,y:Double):FloatArray {
            val p=panel.point(x,y)
            return clip(p.x,p.y,p.z)
        }
        private fun panelQuad(panel:SpacePanel,w:Double,h:Double):FloatBuffer =
            load(panelClip(panel,-w/2,h/2),panelClip(panel,-w/2,-h/2),
                panelClip(panel,w/2,h/2),panelClip(panel,w/2,-h/2))
        private fun drawPanel(panel:SpacePanel,ratio:Double,fit:ContentFit,showVideo:Boolean) {
            val w=panel.width;val h=panel.height
            color(panelQuad(panel,w,h),4,G.GL_TRIANGLE_STRIP,.063f,.13f,.20f)
            if(showVideo && panel.showsContent){
                val image=panelImage(panel,ratio,fit)
                val buf=panelQuad(panel,image.width,image.height)
                G.glUseProgram(videoProgram)
                val pos=G.glGetAttribLocation(videoProgram,"aPos");val uv=G.glGetAttribLocation(videoProgram,"aUv")
                G.glEnableVertexAttribArray(pos);G.glVertexAttribPointer(pos,4,G.GL_FLOAT,false,0,buf)
                uvs.clear()
                uvs.put(floatArrayOf(image.u0,image.v1,image.u0,image.v0,image.u1,image.v1,image.u1,image.v0))
                uvs.flip()
                G.glEnableVertexAttribArray(uv);G.glVertexAttribPointer(uv,2,G.GL_FLOAT,false,0,uvs)
                G.glUniformMatrix4fv(G.glGetUniformLocation(videoProgram,"uTransform"),1,false,transform,0)
                G.glActiveTexture(G.GL_TEXTURE0);G.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture)
                G.glUniform1i(G.glGetUniformLocation(videoProgram,"uTex"),0)
                G.glDrawArrays(G.GL_TRIANGLE_STRIP,0,4)
                G.glDisableVertexAttribArray(pos);G.glDisableVertexAttribArray(uv)
            } else {
                for(i in 1..7){
                    val y=h/2-i*h/8;val x=-w/2+i*w/8
                    color(load(panelClip(panel,-w/2,y),panelClip(panel,w/2,y)),2,G.GL_LINES,.3f,.5f,.65f)
                    color(load(panelClip(panel,x,-h/2),panelClip(panel,x,h/2)),2,G.GL_LINES,.3f,.5f,.65f)
                }
            }
            color(load(panelClip(panel,-w/2,h/2),panelClip(panel,-w/2,-h/2),
                panelClip(panel,w/2,-h/2),panelClip(panel,w/2,h/2)),4,G.GL_LINE_LOOP,.48f,.74f,.98f)
        }
        override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?) {
            if(disposed)return
            release()
            try {
                val extension=G.glGetString(G.GL_EXTENSIONS) ?: ""
                check(extension.contains("GL_OES_EGL_image_external")){"External texture extension missing"}
                val ids=IntArray(1)
                G.glGenTextures(1,ids,0);texture=ids[0]
                G.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture)
                G.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,G.GL_TEXTURE_MIN_FILTER,G.GL_LINEAR)
                G.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,G.GL_TEXTURE_MAG_FILTER,G.GL_LINEAR)
                G.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,G.GL_TEXTURE_WRAP_S,G.GL_CLAMP_TO_EDGE)
                G.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,G.GL_TEXTURE_WRAP_T,G.GL_CLAMP_TO_EDGE)
                videoProgram=program(
                    "attribute vec4 aPos; attribute vec2 aUv; uniform mat4 uTransform; varying vec2 vUv; void main(){ gl_Position=aPos; vUv=(uTransform*vec4(aUv,0.0,1.0)).xy; }",
                    "#extension GL_OES_EGL_image_external : require\nprecision mediump float; uniform samplerExternalOES uTex; varying vec2 vUv; void main(){gl_FragColor=texture2D(uTex,vUv);}")
                colorProgram=program("attribute vec4 aPos; void main(){gl_Position=aPos;}",
                    "precision mediump float; uniform vec4 uColor; void main(){gl_FragColor=uColor;}")
                val st=SurfaceTexture(texture)
                st.setOnFrameAvailableListener({
                    if(!disposed) { signals.incrementAndGet();requestRender() }
                },main)
                target=CaptureTarget(st,Surface(st)).also { GpuCapture.target.value=it }
                imageReady=false;statTime=SystemClock.elapsedRealtime()
                GpuCapture.error.value=""
            } catch(e:Exception) {
                release()
                GpuCapture.error.value="GPU initialization failed: "+e.message
            }
        }
        override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int) {
            viewportW=w.coerceAtLeast(1);viewportH=h.coerceAtLeast(1)
            G.glViewport(0,0,viewportW,viewportH)
        }
        private fun shader(type:Int,source:String):Int {
            val id=G.glCreateShader(type);G.glShaderSource(id,source);G.glCompileShader(id)
            val ok=IntArray(1);G.glGetShaderiv(id,G.GL_COMPILE_STATUS,ok,0)
            check(ok[0]!=0){G.glGetShaderInfoLog(id)}
            return id
        }
        private fun program(v:String,f:String):Int {
            val vs=shader(G.GL_VERTEX_SHADER,v);val fs=shader(G.GL_FRAGMENT_SHADER,f)
            val p=G.glCreateProgram();G.glAttachShader(p,vs);G.glAttachShader(p,fs);G.glLinkProgram(p)
            val ok=IntArray(1);G.glGetProgramiv(p,G.GL_LINK_STATUS,ok,0)
            G.glDeleteShader(vs);G.glDeleteShader(fs)
            check(ok[0]!=0){G.glGetProgramInfoLog(p)}
            return p
        }
        private fun clip(x:Double,y:Double,z:Double):FloatArray {
            val s=scene
            var px=x;var py=y;var pz=z
            val q=s.orientation
            if(!s.follow && q!=null){
                val v=if(s.zUp)SpaceQuat(0.0,x,z,y) else SpaceQuat(0.0,x,y,z)
                val r=q.inverse()*v*q
                px=r.x;py=if(s.zUp)r.z else r.y;pz=if(s.zUp)r.y else r.z
            } else if(!s.follow) {
                val a=-s.yaw*PI/180;val b=-s.pitch*PI/180;val c=-s.roll*PI/180
                val x1=cos(a)*x+sin(a)*z;val z1=-sin(a)*x+cos(a)*z
                val y2=cos(b)*y-sin(b)*z1;pz=sin(b)*y+cos(b)*z1
                px=cos(c)*x1-sin(c)*y2;py=sin(c)*x1+cos(c)*y2
            }
            val f=1/tan(PI/8)
            val near=0.08;val far=100.0
            return floatArrayOf((px*f).toFloat(),(py*f*viewportW/viewportH).toFloat(),
                (((far+near)*pz-2*far*near)/(far-near)).toFloat(),pz.toFloat())
        }
        private fun load(vararg points:FloatArray):FloatBuffer {
            vertices.clear();points.forEach { vertices.put(it) };vertices.flip();return vertices
        }
        private fun color(points:FloatBuffer,count:Int,mode:Int,r:Float,g:Float,b:Float) {
            G.glUseProgram(colorProgram)
            val pos=G.glGetAttribLocation(colorProgram,"aPos")
            G.glEnableVertexAttribArray(pos);G.glVertexAttribPointer(pos,4,G.GL_FLOAT,false,0,points)
            G.glUniform4f(G.glGetUniformLocation(colorProgram,"uColor"),r,g,b,1f)
            G.glDrawArrays(mode,0,count);G.glDisableVertexAttribArray(pos)
        }
        override fun onDrawFrame(gl:GL10?) {
            G.glClearColor(0f,0f,0f,1f);G.glClear(G.GL_COLOR_BUFFER_BIT)
            val t=target ?: return
            if(disposed || videoProgram==0 || colorProgram==0)return
            val now=SystemClock.elapsedRealtime()
            val active=ScreenCaptureService.active.value
            if(generation!=ScreenCaptureService.generation) {
                generation=ScreenCaptureService.generation
                imageReady=false;captureFrames=0;renderedFrames=0;coalesced=0;statTime=now;lastUpload=0
                totalCapture=0;totalRender=0;totalCoalesced=0;sessionStart=now;GpuCapture.stats.value=GpuStats()
            }
            if(!active)imageReady=false
            val period=(1000.0/t.fps).toLong().coerceAtLeast(1)
            if(signals.get()>0){
                if(now-lastUpload>=period){
                    val n=signals.getAndSet(0)
                    try {
                        t.texture.updateTexImage();t.texture.getTransformMatrix(transform)
                        imageReady=active;lastUpload=now
                        if(active){captureFrames++;totalCapture++;coalesced+=(n-1).coerceAtLeast(0);totalCoalesced+=(n-1).coerceAtLeast(0).toLong()}
                    } catch(e:Exception) {
                        GpuCapture.error.value="Texture update failed: "+e.javaClass.simpleName
                        imageReady=false
                    }
                } else {
                    main.removeCallbacks(delayed);main.postDelayed(delayed,(period-(now-lastUpload)).coerceAtLeast(1))
                }
            }
            val s=scene
            if(s.grid) {
                for(i in -12..12) color(load(clip(i*.5,-1.0,.2),clip(i*.5,-1.0,8.0)),2,G.GL_LINES,.15f,.20f,.25f)
                for(i in 1..16) color(load(clip(-6.0,-1.0,i*.5),clip(6.0,-1.0,i*.5)),2,G.GL_LINES,.15f,.20f,.25f)
            }
            val ratio=t.size.first.toDouble()/t.size.second.coerceAtLeast(1)
            spacePanels(s.layout,s.width.toDouble(),s.distance.toDouble(),s.panelGap.toDouble(),s.sideMirrors)
                .forEach { drawPanel(it,ratio,s.contentFit,imageReady && active) }
            if(active){renderedFrames++;totalRender++}
            if(active && now-statTime>=1000){
                val dt=(now-statTime)/1000.0
                val totalDt=((now-sessionStart)/1000.0).coerceAtLeast(.001)
                GpuCapture.stats.value=GpuStats(captureFrames/dt,renderedFrames/dt,coalesced,totalCapture/totalDt,totalRender/totalDt,totalCapture,totalRender,totalCoalesced)
                statTime=now;captureFrames=0;renderedFrames=0;coalesced=0
            }
        }
        fun release() {
            val t=target
            if(t!=null) {
                if(GpuCapture.target.value===t)GpuCapture.target.value=null
                runCatching{t.texture.setOnFrameAvailableListener(null)}
                runCatching{t.surface.release()};runCatching{t.texture.release()}
            }
            target=null;signals.set(0);imageReady=false
            // GL objects are freed by EGL context destruction; avoid deleting stale names after context loss.
            texture=0;videoProgram=0;colorProgram=0
        }
    }
}
