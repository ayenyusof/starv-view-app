package com.example.starvcompanion.space

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.content.IntentFilter
import android.view.Display
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.Locale

// In-process evidence from our own activities, not a claim about other apps.
private object ProbeSession {
    var token=0L
    val actual=mutableMapOf<Int,Int>()
    val activities=mutableMapOf<Int,WeakReference<DisplayProbeActivity>>()
    val ticks=mutableMapOf<Int,Int>()
    fun finish() {
        token=0L
        activities.values.toList().forEach { it.get()?.finishAndRemoveTask() }
        activities.clear()
    }
}

class DisplayProbeActivity:Activity() {
    private val handler=Handler(Looper.getMainLooper())
    private var slot=-1
    private var token=0L
    private var expected=-1
    private var actual=-1
    private var count=0
    private lateinit var label:TextView
    private val tick=object:Runnable {
        override fun run(){
            if(token!=ProbeSession.token || token==0L){finishAndRemoveTask();return}
            count++
            ProbeSession.ticks[slot]=count
            label.text="TEST PANEL "+(slot+1)+"\nDisplay "+actual+" / expected "+expected+"\nIndependent counter: "+count
            handler.postDelayed(this,500)
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        token=intent.getLongExtra("session",0L)
        slot=intent.getIntExtra("slot",-1)
        expected=intent.getIntExtra("display",-1)
        @Suppress("DEPRECATION")
        val id=windowManager.defaultDisplay.displayId
        actual=id
        if(token==0L || token!=ProbeSession.token || slot !in 0..2){finishAndRemoveTask();return}
        ProbeSession.actual[slot]=actual
        if(actual!=expected){finishAndRemoveTask();return}
        ProbeSession.activities[slot]=WeakReference(this)
        label=TextView(this).apply{
            gravity=Gravity.CENTER
            textSize=24f
            setTextColor(Color.WHITE)
            setBackgroundColor(intArrayOf(0xff214d79.toInt(),0xff216a49.toInt(),0xff733c74.toInt())[slot])
        }
        setContentView(label)
        handler.post(tick)
    }
    override fun onDestroy(){handler.removeCallbacks(tick);super.onDestroy()}
}

class VirtualDisplayExplorerActivity:Activity() {
    private class Slot(val index:Int,val texture:TextureView,val status:TextView){
        var display:VirtualDisplay?=null
        var surface:Surface?=null
        var id=-1
        var frames=0
        var allowed:String="not checked"
        var launch:String="not requested"
    }
    private val handler=Handler(Looper.getMainLooper())
    private val slots=mutableListOf<Slot>()
    private val log=StringBuilder()
    private lateinit var overview:TextView
    private lateinit var runButton:Button
    private lateinit var launchButton:Button
    private lateinit var appButton:Button
    private lateinit var guidance:TextView
    private lateinit var manager:DisplayManager
    private lateinit var am:ActivityManager
    private var started=0L
    private var running=false
    private var stopping=false
    private var lastReport=""
    private var minAvailableMb=Long.MAX_VALUE
    private var maxTemp:Float?=null
    private var maxThermal=-1
    private var secondary=false
    private var freeform=false
    private val sample=object:Runnable{
        override fun run(){
            refresh()
            if(running){
                if(SystemClock.elapsedRealtime()-started>=120000L){stop("120-second diagnostic limit");return}
                if(maxThermal>=PowerManager.THERMAL_STATUS_SEVERE){stop("Android severe thermal status");return}
                handler.postDelayed(this,1000)
            }
        }
    }
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    private fun note(s:String){log.appendLine(s)}
    private fun text(s:String)=TextView(this).apply{text=s;textSize=14f;setTextColor(Color.WHITE);setPadding(dp(12),dp(7),dp(12),dp(7))}
    private fun button(s:String,action:()->Unit)=Button(this).apply{text=s;setOnClickListener{action()}}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        manager=getSystemService(DisplayManager::class.java)
        am=getSystemService(ActivityManager::class.java)
        secondary=packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS)
        freeform=packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)
        val root=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(0xff101923.toInt())
            setPadding(dp(8),dp(8),dp(8),dp(8))
        }
        val scroll=ScrollView(this).apply{addView(root)}
        scroll.setOnApplyWindowInsetsListener{v,insets->
            @Suppress("DEPRECATION")
            v.setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            insets
        }
        setContentView(scroll)
        root.addView(text("StarV Space v1.6.2 — Virtual Display Explorer").apply{textSize=21f})
        root.addView(text("Private, own-content displays · 640 × 360 each · local preview only. No root, ADB, MediaProjection or input injection. External app test is optional and requires your selection. Stop releases all test displays."))
        overview=text("");root.addView(overview)
        guidance=text("");root.addView(guidance)
        runButton=button("1. Create three displays"){start()};root.addView(runButton)
        launchButton=button("2. Launch three built-in test activities"){launchOwn()};launchButton.isEnabled=false;root.addView(launchButton)
        appButton=button("3. Check / launch selected Android app"){chooseSlot()};appButton.isEnabled=false;root.addView(appButton)
        root.addView(button("Stop and release displays"){stop("User requested stop")})
        root.addView(button("Copy diagnostic report"){
            val data=if(running)report("Running snapshot") else lastReport.ifBlank{report("Not started")}
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("StarV Display Explorer",data))
        })
        root.addView(button("Back to StarV Space"){stop("Back");finish()})
        for(i in 0..2){
            val label=text("Panel "+(i+1)+" — not created")
            root.addView(label)
            val preview=TextureView(this)
            root.addView(preview,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(190)))
            val slot=Slot(i,preview,label);slots.add(slot)
            preview.surfaceTextureListener=object:TextureView.SurfaceTextureListener{
                override fun onSurfaceTextureAvailable(st:SurfaceTexture,w:Int,h:Int){updateButtons()}
                override fun onSurfaceTextureSizeChanged(st:SurfaceTexture,w:Int,h:Int){if(slot.display!=null)st.setDefaultBufferSize(640,360)}
                override fun onSurfaceTextureUpdated(st:SurfaceTexture){if(slot.display!=null)slot.frames++}
                override fun onSurfaceTextureDestroyed(st:SurfaceTexture):Boolean{
                    if(running && !stopping)stop("Preview surface destroyed")
                    return true
                }
            }
        }
        refresh()
    }
    private fun updateButtons(){
        runButton.isEnabled=!running && slots.size==3 && slots.all{it.texture.isAvailable}
        launchButton.isEnabled=running && secondary && slots.all{it.display!=null && it.launch=="not requested"}
        appButton.isEnabled=running && secondary && slots.any{it.display!=null}
        val readyCount=slots.count{it.texture.isAvailable}
        val createdCount=slots.count{it.display!=null}
        guidance.text=when{
            !running && readyCount<3 -> "Waiting for preview surfaces: "+readyCount+"/3. Scroll down to initialize previews if needed."
            !running -> "Ready. Select Create three displays."
            !secondary -> "Android reports secondary activities unsupported. Activity launch disabled; copy the diagnostic report."
            createdCount<3 -> "Created "+createdCount+"/3. All three are required for the built-in test; copy the report."
            launchButton.isEnabled -> "Created "+createdCount+"/3. Select Launch built-in test activities."
            else -> "Launch requested. Inspect counters or test a selected app."
        }
    }
    private fun start(){
        if(running || slots.size!=3 || slots.any{!it.texture.isAvailable})return
        log.clear();lastReport="";ProbeSession.finish();ProbeSession.actual.clear();ProbeSession.ticks.clear()
        ProbeSession.token=SystemClock.elapsedRealtime().coerceAtLeast(1L)
        started=SystemClock.elapsedRealtime()
        minAvailableMb=Long.MAX_VALUE;maxTemp=null;maxThermal=-1
        running=true
        for(slot in slots){
            slot.id=-1;slot.frames=0;slot.allowed="not checked";slot.launch="not requested"
            try {
                val st=slot.texture.surfaceTexture ?: error("Preview surface unavailable")
                st.setDefaultBufferSize(640,360)
                val surface=Surface(st);slot.surface=surface
                val flags=DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                val vd=manager.createVirtualDisplay("StarV diagnostic "+(slot.index+1),640,360,160,surface,flags)
                    ?: error("Display creation returned null")
                slot.display=vd;slot.id=vd.display.displayId
                note("Created panel "+(slot.index+1)+" displayId="+slot.id+" flags="+vd.display.flags)
            }catch(e:Exception){
                runCatching{slot.surface?.release()};slot.surface=null
                slot.launch="create failed: "+e.javaClass.simpleName
                note("Create failed panel "+(slot.index+1)+": "+e.javaClass.simpleName+": "+e.message)
            }
        }
        if(slots.none{it.display!=null}){stop("No displays created");return}
        handler.removeCallbacks(sample);handler.post(sample);updateButtons()
    }
    private fun allowed(id:Int,intent:Intent)=am.isActivityStartAllowedOnDisplay(this,id,intent)
    private fun launchOwn(){
        if(!running || !secondary)return
        for(slot in slots){
            if(!running || slot.display==null || slot.launch!="not requested")continue
            try{
                val intent=Intent(this,DisplayProbeActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                    .putExtra("session",ProbeSession.token).putExtra("slot",slot.index).putExtra("display",slot.id)
                val ok=allowed(slot.id,intent);slot.allowed=ok.toString()
                if(ok){
                    startActivity(intent,ActivityOptions.makeBasic().setLaunchDisplayId(slot.id).toBundle())
                    slot.launch="requested"
                } else slot.launch="denied by Android"
                note("Own activity panel "+(slot.index+1)+" allowed="+ok+" result="+slot.launch)
            }catch(e:Exception){slot.launch=e.javaClass.simpleName;note("Own launch panel "+(slot.index+1)+": "+e.javaClass.simpleName+": "+e.message)}
        }
        refresh()
    }
    private fun chooseSlot(){
        val available=slots.filter{it.display!=null}
        if(!running || available.isEmpty())return
        AlertDialog.Builder(this).setTitle("Select a test display")
            .setItems(available.map{"Panel "+(it.index+1)+" · display "+it.id}.toTypedArray()){_,which->chooseApp(available[which])}.show()
    }
    private fun chooseApp(slot:Slot){
        if(!running || slot.display==null)return
        val query=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val apps=packageManager.queryIntentActivities(query,0)
            .filter{it.activityInfo.exported && it.activityInfo.packageName!=packageName}
            .distinctBy{it.activityInfo.packageName+"/"+it.activityInfo.name}
            .sortedBy{it.loadLabel(packageManager).toString().lowercase(Locale.ROOT)}
        if(apps.isEmpty()){note("No visible launcher activities");return}
        AlertDialog.Builder(this).setTitle("Select an app for permission check")
            .setItems(apps.map{it.loadLabel(packageManager).toString()}.toTypedArray()){_,which->
                val app=apps[which].activityInfo
                val intent=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(ComponentName(app.packageName,app.name)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if(!running || slot.display==null)return@setItems
                try{
                    val ok=allowed(slot.id,intent)
                    note("External app "+app.packageName+" panel "+(slot.index+1)+" preflight="+ok)
                    val dialog=AlertDialog.Builder(this).setTitle(if(ok)"Android permits request" else "Launch denied by Android")
                        .setMessage(if(ok)"Launch this app on the selected private test display? Its non-protected screen may be visible in this local preview. Existing app tasks may be reused. No screenshots are saved. Actual launch is not guaranteed." else "No launch will be attempted. This device or app does not permit the requested placement.")
                        .setNegativeButton("Close",null)
                    if(ok)dialog.setPositiveButton("Launch"){_,_->
                        if(running && slot.display!=null){
                            try{
                                if(!allowed(slot.id,intent)){note("External launch denied on recheck");return@setPositiveButton}
                                startActivity(intent,ActivityOptions.makeBasic().setLaunchDisplayId(slot.id).toBundle())
                                note("External launch requested: "+app.packageName+"; actual placement unverified; inspect preview")
                            }catch(e:Exception){note("External launch error: "+e.javaClass.simpleName+": "+e.message)}
                        }
                    }
                    dialog.show()
                }catch(e:Exception){note("External preflight error: "+e.javaClass.simpleName)}
            }.show()
    }
    private fun refresh(){
        val mem=ActivityManager.MemoryInfo();am.getMemoryInfo(mem)
        val mb=mem.availMem/1048576L
        val battery=registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val temp=battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Int.MIN_VALUE)?.takeIf{it!=Int.MIN_VALUE}?.div(10f)
        val thermal=getSystemService(PowerManager::class.java).currentThermalStatus
        if(running){minAvailableMb=minOf(minAvailableMb,mb);temp?.let{maxTemp=maxOf(maxTemp?:it,it)};maxThermal=maxOf(maxThermal,thermal)}
        overview.text="Android "+Build.VERSION.RELEASE+" (API "+Build.VERSION.SDK_INT+")\nSecondary activities: "+secondary+" · Freeform: "+freeform+"\nAvailable RAM: "+mb+" MB · Battery: "+temp+" °C · Thermal: "+thermal+"\n"+if(running)"Running: "+(SystemClock.elapsedRealtime()-started)/1000+" / 120 s" else "Idle — all test resources released"
        for(slot in slots){
            val actual=ProbeSession.actual[slot.index]
            slot.status.text="Panel "+(slot.index+1)+" · target="+slot.id+" actual="+(actual?:"unknown")+" · "+slot.launch+"\nFrames="+slot.frames+" · own counter="+(ProbeSession.ticks[slot.index]?:0)
        }
        updateButtons()
    }
    private fun report(reason:String):String=buildString{
        appendLine("StarV Virtual Display Explorer v1.6.2")
        appendLine("Android "+Build.VERSION.RELEASE+" SDK="+Build.VERSION.SDK_INT+"; secondary="+secondary+"; freeform="+freeform)
        appendLine("Private own-content displays, 640x360; "+reason)
        for(slot in slots){
            val actual=ProbeSession.actual[slot.index]
            appendLine("Panel "+(slot.index+1)+" target="+slot.id+" actual="+actual+" allowed="+slot.allowed+" launch="+slot.launch+
                " frames="+slot.frames+" ownTicks="+(ProbeSession.ticks[slot.index]?:0)+" ownPlacementVerified="+(slot.id>=0 && actual==slot.id))
        }
        appendLine("Min available RAM MB="+(if(minAvailableMb==Long.MAX_VALUE)"not measured" else minAvailableMb)+"; peak battery="+maxTemp+"; peak thermal="+maxThermal)
        append(log)
        appendLine("External app launch request is not proof of placement. Confirm visual content separately. No GPU frame timing or input-routing test.")
    }
    private fun stop(reason:String){
        if(!running || stopping)return
        stopping=true
        handler.removeCallbacks(sample)
        lastReport=report(reason)
        running=false
        ProbeSession.finish()
        for(slot in slots){
            runCatching{slot.display?.release()}
            slot.display=null
            runCatching{slot.surface?.release()}
            slot.surface=null
            slot.status.text="Panel "+(slot.index+1)+" — released"
        }
        stopping=false
        updateButtons()
        overview.text="Stopped: "+reason+"\nCopy diagnostic report to view results."
    }
    override fun onStop(){stop("Explorer no longer visible");super.onStop()}
    override fun onDestroy(){stop("Explorer destroyed");handler.removeCallbacksAndMessages(null);super.onDestroy()}
}
