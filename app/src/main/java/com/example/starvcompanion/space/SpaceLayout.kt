package com.example.starvcompanion.space

import kotlin.math.*

enum class SpaceLayout(val label:String) {
    SINGLE("Single 16:9"), TRIPLE("Triple mirror"), ULTRAWIDE("Ultrawide 32:9")
}
enum class ContentFit { FIT, FILL }
data class WorldPoint(val x:Double,val y:Double,val z:Double)
data class SpacePanel(val width:Double,val height:Double,val distance:Double,val angle:Double=0.0,
    val showsContent:Boolean=true) {
    fun point(x:Double,y:Double):WorldPoint =
        WorldPoint(cos(angle)*x+sin(angle)*distance,y,-sin(angle)*x+cos(angle)*distance)
}
data class PanelImage(val width:Double,val height:Double,val u0:Float,val v0:Float,val u1:Float,val v1:Float)
fun spacePanels(layout:SpaceLayout,width:Double,distance:Double,spacing:Double,sideMirrors:Boolean):List<SpacePanel> {
    val w=width.coerceIn(.5,3.0)
    val z=distance.coerceIn(1.5,6.0)
    val h=w*9/16
    return when(layout){
        SpaceLayout.SINGLE -> listOf(SpacePanel(w,h,z))
        SpaceLayout.ULTRAWIDE -> listOf(SpacePanel(w*2,h,z))
        SpaceLayout.TRIPLE -> {
            // Each panel faces the viewer at the same radius. Leave an angular gap.
            val angle=2*atan(w/(2*z))+spacing.coerceIn(1.0,12.0)*PI/180
            listOf(SpacePanel(w,h,z,-angle,sideMirrors),SpacePanel(w,h,z),SpacePanel(w,h,z,angle,sideMirrors))
        }
    }
}
fun panelImage(panel:SpacePanel,sourceRatio:Double,fit:ContentFit):PanelImage {
    val ratio=sourceRatio.coerceIn(.05,20.0)
    val pw=panel.width;val ph=panel.height
    if(fit==ContentFit.FIT){
        val w=min(pw,ph*ratio)
        return PanelImage(w,w/ratio,0f,0f,1f,1f)
    }
    // Center crop the source texture, not stretch the image.
    val panelRatio=pw/ph
    val u=min(1.0,panelRatio/ratio)
    val v=min(1.0,ratio/panelRatio)
    return PanelImage(pw,ph,((1-u)/2).toFloat(),((1-v)/2).toFloat(),
        ((1+u)/2).toFloat(),((1+v)/2).toFloat())
}
