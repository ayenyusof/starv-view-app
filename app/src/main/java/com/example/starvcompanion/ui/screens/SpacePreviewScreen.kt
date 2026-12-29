package com.example.starvcompanion.ui.screens

import android.app.Presentation
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.starvcompanion.space.ScreenCaptureService
import com.example.starvcompanion.space.GpuSpaceView
import com.example.starvcompanion.space.GpuCapture
import com.example.starvcompanion.space.CaptureProfile
import com.example.starvcompanion.space.SpaceLayout
import com.example.starvcompanion.space.SpacePanel
import com.example.starvcompanion.space.ContentFit
import com.example.starvcompanion.space.spacePanels
import android.os.BatteryManager
import android.content.IntentFilter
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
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

data class SpaceState(val yaw: Float = 0f, val pitch: Float = 0f, val roll: Float = 0f,
    val distance: Float = 2.5f, val width: Float = 1.5f, val follow: Boolean = false, val grid: Boolean = true, val orientation: SpaceQuat? = null, val zUp: Boolean = true,
    val layout: SpaceLayout = SpaceLayout.SINGLE, val contentFit: ContentFit = ContentFit.FIT,
    val panelGap: Float = 4f, val sideMirrors: Boolean = true)

data class SpaceQuat(val w: Double,val x: Double,val y: Double,val z: Double) {
    operator fun times(q: SpaceQuat)=SpaceQuat(w*q.w-x*q.x-y*q.y-z*q.z,
        w*q.x+x*q.w+y*q.z-z*q.y,w*q.y-x*q.z+y*q.w+z*q.x,w*q.z+x*q.y-y*q.x+z*q.w)
    fun inverse()=SpaceQuat(w,-x,-y,-z)
}
private fun ImuPose.quaternion()=SpaceQuat(qw,qx,qy,qz)

private class SpaceView(context: Context) : View(context) {
    var scene = SpaceState()
        set(value) { field = value; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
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
        val panels=spacePanels(scene.layout,scene.width.toDouble(),scene.distance.toDouble(),scene.panelGap.toDouble(),scene.sideMirrors)
        for(panel in panels){
            fun p(x:Double,y:Double):Point { val v=panel.point(x,y);return Point(v.x,v.y,v.z) }
            val w=panel.width;val h=panel.height
            val pts=listOf(p(-w/2,h/2),p(-w/2,-h/2),p(w/2,-h/2),p(w/2,h/2)).map{project(it)}
            if(pts.any{it==null})continue
            val corners=pts.filterNotNull()
            val path=Path().apply{moveTo(corners[0].x,corners[0].y);corners.drop(1).forEach{lineTo(it.x,it.y)};close()}
            paint.style=Paint.Style.FILL;paint.color=if(panel.showsContent)0xff102233.toInt() else 0xff17202a.toInt()
            canvas.drawPath(path,paint)
            paint.style=Paint.Style.STROKE;paint.color=0xff7bbefc.toInt();paint.strokeWidth=2f
            canvas.drawPath(path,paint)
            for(k in 1..7){
                val y=h/2-k*h/8;val x=-w/2+k*w/8
                line(canvas,p(-w/2,y),p(w/2,y),0xff344a5d.toInt())
                line(canvas,p(x,-h/2),p(x,h/2),0xff344a5d.toInt())
            }
        }
        paint.style=Paint.Style.STROKE;paint.color=0xffdddddd.toInt();paint.strokeWidth=1.5f
        val cx=width/2f;val cy=height/2f;val r=max(4f,width/160f)
        canvas.drawLine(cx-r,cy,cx+r,cy,paint);canvas.drawLine(cx,cy-r,cx,cy+r,paint)
    }
}

private class SpacePresentation(context: Context, display: Display, initial: SpaceState) : Presentation(context,display) {
    private var initialScene=initial
    private var renderer: GpuSpaceView?=null
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        renderer=GpuSpaceView(context).also { it.update(initialScene);setContentView(it) }
    }
    fun update(scene: SpaceState) { initialScene=scene;renderer?.update(scene) }
}

@Composable
fun SpacePreviewScreen(onBack: () -> Unit) {
    val context=LocalContext.current
    val manager=remember(context){context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager}
    fun displays()=manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        .filter { it.displayId!=Display.DEFAULT_DISPLAY && it.displayId!=ScreenCaptureService.captureDisplayId &&
            it.name!="StarV local capture" && it.isValid }
    var available by remember { mutableStateOf(displays()) }
    val prefs=remember { context.getSharedPreferences("space_settings",Context.MODE_PRIVATE) }
    var scene by remember { mutableStateOf(SpaceState(distance=prefs.getFloat("distance",2.5f).coerceIn(1.5f,6f),
        width=prefs.getFloat("width",1.5f).coerceIn(.5f,3f),follow=prefs.getBoolean("follow",false),
        grid=prefs.getBoolean("grid",true),zUp=prefs.getBoolean("zUp",true),
        layout=SpaceLayout.entries.getOrElse(prefs.getInt("layout",0)){SpaceLayout.SINGLE},
        contentFit=ContentFit.entries.getOrElse(prefs.getInt("contentFit",0)){ContentFit.FIT},
        panelGap=prefs.getFloat("panelGap",4f).coerceIn(1f,12f),sideMirrors=prefs.getBoolean("sideMirrors",true))) }
    var profile by remember { mutableStateOf(CaptureProfile.entries.getOrElse(prefs.getInt("profile",1)){CaptureProfile.BALANCED}) }
    var minutes by remember { mutableStateOf(prefs.getInt("minutes",1).takeIf{it in listOf(1,5,15)} ?: 1) }
    var driftTest by remember { mutableStateOf(false) }
    var batteryTemp by remember { mutableStateOf<Float?>(null) }
    var peakBatteryTemp by remember { mutableStateOf<Float?>(null) }
    var thermalStatus by remember { mutableStateOf(-1) }
    var peakThermal by remember { mutableStateOf(-1) }
    var sessionElapsed by remember { mutableStateOf(0L) }
    LaunchedEffect(scene.distance,scene.width,scene.follow,scene.grid,scene.zUp,scene.layout,scene.contentFit,scene.panelGap,scene.sideMirrors,profile,minutes) {
        prefs.edit().putFloat("distance",scene.distance).putFloat("width",scene.width)
            .putBoolean("follow",scene.follow).putBoolean("grid",scene.grid).putBoolean("zUp",scene.zUp)
            .putInt("profile",profile.ordinal).putInt("minutes",minutes)
            .putInt("layout",scene.layout.ordinal).putInt("contentFit",scene.contentFit.ordinal)
            .putFloat("panelGap",scene.panelGap).putBoolean("sideMirrors",scene.sideMirrors).apply()
    }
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
    val captureSize by ScreenCaptureService.size.collectAsState()
    val gpuTarget by GpuCapture.target.collectAsState()
    val gpuStats by GpuCapture.stats.collectAsState()
    val gpuError by GpuCapture.error.collectAsState()
    LaunchedEffect(running,captureActive) {
        val power=context.getSystemService(android.os.PowerManager::class.java)
        while(running || captureActive) {
            val battery=context.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            batteryTemp=battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Int.MIN_VALUE)
                ?.takeIf{it!=Int.MIN_VALUE}?.div(10f)
            batteryTemp?.let { peakBatteryTemp=maxOf(peakBatteryTemp ?: it,it) }
            thermalStatus=power.currentThermalStatus
            peakThermal=maxOf(peakThermal,thermalStatus)
            if(thermalStatus>=android.os.PowerManager.THERMAL_STATUS_SEVERE)stopSignal.set(true)
            kotlinx.coroutines.delay(5000)
        }
    }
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
                    .putExtra(ScreenCaptureService.DATA,result.data)
                    .putExtra(ScreenCaptureService.PROFILE,profile.ordinal)
                    .putExtra(ScreenCaptureService.DURATION,minutes*60000L))
            } catch(e:Exception) { status="Capture start failed: "+e.javaClass.simpleName }
        } else status="Screen sharing not started"
    }
    LaunchedEffect(running) {
        if(running){
            val started=android.os.SystemClock.elapsedRealtime()
            while(true){sessionElapsed=android.os.SystemClock.elapsedRealtime()-started;kotlinx.coroutines.delay(1000)}
        }
    }
    LaunchedEffect(gpuTarget,gpuError,captureActive) {
        if(captureActive && (gpuTarget==null || gpuError.isNotBlank())) { stopSignal.set(true);stopCapture() }
    }
    LaunchedEffect(captureActive) {
        if(captureActive)wasSharing=true
        else if(wasSharing) { wasSharing=false;stopSignal.set(true) }
    }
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
    val landscape=LocalConfiguration.current.orientation==Configuration.ORIENTATION_LANDSCAPE
    val canLeave=!running && !captureActive && !awaitingConsent
    Column(Modifier.fillMaxSize().clipToBounds().padding(horizontal=12.dp)) {
        Surface(color=MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.onSurface){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),
                verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                OutlinedButton(enabled=canLeave,onClick={presentation?.dismiss();presentation=null;onBack()}){
                    Text(tr("Назад","AR Space menu","Menu AR Space"))
                }
                Text("Workspace v1.6.2",style=MaterialTheme.typography.titleMedium)
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().clipToBounds().verticalScroll(rememberScrollState()).padding(vertical=8.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
        if(!canLeave) Text("Stop the running test and screen sharing before returning to the AR Space menu.",color=MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(enabled=canLeave && presentation==null,onClick={
            context.startActivity(Intent(context,com.example.starvcompanion.space.VirtualDisplayExplorerActivity::class.java))
        },modifier=Modifier.fillMaxWidth()){Text("Virtual Display Explorer")}
        if(presentation!=null)Text("Stop external preview to enable Virtual Display Explorer.")
        else if(!canLeave)Text("Stop screen sharing / Live 3DoF to enable Virtual Display Explorer.")
        Text(tr("Эксперимент: захват экрана с разрешения Android, до 60 секунд отслеживания.",
            "Experimental local GPU screen sharing: start with 1 minute; longer tests only after success. Use seated. Stop if uncomfortable. Protected content may be black.",
            "Perkongsian skrin GPU eksperimen: mula dengan 1 minit sebelum ujian lebih lama. Uji sambil duduk. Henti jika tidak selesa. Kandungan dilindungi mungkin hitam."))
        Box(Modifier.fillMaxWidth().height(if(landscape)128.dp else 200.dp).clipToBounds(),
            contentAlignment=androidx.compose.ui.Alignment.Center){
            AndroidView(factory={SpaceView(it)},update={it.scene=scene},
                modifier=Modifier.fillMaxHeight().aspectRatio(16f/9f).clipToBounds())
        }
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
        Text("Workspace layout",style=MaterialTheme.typography.titleMedium)
        SpaceLayout.entries.forEach { layout ->
            FilterChip(selected=scene.layout==layout,onClick={scene=scene.copy(layout=layout)},label={Text(layout.label)})
        }
        Text(when(scene.layout){
            SpaceLayout.SINGLE -> "One anchored screen."
            SpaceLayout.TRIPLE -> "Three spatial panels. Side panels mirror the same Android source or show a test grid; not independent apps."
            SpaceLayout.ULTRAWIDE -> "32:9 virtual panel. Fit preserves the source aspect ratio; Fill crops the source. No extra Android desktop area."
        })
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            FilterChip(selected=scene.contentFit==ContentFit.FIT,onClick={scene=scene.copy(contentFit=ContentFit.FIT)},label={Text("Fit")})
            FilterChip(selected=scene.contentFit==ContentFit.FILL,onClick={scene=scene.copy(contentFit=ContentFit.FILL)},label={Text("Fill (crop)")})
        }
        if(scene.layout==SpaceLayout.TRIPLE){
            Text("Panel gap: "+scene.panelGap.toInt()+"°")
            Slider(value=scene.panelGap,onValueChange={scene=scene.copy(panelGap=it)},valueRange=1f..12f)
            FilterChip(selected=scene.sideMirrors,onClick={scene=scene.copy(sideMirrors=!scene.sideMirrors)},label={Text("Mirror side panels")})
        }
        Text("Performance profile")
        CaptureProfile.entries.forEach { p ->
            FilterChip(selected=profile==p,enabled=!captureActive && !awaitingConsent && !running,
                onClick={profile=p},label={Text(p.label)})
        }
        Text("Test duration")
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf(1,5,15).forEach { m ->
                FilterChip(selected=minutes==m,enabled=!running && !captureActive && !awaitingConsent,
                    onClick={minutes=m},label={Text("$m min")})
            }
        }
        FilterChip(selected=driftTest,enabled=!running,onClick={driftTest=!driftTest},
            label={Text("Stationary drift test")})
        if(driftTest)Text("Keep glasses completely still for the entire test; do not recenter. Heading change is a drift estimate only if stationary.")
        if(gpuError.isNotBlank())Text(gpuError)
        Text("GPU surface: "+if(gpuTarget!=null)"Ready" else "Not ready")
        Text("Screen capture: "+captureStatus)
        Button(enabled=presentation!=null && gpuTarget!=null && !captureActive && !awaitingConsent && !running,onClick={
            try {
                val pm=context.getSystemService(MediaProjectionManager::class.java)
                awaitingConsent=true
                consent.launch(pm.createScreenCaptureIntent())
            } catch(e:Exception) { awaitingConsent=false;status="Consent failed: "+e.javaClass.simpleName }
        }) { Text("Share Android screen") }
        if(captureActive) {
            Text("Local GPU preview · "+(captureSize?.let { "${it.first} × ${it.second}" } ?: "Waiting for size"))
            Text(String.format(java.util.Locale.US,"Texture %.1f FPS · Render %.1f FPS · Coalesced signals %d/s",
                gpuStats.captureFps,gpuStats.renderFps,gpuStats.coalesced))
            Text("Battery temperature: "+(batteryTemp?.let{"%.1f °C".format(it)} ?: "Unavailable")+" · Android thermal status "+thermalStatus)
            Text(String.format(java.util.Locale.US,"Session average: texture %.1f / render %.1f FPS",gpuStats.avgCaptureFps,gpuStats.avgRenderFps))
            OutlinedButton(onClick={stopSignal.set(true);stopCapture()}) { Text("Stop screen sharing") }
        }
        Button(enabled=!running && !needsReconnect && presentation!=null,onClick={
            running=true
            peakBatteryTemp=batteryTemp;peakThermal=thermalStatus;sessionElapsed=0
            stopSignal=java.util.concurrent.atomic.AtomicBoolean(false)
            val signal=stopSignal
            report=""
            origin=null
            poseFlow.value=null
            scene=scene.copy(yaw=0f,pitch=0f,roll=0f,orientation=null)
            trackingJob=scope.launch {
                var lock:android.os.PowerManager.WakeLock?=null
                try {
                    val power=context.getSystemService(android.os.PowerManager::class.java)
                    lock=power.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK,"StarV:ImuTest").apply {
                        setReferenceCounted(false);acquire(minutes*60000L+15000L)
                    }
                    report=GlassesServiceHolder.transport?.activeImuDiagnostic(minutes*60000L, shouldStop={signal.get()}) { poseFlow.value=it }
                        ?: "USB transport unavailable."
                    needsReconnect=!report.contains("STOP ACK: IMU=true HID=true")
                    report+="\nWorkspace: "+scene.layout.label+"; fit="+scene.contentFit+"; panel gap="+scene.panelGap+"; side mirrors="+scene.sideMirrors+
                        "\nProfile: "+profile.label+"; stationary test requested="+driftTest+
                        "\nGPU session statistics: "+GpuCapture.stats.value+"; peak battery temperature="+peakBatteryTemp+"; peak Android thermal status="+peakThermal
                } catch(e: CancellationException) {
                    needsReconnect=true
                    report="Test cancelled. Unplug and reconnect glasses before another test."
                    throw e
                } catch(e:Exception) {
                    needsReconnect=true
                    report="Tracking error: "+e.message
                } finally {
                    runCatching { lock?.let { if(it.isHeld)it.release() } }
                    running=false
                    stopCapture()
                    scene=scene.copy(orientation=null)
                }
            }
        }) { Text("Start $minutes-minute Live 3DoF") }
        if(running) {
            Text(if(pose?.ready==true) "Tracking active" else "Hold glasses still for warm-up and calibration")
            Text("Elapsed: "+sessionElapsed/1000+" / "+minutes*60+" seconds")
            pose?.let { p ->
                Text(String.format(java.util.Locale.US,"IMU %.1f Hz · gaps %d · rejected %d · heading change %+.2f°",
                    p.deviceHz,p.gaps,p.rejected,p.headingChange))
            }
            OutlinedButton(onClick={stopSignal.set(true)}) { Text("Stop test") }
        }
        if(needsReconnect) Text("Unplug/reconnect USB, then reopen this screen before another test.")
        if(report.isNotBlank()) {
            val summary=report.lines().filter { it.startsWith("STOP ACK") || it.startsWith("Decoded") ||
                it.startsWith("Capture duration") || it.startsWith("Session end:") || it.contains("not fully verified") || it.startsWith("Tracking error") ||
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
            OutlinedButton(enabled=!driftTest || !running,onClick={origin=pose?.takeIf{it.ready}?.quaternion();scene=scene.copy(yaw=0f,pitch=0f,roll=0f,orientation=null)}){Text("Recenter")}
        }
    }
    }
}
