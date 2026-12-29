package com.example.starvcompanion.glasses

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.*

data class ImuPose(val count: Int, val ready: Boolean, val ax: Double, val ay: Double, val az: Double,
    val gx: Double, val gy: Double, val gz: Double,
    val yaw: Double, val pitch: Double, val roll: Double,
    val qw: Double = 1.0, val qx: Double = 0.0, val qy: Double = 0.0, val qz: Double = 0.0, val deviceHz: Double = 0.0, val gaps: Int = 0, val rejected: Int = 0, val headingChange: Double = 0.0)

private data class Vec(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Vec) = Vec(x+o.x,y+o.y,z+o.z)
    operator fun minus(o: Vec) = Vec(x-o.x,y-o.y,z-o.z)
    operator fun times(s: Double) = Vec(x*s,y*s,z*s)
    fun norm() = sqrt(x*x+y*y+z*z)
    fun unit() = if (norm()>1e-9) this*(1/norm()) else this
    fun cross(o: Vec) = Vec(y*o.z-z*o.y,z*o.x-x*o.z,x*o.y-y*o.x)
}
private data class Quat(val w: Double,val x: Double,val y: Double,val z: Double) {
    operator fun times(q: Quat) = Quat(w*q.w-x*q.x-y*q.y-z*q.z,
        w*q.x+x*q.w+y*q.z-z*q.y,w*q.y-x*q.z+y*q.w+z*q.x,w*q.z+x*q.y-y*q.x+z*q.w)
    fun conjugate() = Quat(w,-x,-y,-z)
    fun unit(): Quat {
        val n=sqrt(w*w+x*x+y*y+z*z)
        return if(n>1e-9) Quat(w/n,x/n,y/n,z/n) else Quat(1.0,0.0,0.0,0.0)
    }
    fun rotate(v: Vec): Vec {
        val q=this*Quat(0.0,v.x,v.y,v.z)*conjugate()
        return Vec(q.x,q.y,q.z)
    }
}
class ImuTracker {
    private var count=0
    private var rejected=0
    private var gaps=0
    private var lastSeq=-1
    private var firstTime=-1L
    private var lastTime=-1L
    private var calCount=0
    private var biasSum=Vec(0.0,0.0,0.0)
    private var gravitySum=Vec(0.0,0.0,0.0)
    private var bias=Vec(0.0,0.0,0.0)
    private var gravity=Vec(0.0,0.0,1.0)
    private var q=Quat(1.0,0.0,0.0,0.0)
    private var ready=false
    private var latest: ImuPose?=null
    private var warmup=0
    private var stationarySamples=0
    private var maximumHeading=0.0

    fun accept(data: ByteArray): ImuPose? {
        // 42/03 02: sample capture indicates six little-endian float32 values.
        if(data.size!=64 || data[0]!=0x42.toByte() || data[3]!=0x27.toByte() ||
            data[4]!=3.toByte() || data[5]!=2.toByte() || data[40]!=0xff.toByte()) return null
        val expected=((data[1].toInt() and 255) shl 8) or (data[2].toInt() and 255)
        val sum=(data[0].toInt() and 255)+(3 until 40).sumOf{data[it].toInt() and 255}
        if(expected!=sum) { rejected++; return null }
        val b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val v=DoubleArray(6){b.getFloat(8+it*4).toDouble()}
        if(v.any{!it.isFinite()} || v.take(3).any{abs(it)>200} || v.drop(3).any{abs(it)>100}) {rejected++;return null}
        val a=Vec(v[0],v[1],v[2]); val g=Vec(v[3],v[4],v[5])
        val micros=b.getInt(32).toLong() and 0xffffffffL
        val seconds=b.getInt(36).toLong() and 0xffffffffL
        if(micros>=1000000L){rejected++;return null}
        val time=seconds*1000000L+micros
        val seq=data[6].toInt() and 255
        val delta=if(lastTime<0) 0L else time-lastTime
        if(lastTime>=0 && delta<=0){rejected++;return null}
        if(lastSeq>=0) { val step=(seq-lastSeq+256)%256; if(step>1) gaps+=step-1 }
        lastSeq=seq; lastTime=time; count++
        if(firstTime<0) firstTime=time
        if(!ready){
            if(time-firstTime<1000000L) { warmup++ }
            else if(g.norm()<0.15 && a.norm() in 7.0..12.0) {
                biasSum=biasSum+g; gravitySum=gravitySum+a; calCount++
            } else {
                biasSum=Vec(0.0,0.0,0.0); gravitySum=biasSum; calCount=0
            }
            if(calCount>=250){
                bias=biasSum*(1.0/calCount)
                gravity=gravitySum.unit()
                q=Quat(1.0,0.0,0.0,0.0); ready=true
            }
        } else if(delta in 1L..50000L) {
            val dt=delta/1000000.0
            var omega=g-bias
            // Assumes rad/s, m/s^2 and right-handed axes. Gravity corrects tilt,
            // not heading; yaw remains relative and can drift.
            if(a.norm() in 8.0..11.5) {
                val predicted=q.conjugate().rotate(gravity)
                omega=omega+a.unit().cross(predicted)*0.8
            }
            val angle=omega.norm()*dt
            if(angle>1e-10){
                val axis=omega.unit();val h=angle/2
                q=(q*Quat(cos(h),axis.x*sin(h),axis.y*sin(h),axis.z*sin(h))).unit()
            }
        }
        val roll=atan2(2*(q.w*q.x+q.y*q.z),1-2*(q.x*q.x+q.y*q.y))*180/PI
        val pitch=asin((2*(q.w*q.y-q.z*q.x)).coerceIn(-1.0,1.0))*180/PI
        val yaw=atan2(2*(q.w*q.z+q.x*q.y),1-2*(q.y*q.y+q.z*q.z))*180/PI
        val rate=if(time>firstTime)(count-1)*1000000.0/(time-firstTime) else 0.0
        val twist=2*atan2(q.x*gravity.x+q.y*gravity.y+q.z*gravity.z,q.w)*180/PI
        val heading=((twist+540)%360)-180
        if(ready){
            if((g-bias).norm()<0.04 && a.norm() in 8.8..10.8)stationarySamples++
            maximumHeading=max(maximumHeading,abs(heading))
        }
        return ImuPose(count,ready,a.x,a.y,a.z,g.x,g.y,g.z,yaw,pitch,roll,q.w,q.x,q.y,q.z,rate,gaps,rejected,heading).also{latest=it}
    }

    fun summary(): String {
        val p=latest ?: return "Decoded samples=$count checksum/format rejected=$rejected"
        val rate=if(lastTime>firstTime) (count-1)*1000000.0/(lastTime-firstTime) else 0.0
        return String.format(Locale.US,
            "Decoded=%d rejected=%d sequenceGaps=%d deviceRate=%.1f Hz calibrated=%s\nLast accel=(%.3f, %.3f, %.3f) gyro=(%.3f, %.3f, %.3f)\nRelative sensor-axis yaw=%.2f pitch=%.2f roll=%.2f (degrees, provisional)",
            count,rejected,gaps,rate,ready,p.ax,p.ay,p.az,p.gx,p.gy,p.gz,p.yaw,p.pitch,p.roll)+String.format(Locale.US,"\nWarm-up samples=%d; low-motion samples=%d; relative heading change=%.3f deg; max absolute heading change=%.3f deg (drift only if stationary)",warmup,stationarySamples,p.headingChange,maximumHeading)
    }
}
