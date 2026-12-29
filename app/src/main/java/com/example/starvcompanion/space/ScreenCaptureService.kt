package com.example.starvcompanion.space

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class ScreenCaptureService : Service() {
    companion object {
        const val START = "com.example.starvcompanion.CAPTURE_START"
        const val STOP = "com.example.starvcompanion.CAPTURE_STOP"
        const val RESULT = "projection_result"
        const val DATA = "projection_data"
        const val PROFILE = "profile"
        const val DURATION = "duration_ms"
        @Volatile var generation = 0
            private set
        private val dimensions = MutableStateFlow<Pair<Int,Int>?>(null)
        val size = dimensions.asStateFlow()
        private val states = MutableStateFlow("Idle")
        val status = states.asStateFlow()
        private val activeState = MutableStateFlow(false)
        val active = activeState.asStateFlow()
        @Volatile var captureDisplayId = -1
            private set
    }
    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var virtual: VirtualDisplay? = null
    private var target: CaptureTarget? = null
    private var profile = CaptureProfile.BALANCED
    private var closing = false
    private var wakeLock: android.os.PowerManager.WakeLock? = null
    private var density = 160
    private var captureWidth = 0
    private var captureHeight = 0
    private val timeout = Runnable { finish("Capture time limit reached") }
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() { finish("Screen sharing stopped by Android") }
        override fun onCapturedContentResize(width: Int, height: Int) {
            if (!closing && virtual != null && width > 0 && height > 0) {
                try { resize(width,height) } catch(e: Exception) { finish("Resize failed: "+e.javaClass.simpleName) }
            }
        }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if(intent?.action == STOP) { finish("Stopped by user"); return START_NOT_STICKY }
        if(intent?.action != START || projection != null || closing) return START_NOT_STICKY
        try {
            val duration=intent.getLongExtra(DURATION,60000L).coerceIn(60000L,900000L)
            profile=CaptureProfile.entries.getOrElse(intent.getIntExtra(PROFILE,1)){CaptureProfile.BALANCED}
            val stop = PendingIntent.getService(this,1,Intent(this,ScreenCaptureService::class.java).setAction(STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val nm=getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("starv_capture","StarV screen sharing",NotificationManager.IMPORTANCE_LOW))
            val notification=Notification.Builder(this,"starv_capture")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("StarV Space — screen sharing")
                .setContentText("Local GPU preview · automatic stop after selected session + 30 seconds")
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null,"Stop sharing",stop).build())
                .build()
            startForeground(150,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            val power=getSystemService(android.os.PowerManager::class.java)
            wakeLock=power.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK,"StarV:ScreenCapture").apply {
                setReferenceCounted(false);acquire(duration+35000L)
            }
            val result=intent.getIntExtra(RESULT,Activity.RESULT_CANCELED)
            val data=if(Build.VERSION.SDK_INT>=33) intent.getParcelableExtra(DATA,Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra<Intent>(DATA)
            if(result!=Activity.RESULT_OK || data==null){ finish("Consent not granted");return START_NOT_STICKY }
            val t=GpuCapture.target.value ?: error("GPU surface not ready")
            check(t.surface.isValid)
            target=t
            t.fps=profile.fps
            val mgr=getSystemService(MediaProjectionManager::class.java)
            val p=mgr.getMediaProjection(result,data) ?: error("No projection")
            projection=p
            p.registerCallback(callback,handler)
            val wm=getSystemService(WindowManager::class.java)
            val dm=resources.displayMetrics
            density=dm.densityDpi
            val bounds=if(Build.VERSION.SDK_INT>=30) wm.maximumWindowMetrics.bounds else null
            val size=scaled(bounds?.width() ?: dm.widthPixels,bounds?.height() ?: dm.heightPixels)
            captureWidth=size.first;captureHeight=size.second
            t.texture.setDefaultBufferSize(captureWidth,captureHeight)
            t.size=size
            virtual=p.createVirtualDisplay("StarV local capture",captureWidth,captureHeight,density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,t.surface,null,handler)
                ?: error("Virtual display unavailable")
            captureDisplayId=virtual!!.display.displayId
            generation++
            dimensions.value=size
            activeState.value=true
            states.value="Sharing locally · "+profile.label
            handler.postDelayed(timeout,duration+30000L)
        } catch(e:Exception) {
            finish("Capture unavailable: "+e.javaClass.simpleName)
        }
        return START_NOT_STICKY
    }
    private fun scaled(w: Int,h: Int): Pair<Int,Int> {
        val scale=min(1.0,profile.longEdge.toDouble()/max(w,h).coerceAtLeast(1))
        return (w*scale).roundToInt().coerceAtLeast(2) to (h*scale).roundToInt().coerceAtLeast(2)
    }
    private fun resize(w:Int,h:Int) {
        val (nw,nh)=scaled(w,h)
        if(nw==captureWidth && nh==captureHeight)return
        val vd=virtual ?: return
        val t=target ?: return
        t.texture.setDefaultBufferSize(nw,nh)
        vd.resize(nw,nh,density)
        t.size=nw to nh
        captureWidth=nw;captureHeight=nh
        dimensions.value=t.size
    }
    private fun cleanup() {
        if(closing)return
        closing=true
        handler.removeCallbacks(timeout)
        runCatching { wakeLock?.let { if(it.isHeld)it.release() } };wakeLock=null
        activeState.value=false
        dimensions.value=null
        captureDisplayId=-1
        val p=projection;projection=null
        runCatching { p?.unregisterCallback(callback) }
        runCatching { virtual?.release() };virtual=null
        target=null
        runCatching { p?.stop() }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }
    private fun finish(message:String) {
        cleanup()
        states.value=message
        stopSelf()
    }
    override fun onDestroy() {
        cleanup()
        if(states.value.startsWith("Sharing"))states.value="Stopped"
        super.onDestroy()
    }
}
