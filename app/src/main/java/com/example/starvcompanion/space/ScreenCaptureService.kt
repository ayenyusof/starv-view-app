package com.example.starvcompanion.space

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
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

data class CapturedFrame(val bitmap: Bitmap, val width: Int, val height: Int)

class ScreenCaptureService : Service() {
    companion object {
        const val START = "com.example.starvcompanion.CAPTURE_START"
        const val STOP = "com.example.starvcompanion.CAPTURE_STOP"
        const val RESULT = "projection_result"
        const val DATA = "projection_data"
        private val frames = MutableStateFlow<CapturedFrame?>(null)
        val frame = frames.asStateFlow()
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
    private var reader: ImageReader? = null
    private var lastFrame = 0L
    private var closing = false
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
            val stop = PendingIntent.getService(this,1,Intent(this,ScreenCaptureService::class.java).setAction(STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val nm=getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("starv_capture","StarV screen sharing",NotificationManager.IMPORTANCE_LOW))
            val notification=Notification.Builder(this,"starv_capture")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("StarV Space — screen sharing")
                .setContentText("Local display preview · automatic stop after 90 seconds")
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null,"Stop sharing",stop).build())
                .build()
            startForeground(150,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            val result=intent.getIntExtra(RESULT,Activity.RESULT_CANCELED)
            val data=if(Build.VERSION.SDK_INT>=33) intent.getParcelableExtra(DATA,Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra<Intent>(DATA)
            if(result!=Activity.RESULT_OK || data==null){ finish("Consent not granted");return START_NOT_STICKY }
            val mgr=getSystemService(MediaProjectionManager::class.java)
            val p=mgr.getMediaProjection(result,data) ?: error("No projection")
            projection=p
            p.registerCallback(callback,handler)
            val wm=getSystemService(WindowManager::class.java)
            val dm=resources.displayMetrics
            density=dm.densityDpi
            val bounds=if(Build.VERSION.SDK_INT>=30) wm.maximumWindowMetrics.bounds else null
            val size=scaled(bounds?.width() ?: dm.widthPixels,bounds?.height() ?: dm.heightPixels)
            reader=newReader(size.first,size.second)
            captureWidth=size.first;captureHeight=size.second
            virtual=p.createVirtualDisplay("StarV local capture",captureWidth,captureHeight,density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader!!.surface,null,handler)
                ?: error("Virtual display unavailable")
            captureDisplayId=virtual!!.display.displayId
            activeState.value=true
            states.value="Sharing locally (90-second maximum)"
            handler.postDelayed(timeout,90000L)
        } catch(e:Exception) {
            finish("Capture unavailable: "+e.javaClass.simpleName)
        }
        return START_NOT_STICKY
    }
    private fun scaled(w: Int,h: Int): Pair<Int,Int> {
        val scale=min(1.0,960.0/max(w,h).coerceAtLeast(1))
        return (w*scale).roundToInt().coerceAtLeast(2) to (h*scale).roundToInt().coerceAtLeast(2)
    }
    private fun newReader(w:Int,h:Int): ImageReader {
        val r=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2)
        r.setOnImageAvailableListener({ source ->
            try {
                source.acquireLatestImage()?.use { image ->
                    if(closing || source!==reader) return@use
                    val now=SystemClock.elapsedRealtime()
                    if(now-lastFrame<66L) return@use
                    val plane=image.planes[0]
                    if(plane.pixelStride!=4 || plane.rowStride%4!=0) return@use
                    val padded=plane.rowStride/4
                    val pixels=ByteArray(padded*h*4)
                    plane.buffer.rewind()
                    // Some devices omit the last row's stride padding.
                    plane.buffer.get(pixels,0,min(pixels.size,plane.buffer.remaining()))
                    val bitmap=Bitmap.createBitmap(padded,h,Bitmap.Config.ARGB_8888)
                    bitmap.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(pixels))
                    frames.value=CapturedFrame(bitmap,w,h)
                    lastFrame=now
                }
            } catch(e:Exception) {
                finish("Frame capture failed: "+e.javaClass.simpleName)
            }
        },handler)
        return r
    }
    private fun resize(w:Int,h:Int) {
        val (nw,nh)=scaled(w,h)
        if(nw==captureWidth && nh==captureHeight)return
        val vd=virtual ?: return
        val next=newReader(nw,nh)
        try {
            vd.resize(nw,nh,density)
            vd.surface=next.surface
        } catch(e:Exception) { next.close();throw e }
        val previous=reader
        reader=next;captureWidth=nw;captureHeight=nh
        frames.value=null
        previous?.close()
    }
    private fun cleanup() {
        if(closing)return
        closing=true
        handler.removeCallbacks(timeout)
        activeState.value=false
        frames.value=null
        captureDisplayId=-1
        val p=projection;projection=null
        runCatching { p?.unregisterCallback(callback) }
        runCatching { virtual?.release() };virtual=null
        runCatching { reader?.close() };reader=null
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
