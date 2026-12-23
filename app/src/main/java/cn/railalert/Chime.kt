package cn.railalert

/** CC0 samples by Qvantor, made in Chisper. Mono 24 kHz signed little-endian PCM. */
enum class Chime(val label:String,val asset:String) {
    APPROACH("接近","ui-modal-open-chime"),
    EARLY("进入预警距离","ui-hover-glass-ping"),
    SOON("剩余 50%","ui-toast-notification"),
    NEAR("剩余 25%","ui-click-wooden"),
    IMMINENT("剩余 10%","ui-button-press-deep"),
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

    }
}
