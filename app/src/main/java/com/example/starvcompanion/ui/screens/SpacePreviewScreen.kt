package com.example.starvcompanion.ui.screens

import android.app.Presentation
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.graphics.Matrix
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.starvcompanion.space.ScreenCaptureService
import com.example.starvcompanion.space.CapturedFrame
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.starvcompanion.settings.tr
import com.example.starvcompanion.glasses.GlassesServiceHolder
import com.example.starvcompanion.glasses.ImuPose
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CancellationException
import kotlin.math.*

private data class SpaceState(val yaw: Float = 0f, val pitch: Float = 0f, val roll: Float = 0f,
    val distance: Float = 2.5f, val width: Float = 1.5f, val follow: Boolean = false, val grid: Boolean = true, val orientation: SpaceQuat? = null, val zUp: Boolean = true)

private data class SpaceQuat(val w: Double,val x: Double,val y: Double,val z: Double) {
    operator fun times(q: SpaceQuat)=SpaceQuat(w*q.w-x*q.x-y*q.y-z*q.z,
        w*q.x+x*q.w+y*q.z-z*q.y,w*q.y-x*q.z+y*q.w+z*q.x,w*q.z+x*q.y-y*q.x+z*q.w)
    fun inverse()=SpaceQuat(w,-x,-y,-z)
}
private fun ImuPose.quaternion()=SpaceQuat(qw,qx,qy,qz)

private class SpaceView(context: Context) : View(context) {
    var scene = SpaceState()
        set(value) { field = value; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var showCapture = false
    private fun screenFrame(canvas: Canvas, frame: CapturedFrame, w: Double, h: Double, z: Double): Boolean {
        val ratio=frame.width.toDouble()/frame.height
        val fitW=min(w,h*ratio);val fitH=fitW/ratio
        val corners=listOf(Point(-fitW/2,fitH/2,z),Point(fitW/2,fitH/2,z),
            Point(fitW/2,-fitH/2,z),Point(-fitW/2,-fitH/2,z)).map { project(it) ?: return false }
        val src=floatArrayOf(0f,0f,frame.width.toFloat(),0f,frame.width.toFloat(),frame.height.toFloat(),0f,frame.height.toFloat())
        val dst=corners.flatMap { listOf(it.x,it.y) }.toFloatArray()
        val matrix=Matrix()
        if(!matrix.setPolyToPoly(src,0,dst,0,4))return false
        val clip=Path().apply { moveTo(corners[0].x,corners[0].y);corners.drop(1).forEach{lineTo(it.x,it.y)};close() }
        canvas.save()
        canvas.clipPath(clip)
        paint.style=Paint.Style.FILL
        paint.color=Color.WHITE
        paint.isFilterBitmap=true
        canvas.drawBitmap(frame.bitmap,matrix,paint)
        canvas.restore()
        return true
    }
    private data class Point(val x: Double, val y: Double, val z: Double)
    private fun rad(v: Float) = v.toDouble() * PI / 180.0
    private fun project(p: Point): android.graphics.PointF? {
        // Camera looks along +Z. Invert the simulated camera rotation.
        val orientation = scene.orientation
        if (orientation != null && !scene.follow) {
            // Provisional sensor-to-render mapping. Z-up: sensor x=right, y=forward, z=up.
            val v = if (scene.zUp) SpaceQuat(0.0,p.x,p.z,p.y) else SpaceQuat(0.0,p.x,p.y,p.z)
            val r = orientation.inverse()*v*orientation
            val px=r.x; val py=if(scene.zUp) r.z else r.y; val pz=if(scene.zUp) r.y else r.z
            if(pz<=0.08) return null
            val focal=width/(2.0*tan(PI/8.0))
            return android.graphics.PointF((width/2.0+focal*px/pz).toFloat(),(height/2.0-focal*py/pz).toFloat())
        }
        val a = if (scene.follow) 0.0 else -rad(scene.yaw)
        val b = if (scene.follow) 0.0 else -rad(scene.pitch)
        val c = if (scene.follow) 0.0 else -rad(scene.roll)
        val x1 = cos(a)*p.x + sin(a)*p.z
        val z1 = -sin(a)*p.x + cos(a)*p.z
        val y2 = cos(b)*p.y - sin(b)*z1
        val z2 = sin(b)*p.y + cos(b)*z1
        val x3 = cos(c)*x1 - sin(c)*y2
        val y3 = sin(c)*x1 + cos(c)*y2
        if (z2 <= 0.08) return null
        val focal = width / (2.0*tan(PI/8.0))
        return android.graphics.PointF((width/2.0+focal*x3/z2).toFloat(),(height/2.0-focal*y3/z2).toFloat())
    }
    private fun line(canvas: Canvas,a: Point,b: Point,color: Int,stroke: Float=1f) {
        val x=project(a) ?: return; val y=project(b) ?: return
        paint.color=color; paint.strokeWidth=stroke; paint.style=Paint.Style.STROKE
        canvas.drawLine(x.x,x.y,y.x,y.y,paint)
    }
    private fun quad(canvas: Canvas, x0: Double,y0: Double,x1: Double,y1: Double,z: Double,color: Int,outline: Boolean=false) {
        val points=listOf(Point(x0,y0,z),Point(x1,y0,z),Point(x1,y1,z),Point(x0,y1,z)).map { project(it) ?: return }
        val path=Path().apply {
            moveTo(points[0].x,points[0].y)
            points.drop(1).forEach { lineTo(it.x,it.y) }
            close()
        }
        paint.color=color; paint.style=if(outline) Paint.Style.STROKE else Paint.Style.FILL
        paint.strokeWidth=2f
        canvas.drawPath(path,paint)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        if (width==0 || height==0) return
        if(scene.grid) {
            for(i in -12..12) {
                line(canvas,Point(i*0.5,-1.0,0.2),Point(i*0.5,-1.0,8.0),0xff263341.toInt())
            }
            for(i in 1..16) {
                line(canvas,Point(-6.0,-1.0,i*0.5),Point(6.0,-1.0,i*0.5),0xff263341.toInt())
            }
        }
        val w=scene.width.toDouble();val h=w*9/16;val z=scene.distance.toDouble()
        quad(canvas,-w/2,-h/2,w/2,h/2,z,0xff102233.toInt())
        quad(canvas,-w/2,-h/2,w/2,h/2,z,0xff7bbefc.toInt(),true)
        val captured=if(showCapture)ScreenCaptureService.frame.value else null
        if(captured==null || !screenFrame(canvas,captured,w,h,z)) {
        quad(canvas,-w/2,h*0.34,w/2,h/2,z,0xff285b8d.toInt())
        for(i in 1..7) {
            val y=h/2-i*h/8
            line(canvas,Point(-w/2,y,z),Point(w/2,y,z),0xff344a5d.toInt())
        }
        for(i in 1..7) {
            val x=-w/2+i*w/8
            line(canvas,Point(x,-h/2,z),Point(x,h/2,z),0xff344a5d.toInt())
        }
        quad(canvas,-w*0.17,-h*0.17,w*0.17,h*0.17,z,0xff5194c9.toInt(),true)
        }
        paint.style=Paint.Style.STROKE;paint.color=0xffdddddd.toInt();paint.strokeWidth=1.5f
        val cx=width/2f;val cy=height/2f;val r=max(4f,width/160f)
        canvas.drawLine(cx-r,cy,cx+r,cy,paint);canvas.drawLine(cx,cy-r,cx,cy+r,paint)
    }
}

private class SpacePresentation(context: Context, display: Display, initial: SpaceState) : Presentation(context,display) {
    private var initialScene=initial
    private var renderer: SpaceView?=null
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        renderer=SpaceView(context).also { it.showCapture=true;it.scene=initialScene;setContentView(it) }
    }
    fun update(scene: SpaceState) { initialScene=scene;renderer?.scene=scene }
    fun refreshFrame() { renderer?.invalidate() }
}

@Composable
fun SpacePreviewScreen(onBack: () -> Unit) {
    val context=LocalContext.current
    val manager=remember(context){context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager}
    fun displays()=manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        .filter { it.displayId!=Display.DEFAULT_DISPLAY && it.displayId!=ScreenCaptureService.captureDisplayId &&
            it.name!="StarV local capture" && it.isValid }
    var available by remember { mutableStateOf(displays()) }
    var scene by remember { mutableStateOf(SpaceState()) }
    var presentation by remember { mutableStateOf<SpacePresentation?>(null) }
    var status by remember { mutableStateOf("") }
    val scope=rememberCoroutineScope()
    var trackingJob by remember { mutableStateOf<Job?>(null) }
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf("") }
    var needsReconnect by remember { mutableStateOf(false) }
    var stopSignal by remember { mutableStateOf(java.util.concurrent.atomic.AtomicBoolean(false)) }
    val captureActive by ScreenCaptureService.active.collectAsState()
    val captureStatus by ScreenCaptureService.status.collectAsState()
    val frame by ScreenCaptureService.frame.collectAsState()
    var awaitingConsent by remember { mutableStateOf(false) }
    var wasSharing by remember { mutableStateOf(false) }
    fun stopCapture() {
        context.stopService(Intent(context,ScreenCaptureService::class.java))
    }
    val consent=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        awaitingConsent=false
        if(result.resultCode==Activity.RESULT_OK && result.data!=null && presentation!=null) {
            try {
                ContextCompat.startForegroundService(context,Intent(context,ScreenCaptureService::class.java)
                    .setAction(ScreenCaptureService.START).putExtra(ScreenCaptureService.RESULT,result.resultCode)
                    .putExtra(ScreenCaptureService.DATA,result.data))
            } catch(e:Exception) { status="Capture start failed: "+e.javaClass.simpleName }
        } else status="Screen sharing not started"
    }
    LaunchedEffect(captureActive) {
        if(captureActive)wasSharing=true
        else if(wasSharing) { wasSharing=false;stopSignal.set(true) }
    }
    LaunchedEffect(frame) { presentation?.refreshFrame() }
    val poseFlow=remember { MutableStateFlow<ImuPose?>(null) }
    val pose by poseFlow.collectAsState()
    var origin by remember { mutableStateOf<SpaceQuat?>(null) }
    LaunchedEffect(pose,running) {
        val p=pose
        if(running && p?.ready==true) {
            if(origin==null) origin=p.quaternion()
            scene=scene.copy(orientation=origin!!.inverse()*p.quaternion())
        }
    }
    DisposableEffect(manager) {
        val listener=object:DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId:Int){available=displays()}
            override fun onDisplayRemoved(displayId:Int){available=displays(); if(presentation?.display?.displayId==displayId) trackingJob?.cancel()}
            override fun onDisplayChanged(displayId:Int){available=displays()}
        }
        manager.registerDisplayListener(listener,Handler(Looper.getMainLooper()))
        onDispose { trackingJob?.cancel();stopCapture();manager.unregisterDisplayListener(listener);presentation?.dismiss() }
    }
    SideEffect { presentation?.update(scene) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick=onBack){Text(tr("Назад","Back","Kembali"))}
        Text("StarV Space v1.5 — Screen Mirroring",style=MaterialTheme.typography.headlineSmall)
        Text(tr("Эксперимент: захват экрана с разрешения Android, до 60 секунд отслеживания.",
            "Experimental local screen sharing: up to 60 seconds tracking. Use seated. Stop if uncomfortable. Protected content may be black.",
            "Perkongsian skrin tempatan eksperimen: penjejakan sehingga 60 saat. Uji sambil duduk. Henti jika tidak selesa. Kandungan dilindungi mungkin hitam."))
        AndroidView(factory={SpaceView(it)},update={it.scene=scene},
            modifier=Modifier.fillMaxWidth().aspectRatio(16f/9f))
        Text(tr("Внешние дисплеи","External displays","Paparan luaran")+": "+available.size)
        OutlinedButton(onClick={available=displays()}){Text(tr("Обновить","Rescan displays","Imbas semula paparan"))}
        if(available.isEmpty()) Text(tr("Нет доступного дисплея Presentation.",
            "No independent Presentation display detected. Mirroring alone may still work.",
            "Tiada paparan Presentation bebas dikesan. Mirroring biasa mungkin masih berfungsi."))
        available.forEach { display ->
            Button(enabled=!running,onClick={
                presentation?.dismiss()
                presentation=null
                try {
                    val p=SpacePresentation(context,display,scene)
                    p.setOnDismissListener { if(presentation===p){stopSignal.set(true);stopCapture();presentation=null;status="Presentation closed"} }
                    p.show()
                    presentation=p
                    status="Presentation active: display "+display.displayId
                } catch(e:Exception){status="Presentation unavailable: "+e.javaClass.simpleName}
            },modifier=Modifier.fillMaxWidth()){
                Text(display.name+" · "+display.mode.physicalWidth+" × "+display.mode.physicalHeight)
            }
        }
        if(status.isNotEmpty())Text(status)
        if(presentation!=null)OutlinedButton(onClick={stopSignal.set(true);stopCapture();presentation?.dismiss();presentation=null;status="Presentation closed"}){
            Text(tr("Закрыть дисплей","Stop external preview","Henti paparan luaran"))
        }
        Text("Screen capture: "+captureStatus)
        Button(enabled=presentation!=null && !captureActive && !awaitingConsent && !running,onClick={
            try {
                val pm=context.getSystemService(MediaProjectionManager::class.java)
                awaitingConsent=true
                consent.launch(pm.createScreenCaptureIntent())
            } catch(e:Exception) { awaitingConsent=false;status="Consent failed: "+e.javaClass.simpleName }
        }) { Text("Share Android screen") }
        if(captureActive) {
            Text("Local preview · "+(frame?.let { "${it.width} × ${it.height}" } ?: "Waiting for frame"))
            OutlinedButton(onClick={stopSignal.set(true);stopCapture()}) { Text("Stop screen sharing") }
        }
        Button(enabled=!running && !needsReconnect && presentation!=null,onClick={
            running=true
            stopSignal=java.util.concurrent.atomic.AtomicBoolean(false)
            val signal=stopSignal
            report=""
            origin=null
            poseFlow.value=null
            scene=scene.copy(yaw=0f,pitch=0f,roll=0f,orientation=null)
            trackingJob=scope.launch {
                try {
                    report=GlassesServiceHolder.transport?.activeImuDiagnostic(60000L, shouldStop={signal.get()}) { poseFlow.value=it }
                        ?: "USB transport unavailable."
                    needsReconnect=!report.contains("STOP ACK: IMU=true HID=true")
                } catch(e: CancellationException) {
                    needsReconnect=true
                    report="Test cancelled. Unplug and reconnect glasses before another test."
                    throw e
                } catch(e:Exception) {
                    needsReconnect=true
                    report="Tracking error: "+e.message
                } finally {
                    running=false
                    stopCapture()
                    scene=scene.copy(orientation=null)
                }
            }
        }) { Text("Start 60-second Live 3DoF") }
        if(running) {
            Text(if(pose?.ready==true) "Tracking active — turn slowly" else "Hold glasses still for calibration")
            OutlinedButton(onClick={stopSignal.set(true)}) { Text("Stop test") }
        }
        if(needsReconnect) Text("Unplug/reconnect USB, then reopen this screen before another test.")
        if(report.isNotBlank()) {
            val summary=report.lines().filter { it.startsWith("STOP ACK") || it.startsWith("Decoded") ||
                it.startsWith("Capture duration") || it.contains("not fully verified") || it.startsWith("Tracking error") ||
                it.startsWith("Test cancelled") }.joinToString("\n")
            Text(summary.ifBlank { report.take(500) })
            OutlinedButton(onClick={
                val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("StarV live test",report))
            }) { Text("Copy report") }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(selected=scene.zUp,onClick={scene=scene.copy(zUp=true)},label={Text("Z up")})
            FilterChip(selected=!scene.zUp,onClick={scene=scene.copy(zUp=false)},label={Text("Y up")})
        }
        Text("Yaw: "+scene.yaw.toInt()+"°")
        Slider(enabled=!running,value=scene.yaw,onValueChange={scene=scene.copy(yaw=it)},valueRange=-60f..60f)
        Text("Pitch: "+scene.pitch.toInt()+"°")
        Slider(enabled=!running,value=scene.pitch,onValueChange={scene=scene.copy(pitch=it)},valueRange=-45f..45f)
        Text("Roll: "+scene.roll.toInt()+"°")
        Slider(enabled=!running,value=scene.roll,onValueChange={scene=scene.copy(roll=it)},valueRange=-45f..45f)
        Text(tr("Расстояние","Screen distance","Jarak skrin")+": "+String.format(java.util.Locale.US,"%.1f m",scene.distance))
        Slider(value=scene.distance,onValueChange={scene=scene.copy(distance=it)},valueRange=1.5f..6f)
        Text(tr("Ширина","Screen width","Lebar skrin")+": "+String.format(java.util.Locale.US,"%.1f m",scene.width))
        Slider(value=scene.width,onValueChange={scene=scene.copy(width=it)},valueRange=0.5f..3f)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            FilterChip(selected=!scene.follow,onClick={scene=scene.copy(follow=false)},label={Text("Anchor")})
            FilterChip(selected=scene.follow,onClick={scene=scene.copy(follow=true)},label={Text("Head Follow")})
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            FilterChip(selected=scene.grid,onClick={scene=scene.copy(grid=!scene.grid)},label={Text("Grid")})
            OutlinedButton(onClick={origin=pose?.takeIf{it.ready}?.quaternion();scene=scene.copy(yaw=0f,pitch=0f,roll=0f,orientation=null)}){Text("Recenter")}
        }
    }
}
