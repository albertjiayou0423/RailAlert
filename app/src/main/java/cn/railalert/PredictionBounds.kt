package cn.railalert

import kotlin.math.sqrt

/** Assumed modelling limits. These are not measured vehicle or infrastructure limits. */
data class MotionLimits(val acceleration:Double,val braking:Double,val speed:Double) {
    companion object {
        fun forService(number:String)=if(number.firstOrNull() in listOf('G','C','D','S'))
            MotionLimits(.82,.92,360/3.6) else MotionLimits(.49,.65,180/3.6)
    }
}

data class ArrivalWindow(val earliest:Double,val latest:Double)

object PredictionBounds {
    /** Minimum travel time from rest with a constant acceleration bound and speed cap. */
    fun minimumTime(distance:Double,acceleration:Double,speed:Double):Double {
        require(distance.isFinite() && distance>=0 && acceleration.isFinite() && acceleration>0 &&
            speed.isFinite() && speed>0)
        val rampDistance=speed*speed/(2*acceleration)
        return if(distance<=rampDistance) sqrt(2*distance/acceleration)
            else speed/acceleration+(distance-rampDistance)/speed
    }

    /** Necessary kinematic bounds conditional on fixed endpoint times and assumed limits.
     * No probability or coverage guarantee is implied.
     */
    fun atFraction(distance:Double,duration:Double,fraction:Double,limits:MotionLimits):ArrivalWindow? {
        if(!distance.isFinite() || distance<=0 || !duration.isFinite() || duration<=0 ||
            !fraction.isFinite() || fraction !in 0.0..1.0) return null
        val earliest=minimumTime(distance*fraction,limits.acceleration,limits.speed)
        val latest=duration-minimumTime(distance*(1-fraction),limits.braking,limits.speed)
        return if(earliest<=latest) ArrivalWindow(earliest,latest) else null
    }
}
