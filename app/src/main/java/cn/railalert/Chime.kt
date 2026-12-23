package cn.railalert

/** CC0 samples by Qvantor, made in Chisper. Mono 24 kHz signed little-endian PCM. */
enum class Chime(val label:String,val asset:String) {
    APPROACH("接近","ui-modal-open-chime"),
    EARLY("60 秒","ui-hover-glass-ping"),
    SOON("30 秒","ui-toast-notification"),
    NEAR("15 秒","ui-click-wooden"),
    IMMINENT("5 秒","ui-button-press-deep"),
    PASS("经过","ui-pop-up-close"),
    UNKNOWN("异常","ui-hover-digital-blip"),
    CONFIRM("确认","ui-click-crisp");

    companion object {
        const val RATE=24000
        fun forState(state:Phase)=when(state) {
            Phase.PASSED_CONFIRMED,Phase.PASSED_ESTIMATED->PASS
            Phase.UNAVAILABLE,Phase.DATA_STALE->UNKNOWN
            else->APPROACH
        }
        fun countdown(seconds:Double):Chime?=when {
            seconds<=0 -> null
            seconds<=5 -> IMMINENT
            seconds<=15 -> NEAR
            seconds<=30 -> SOON
            seconds<=60 -> EARLY
            else -> null
        }
    }
}
