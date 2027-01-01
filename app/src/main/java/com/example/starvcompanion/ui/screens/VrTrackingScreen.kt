package com.example.starvcompanion.ui.screens

import android.app.Presentation
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.example.starvcompanion.glasses.GlassesServiceHolder
import com.example.starvcompanion.glasses.ImuPose
import com.example.starvcompanion.space.ScreenCaptureService
import com.example.starvcompanion.space.VrScene
import com.example.starvcompanion.space.VrSceneView
import com.example.starvcompanion.space.VrRenderStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private class VrPresentation(context:Context,display:Display):Presentation(context,display){
    private var view:VrSceneView?=null
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val v=VrSceneView(context);view=v;setContentView(v)
        window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT)
    }
    fun update(scene:VrScene){view?.update(scene)}
    fun stats()=view?.stats() ?: VrRenderStats()
}
private fun ImuPose.vrQuat()=SpaceQuat(qw,qx,qy,qz)
private fun isSbs(d:Display)=d.isValid && d.mode.physicalWidth==3840 && d.mode.physicalHeight==1080

@Composable
fun VrTrackingScreen(onBack:()->Unit){
    val context=LocalContext.current
    val dm=remember(context){context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager}
    val power=remember(context){context.getSystemService(Context.POWER_SERVICE) as PowerManager}
    fun displays()=dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).filter{
        it.isValid && it.displayId!=Display.DEFAULT_DISPLAY && it.displayId!=ScreenCaptureService.captureDisplayId && it.name!="StarV local capture"
    }
    var available by remember{mutableStateOf(displays())}
    var selected by remember{mutableStateOf<Int?>(null)}
    var presentation by remember{mutableStateOf<VrPresentation?>(null)}
    var running by remember{mutableStateOf(false)}
    var reconnect by remember{mutableStateOf(false)}
    var report by remember{mutableStateOf("")}
    var reason by remember{mutableStateOf("Idle")}
    var ipd by remember{mutableStateOf(0f)}
    var swap by remember{mutableStateOf(false)}
    var zUp by remember{mutableStateOf(true)}
    var origin by remember{mutableStateOf<SpaceQuat?>(null)}
    var signal by remember{mutableStateOf(AtomicBoolean(false))}
    var stats by remember{mutableStateOf(VrRenderStats())}
    var elapsed by remember{mutableStateOf(0L)}
    var peakThermal by remember{mutableStateOf(-1)}
    var peakTemp by remember{mutableStateOf<Float?>(null)}
    val poseFlow=remember{MutableStateFlow<ImuPose?>(null)}
    val pose by poseFlow.collectAsState()
    val sharing by ScreenCaptureService.active.collectAsState()
    val scope=rememberCoroutineScope()
    fun requestStop(why:String){
        if(running && !signal.get()){
            reason=why;signal.set(true);presentation?.update(VrScene())
        }
    }
    fun rescan(){available=displays();if(available.none{it.displayId==selected})selected=null}
    BackHandler(enabled=running){requestStop("Back requested")}
    DisposableEffect(dm){
        val listener=object:DisplayManager.DisplayListener{
            override fun onDisplayAdded(id:Int){rescan()}
            override fun onDisplayRemoved(id:Int){if(presentation?.display?.displayId==id)requestStop("External display disconnected");rescan()}
            override fun onDisplayChanged(id:Int){
                val p=presentation
                if(p!=null && p.display.displayId==id && !isSbs(p.display))requestStop("SBS display mode changed")
                rescan()
            }
        }
        val owner=context as? LifecycleOwner
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)requestStop("Activity stopped")}
        owner?.lifecycle?.addObserver(observer)
        dm.registerDisplayListener(listener,Handler(Looper.getMainLooper()));rescan()
        onDispose{signal.set(true);dm.unregisterDisplayListener(listener);owner?.lifecycle?.removeObserver(observer);presentation?.dismiss()}
    }
    LaunchedEffect(sharing){if(sharing)requestStop("Screen sharing became active")}
    LaunchedEffect(pose,running,ipd,swap,zUp,origin){
        val p=pose
        if(running && p?.ready==true && !signal.get()){
            val q=p.vrQuat()
            val o=origin ?: q.also{origin=it}
            presentation?.update(VrScene(o.inverse()*q,ipd,swap,zUp))
        }
    }
    LaunchedEffect(running){
        if(running){
            val start=SystemClock.elapsedRealtime()
            var lastThermal=-5000L
            while(running){
                elapsed=SystemClock.elapsedRealtime()-start
                stats=presentation?.stats() ?: stats
                if(elapsed-lastThermal>=1000){
                    lastThermal=elapsed
                    val thermal=power.currentThermalStatus;peakThermal=maxOf(peakThermal,thermal)
                    val temp=context.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                        ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Int.MIN_VALUE)?.takeIf{it!=Int.MIN_VALUE}?.div(10f)
                    if(temp!=null)peakTemp=maxOf(peakTemp ?: temp,temp)
                    if(thermal>=PowerManager.THERMAL_STATUS_SEVERE)requestStop("Severe thermal status")
                }
                if(stats.error.isNotBlank())requestStop(stats.error)
                if(stats.width>0 && (stats.width!=3840 || stats.height!=1080))requestStop("Unexpected GL surface size")
                if(elapsed>5000 && stats.width==0)requestStop("GL surface unavailable")
                if(elapsed>12000 && pose?.ready!=true)requestStop("Calibration not completed")
                delay(250)
            }
        }
    }
    val target=available.firstOrNull{it.displayId==selected}
    Column(Modifier.fillMaxSize().padding(horizontal=12.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedButton(enabled=!running,onClick=onBack){Text("AR Space menu")}
            Text("VR 3DoF v1.7.1",style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
            Button(enabled=running && !signal.get(),onClick={requestStop("User requested stop")}){Text("Stop")}
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Experimental static 3D world with live head rotation. Use seated, keep glasses still for calibration, start at zero camera spacing. Stop immediately if uncomfortable or vision doubles. No video, positional tracking or OpenXR runtime. Set 3D mode manually in Glasses first.")
            Text("External displays: "+available.size)
            OutlinedButton(enabled=!running,onClick={rescan()}){Text("Rescan")}
            for(d in available){
                FilterChip(selected=selected==d.displayId,enabled=!running,onClick={selected=d.displayId},label={Text(d.name+" · "+d.mode.physicalWidth+"x"+d.mode.physicalHeight+" @ "+d.mode.refreshRate)})
            }
            if(target!=null && !isSbs(target))Text("Requires active 3840x1080 SBS mode.",color=MaterialTheme.colorScheme.error)
            if(sharing)Text("Stop Workspace screen sharing.")
            if(reconnect)Text("Stop ACK not verified. Unplug/reconnect glasses and reopen this screen.",color=MaterialTheme.colorScheme.error)
            Text("Virtual camera spacing: "+ipd.toInt()+" mm (not measured optical IPD)")
            Slider(value=ipd,onValueChange={ipd=it},valueRange=0f..70f,steps=13)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                FilterChip(selected=swap,onClick={swap=!swap},label={Text("Swap L/R")})
                FilterChip(selected=zUp,onClick={zUp=true},label={Text("Z up")})
                FilterChip(selected=!zUp,onClick={zUp=false},label={Text("Y up")})
            }
            OutlinedButton(enabled=running && pose?.ready==true && !signal.get(),onClick={origin=pose?.vrQuat()}){Text("Recenter")}
            Button(enabled=!running && !reconnect && !sharing && target!=null && isSbs(target),onClick={
                val d=target ?: return@Button
                signal=AtomicBoolean(false);val stop=signal
                origin=null;poseFlow.value=null;report="";stats=VrRenderStats();elapsed=0;peakThermal=-1;peakTemp=null
                try{
                    val p=VrPresentation(context,d)
                    p.setOnDismissListener{if(presentation===p)requestStop("Presentation dismissed")}
                    p.show();presentation=p;running=true;reason="Calibrating"
                    scope.launch{
                        var lock:PowerManager.WakeLock?=null
                        try{
                            lock=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"StarV:VrTest").apply{setReferenceCounted(false);acquire(75000)}
                            val imu=GlassesServiceHolder.transport?.activeImuDiagnostic(60000L,shouldStop={stop.get()}){poseFlow.value=it}
                                ?: "USB transport unavailable."
                            reconnect=!imu.contains("STOP ACK: IMU=true HID=true")
                            val finalStats=p.stats()
                            stats=finalStats
                            report="StarV VR 3DoF v1.7.1\nDisplay: "+d.name+" "+d.mode.physicalWidth+"x"+d.mode.physicalHeight+" @ "+d.mode.refreshRate+
                                "\nCamera spacing mm="+ipd+" swap="+swap+" zUp="+zUp+" reason="+reason+
                                "\nGL surface="+finalStats.width+"x"+finalStats.height+" draws="+finalStats.frames+
                                " average draw calls/s="+String.format(Locale.US,"%.2f",finalStats.drawRate)+" error="+finalStats.error+
                                "\nPeak thermal="+peakThermal+" peak battery C="+peakTemp+
                                "\n"+imu+"\nDraw rate is not physical display FPS or motion-to-photon latency. Optical verification is manual."
                            reason=if(reconnect)"Stopped; reconnect required" else "Test ended; STOP ACK verified"
                        }catch(e:CancellationException){reconnect=true;reason="Cancelled; reconnect USB";throw e}
                        catch(e:Exception){reconnect=true;report="VR tracking failed: "+e.message;reason="Failed; reconnect USB"}
                        finally{stop.set(true);runCatching{lock?.let{if(it.isHeld)it.release()}};presentation=null;p.dismiss();running=false}
                    }
                }catch(e:Exception){presentation?.dismiss();presentation=null;running=false;reason="Preview failed: "+e.javaClass.simpleName}
            },modifier=Modifier.fillMaxWidth()){Text("Start 60-second VR test")}
            Text(if(running && signal.get())"Stopping; waiting for USB cleanup" else if(running && pose?.ready==true)"Tracking active" else reason)
            Text("Elapsed: "+elapsed/1000+" s · GL "+stats.width+"x"+stats.height+" · draws "+stats.frames+" · "+String.format(Locale.US,"%.1f",stats.drawRate)+"/s")
            pose?.let{p->Text(String.format(Locale.US,"IMU %.1f Hz · calibrated=%s · gaps=%d · rejected=%d",p.deviceHz,p.ready,p.gaps,p.rejected))}
            if(report.isNotBlank()){
                Text(report.lines().filter{it.startsWith("Decoded") || it.startsWith("STOP ACK") || it.startsWith("Session end") || it.startsWith("GL surface")}.joinToString("\n").ifBlank{report.take(600)})
                OutlinedButton(onClick={(context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("StarV VR report",report))},modifier=Modifier.fillMaxWidth()){Text("Copy VR report")}
            }
        }
    }
}
