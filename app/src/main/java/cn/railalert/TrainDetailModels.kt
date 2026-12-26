package cn.railalert

import com.google.gson.JsonParser
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

/** Public 12306 train detail response. train_style is the assigned model when present;
 * jiaolu_train_style is a train formation/type and remains explicitly marked as reference.
 */
object TrainDetailModels {
    private const val endpoint="https://mobile.12306.cn/wxxcx/wechat/main/travelServiceQrcodeTrainInfo"

    fun parse(body:String,key:ModelKey):ModelRecord? {
        val root=JsonParser.parseString(body).asJsonObject
        if(root.getValueOrNull("status")!="true") return null
        val detail=root.getAsJsonObject("data")?.getAsJsonObject("trainDetail")?:return null
        val stops=detail.getAsJsonArray("stopTime")?:return null
        val rows=stops.mapNotNull { it.takeIf { value->value.isJsonObject }?.asJsonObject }
        val codes=(detail.getValueOrNull("stationTrainCodeAll").orEmpty().split('/').filter { it.isNotBlank() }+
            rows.mapNotNull { it.getValueOrNull("stationTrainCode") }).toSet()
        if(key.number !in codes) return null
        val matching=rows.filter { it.getValueOrNull("stationTrainCode")==key.number }
            .ifEmpty { rows }
        val assigned=matching.mapNotNull { validModel(it.getValueOrNull("train_style")) }.distinct()
        if(assigned.size==1) return ModelRecord(assigned.single(),"",key.day,"12306 车次详情")
        if(assigned.size>1) return null
        val formations=matching.mapNotNull { validModel(it.getValueOrNull("jiaolu_train_style")) }.distinct()
        val type=detail.getAsJsonObject("trainsetTypeInfo")?.getValueOrNull("trainsetTypeName")
            ?.let(::validModel)
        val formation=(formations+listOfNotNull(type)).distinct().singleOrNull()?:return null
        return ModelRecord(formation,"",key.day,"12306 车次编组",true)
    }

    fun fetch(key:ModelKey):ModelRecord? {
        require(key.number.matches(Regex("[A-Z]?[0-9]{1,5}")) && key.day.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        val startDay=key.day.replace("-","")
        val body="trainCode=${URLEncoder.encode(key.number,"UTF-8")}&startDay=$startDay"
        val conn=URL(endpoint).openConnection() as HttpsURLConnection
        try {
            conn.requestMethod="POST"
            conn.connectTimeout=8000
            conn.readTimeout=12000
            conn.instanceFollowRedirects=false
            conn.doOutput=true
            conn.setRequestProperty("Content-Type","application/x-www-form-urlencoded; charset=UTF-8")
            conn.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            check(conn.responseCode==200)
            val response=conn.inputStream.use { it.readBytesLimited(2*1024*1024) }.decodeToString()
            return parse(response,key)
        } finally { conn.disconnect() }
    }

    private fun com.google.gson.JsonObject.getValueOrNull(name:String):String? =
        get(name)?.takeIf { it.isJsonPrimitive && !it.isJsonNull }?.asString
}
