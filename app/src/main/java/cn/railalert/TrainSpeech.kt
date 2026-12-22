package cn.railalert

/** Spoken service prefixes used by Chinese railway announcements. */
fun spokenTrainNumber(number:String):String {
    val prefixes=mapOf('G' to "高",'D' to "动",'C' to "城",'Z' to "直",
        'T' to "特",'K' to "快",'S' to "市",'Y' to "游",'L' to "临")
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
