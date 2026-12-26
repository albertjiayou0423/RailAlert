package cn.railalert

/** Broad service category, independent of the actual locomotive or EMU model. */
fun passengerTrainType(number:String):String = when(number.trim().firstOrNull()?.uppercaseChar()){
    'G'->"高速动车组"
    'D'->"动车组"
    'C'->"城际列车"
    'S'->"市郊列车"
    'N'->"快速旅客列车"
    'V'->when(number.trim().drop(1).substringBefore('/').toIntOrNull()?:0){
        in 6001..6998->"普通旅客快车"
        in 7001..7998->"普通旅客慢车"
        else->"普速旅客列车"
    }
    'Z','T','K'->"普速客车"
    'Y'->"旅游列车"
    else->"旅客列车"
}

/** Spoken service prefixes used by Chinese railway announcements. */
fun spokenTrainNumber(number:String):String {
    val prefixes=mapOf('G' to "高",'D' to "动",'C' to "城",'Z' to "直",
        'T' to "特",'K' to "快",'S' to "市",'Y' to "游",'L' to "临",
        'N' to "恩",'V' to "维")
    val digits="零一二三四五六七八九"
    return number.trim().map { c->
        when(c){
            in '0'..'9' -> digits[c-'0'].toString()
            '/' -> "斜杠"
            else -> prefixes[c.uppercaseChar()]?:c.toString()
        }
    }.joinToString("")
}

/** Accept explicit model identifiers from a source, never infer them from a service prefix. */
fun validModel(value:String?):String? = value?.trim()?.takeIf {
    it.length in 3..32 && Regex("[A-Za-z0-9][A-Za-z0-9 ._()/（）-]*").matches(it) &&
        it.any { c->c.isDigit() }
}

/** Keep source identifiers intact for matching; use this only for user-facing text. */
fun displayTrainModel(value:String?):String = value.orEmpty().trim()
    .replace('_',' ')
    .replace(Regex("\\s+")," ")

fun displayModelLabel(record:ModelRecord?,fallback:String?):String {
    if(record==null) return displayTrainModel(fallback).ifBlank { "--" }
    val model=displayTrainModel(record.model)
    return when {
        record.source in setOf("12306 交路车体","12306 车次编组")->"车厢编组 $model"
        record.reference->"时刻表参考 $model"
        else->model
    }
}
