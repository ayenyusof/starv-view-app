package com.example.starvcompanion.ui.screens

import android.app.Presentation
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.hardware.display.DisplayManager
import android.os.Bundle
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
import androidx.compose.ui.draw.clipToBounds
import com.example.starvcompanion.space.ScreenCaptureService
import kotlinx.coroutines.delay
import java.util.Locale

private enum class StereoPattern(val label:String){ ALIGN("Eye identification"), ZERO("Zero disparity"), DEPTH("Small stereo disparity") }
private data class StereoConfig(val pattern:StereoPattern=StereoPattern.ALIGN,val swap:Boolean=false,val disparity:Float=0f)

private class StereoPatternView(context:Context):View(context){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    var config=StereoConfig()
        set(value){field=value;invalidate()}
    var onDimensions:((Int,Int)->Unit)?=null
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);onDimensions?.invoke(w,h)}
    override fun onDraw(c:Canvas){
        super.onDraw(c);c.drawColor(Color.rgb(9,15,24))
        val ew=width/2f;val eh=height.toFloat()
        if(ew<=0 || eh<=0)return
        for(slot in 0..1){
            val eye=if(config.swap)1-slot else slot
            c.save();c.translate(slot*ew,0f);c.clipRect(0f,0f,ew,eh)
            val w=minOf(ew,eh*16f/9f);val h=w*9f/16f
            c.translate((ew-w)/2,(eh-h)/2);c.scale(w/1920f,h/1080f)
            p.style=Paint.Style.FILL;p.color=Color.rgb(15,23,36);c.drawRect(0f,0f,1920f,1080f,p)
            p.style=Paint.Style.STROKE;p.strokeWidth=4f;p.color=Color.rgb(63,85,105)
            for(x in 120..1800 step 120)c.drawLine(x.toFloat(),0f,x.toFloat(),1080f,p)
            for(y in 120..960 step 120)c.drawLine(0f,y.toFloat(),1920f,y.toFloat(),p)
            p.color=Color.WHITE;c.drawRect(20f,20f,1900f,1060f,p)
            p.style=Paint.Style.FILL;p.textAlign=Paint.Align.CENTER;p.textSize=58f
            if(config.pattern==StereoPattern.ALIGN){
                p.color=if(eye==0)Color.rgb(110,195,255) else Color.rgb(255,186,110)
                c.drawText(if(eye==0)"LEFT EYE" else "RIGHT EYE",960f,200f,p)
                c.drawText(if(eye==0)"L" else "R",960f,540f,p)
            }else{
                p.color=Color.WHITE;c.drawText("STEREO REFERENCE",960f,200f,p)
                p.style=Paint.Style.STROKE;p.strokeWidth=8f;c.drawCircle(960f,540f,260f,p)
                p.style=Paint.Style.FILL;p.color=Color.rgb(126,220,205)
                val shift=if(config.pattern==StereoPattern.DEPTH)(if(eye==0)1f else -1f)*config.disparity/2f else 0f
                c.drawRect(860f+shift,440f,1060f+shift,640f,p)
            }
            p.style=Paint.Style.FILL;p.color=Color.WHITE;p.textSize=36f
            c.drawText("1920 x 1080 eye reference",960f,1000f,p);c.restore()
        }
    }
}

private class StereoPresentation(context:Context,display:Display,initial:StereoConfig,
    val dimensions:(Int,Int)->Unit):Presentation(context,display){
    private lateinit var pattern:StereoPatternView
    private var current=initial
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        pattern=StereoPatternView(context).apply{config=current;onDimensions=dimensions}
        setContentView(pattern)
        window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT)
    }
    fun update(c:StereoConfig){current=c;if(::pattern.isInitialized)pattern.config=c}
}

@Composable
fun StereoExplorerScreen(onBack:()->Unit){
    val context=LocalContext.current
    val dm=remember(context){context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager}
    fun displays()=dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).filter{
        it.isValid && it.displayId!=Display.DEFAULT_DISPLAY && it.displayId!=ScreenCaptureService.captureDisplayId && it.name!="StarV local capture"
    }
    var available by remember {mutableStateOf(displays())}
    var selected by remember {mutableStateOf<Int?>(null)}
    var presentation by remember {mutableStateOf<StereoPresentation?>(null)}
    var config by remember {mutableStateOf(StereoConfig())}
    var rendered by remember {mutableStateOf("not measured")}
    var status by remember {mutableStateOf("Idle")}
    var seconds by remember {mutableStateOf(0)}
    val sharing by ScreenCaptureService.active.collectAsState()
    val events=remember {mutableStateListOf<String>()}
    fun record(s:String){if(events.size>=60)events.removeAt(0);events.add(s)}
    fun stop(reason:String){val p=presentation;presentation=null;p?.dismiss();status=reason;record(reason)}
    fun modeText(m:Display.Mode)=m.physicalWidth.toString()+"x"+m.physicalHeight+"@"+String.format(Locale.US,"%.1f",m.refreshRate)
    fun describe(d:Display)=d.name+" id="+d.displayId+" active="+modeText(d.mode)+"; supported=["+d.supportedModes.joinToString{modeText(it)}+"]"
    fun rescan(){
        available=displays()
        if(available.none{it.displayId==selected})selected=null
        record("Scan: "+available.size+"\n"+available.joinToString("\n"){describe(it)})
    }
    DisposableEffect(dm){
        val listener=object:DisplayManager.DisplayListener{
            override fun onDisplayAdded(id:Int){rescan()}
            override fun onDisplayRemoved(id:Int){if(presentation?.display?.displayId==id)stop("Display disconnected");rescan()}
            override fun onDisplayChanged(id:Int){rescan()}
        }
        dm.registerDisplayListener(listener,Handler(Looper.getMainLooper()));rescan()
        onDispose{dm.unregisterDisplayListener(listener);presentation?.dismiss()}
    }
    SideEffect{presentation?.update(config)}
    LaunchedEffect(presentation){
        if(presentation!=null){
            seconds=0
            repeat(60){delay(1000);seconds=it+1}
            stop("60-second preview completed")
        }
    }
    LaunchedEffect(sharing){if(sharing && presentation!=null)stop("Screen sharing became active")}
    val d=available.firstOrNull{it.displayId==selected}
    val mode=d?.mode
    val physicalSbs=mode?.physicalWidth==3840 && mode?.physicalHeight==1080
    val supportedSbs=d?.supportedModes?.any{it.physicalWidth==3840 && it.physicalHeight==1080}==true
    Column(Modifier.fillMaxSize().clipToBounds().padding(horizontal=12.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedButton(onClick={stop("User returned to menu");onBack()}){Text("AR Space menu")}
            Text("Stereo Explorer v1.7.0",style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Static side-by-side test. Stop Workspace sharing first. Use existing Glasses > 3D (side-by-side) switch manually. This explorer sends no USB commands. Return to 2D after testing. Use seated; stop if uncomfortable or double vision occurs.")
            Text("External displays: "+available.size)
            OutlinedButton(onClick={rescan()}){Text("Rescan displays")}
            for(display in available){
                FilterChip(selected=selected==display.displayId,enabled=presentation==null,onClick={selected=display.displayId},label={Text(display.name+" · "+modeText(display.mode))})
            }
            if(d!=null){
                Text(describe(d),style=MaterialTheme.typography.bodySmall)
                Text("3840 × 1080 advertised: "+supportedSbs+" · active: "+physicalSbs)
                if(!physicalSbs)Text("Not full-resolution SBS. Scaled pattern only; do not treat it as a stereo pass.",color=MaterialTheme.colorScheme.error)
            }
            Text("Pattern")
            StereoPattern.entries.forEach{item->
                FilterChip(selected=config.pattern==item,onClick={config=config.copy(pattern=item,disparity=0f)},label={Text(item.label)})
            }
            FilterChip(selected=config.swap,onClick={config=config.copy(swap=!config.swap)},label={Text("Swap left / right")})
            if(config.pattern==StereoPattern.DEPTH){
                Text("Total disparity: "+config.disparity.toInt()+" reference pixels (start at 0)")
                Slider(value=config.disparity,onValueChange={config=config.copy(disparity=it)},valueRange=-16f..16f,steps=15)
            }
            Box(Modifier.fillMaxWidth().height(100.dp).clipToBounds()){
                AndroidView(factory={StereoPatternView(it)},update={it.config=config},modifier=Modifier.fillMaxSize())
            }
            Button(enabled=d!=null && presentation==null && !sharing,onClick={
                val target=d ?: return@Button
                try{
                    rendered="awaiting layout"
                    val p=StereoPresentation(context,target,config){w,h->rendered=w.toString()+"x"+h;record("Surface "+rendered)}
                    p.setOnDismissListener{if(presentation===p){presentation=null;status="Presentation closed";record(status)}}
                    p.show();presentation=p;status="Preview running";record("Started: "+describe(target))
                }catch(e:Exception){status="Preview failed: "+e.javaClass.simpleName;record(status)}
            },modifier=Modifier.fillMaxWidth()){Text("Start external SBS preview (60s)")}
            if(sharing)Text("Stop screen sharing to enable preview.")
            OutlinedButton(enabled=presentation!=null,onClick={stop("User stopped preview")},modifier=Modifier.fillMaxWidth()){Text("Stop preview")}
            Text(status+" · "+seconds+" s · actual surface "+rendered)
            OutlinedButton(onClick={
                val report="StarV Stereo Explorer v1.7.0\n"+available.joinToString("\n"){describe(it)}+
                    "\nselected="+selected+" activeSbs="+physicalSbs+" advertisedSbs="+supportedSbs+
                    "\nSurface="+rendered+" pattern="+config.pattern.label+" swap="+config.swap+" disparity="+config.disparity+
                    "\nStatus="+status+"\n"+events.joinToString("\n")+
                    "\nStatic pattern only; no IMU, capture, automatic mode switch or optical stereo verification."
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("StarV stereo report",report))
            },modifier=Modifier.fillMaxWidth()){Text("Copy stereo report")}
        }
    }
}
