package cn.railalert

import com.google.gson.JsonParser
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** The station screen may report a reference formation in train_style.
 * jiaolu_train_style can describe passenger coaches, so it is never used as a locomotive model.
 */
object StationModels {
    private val cache=linkedMapOf<String,Pair<Long,String>>()
    private var lastRequest=0L
    fun parse(body:String, key:ModelKey, station:String):ModelRecord? {
        val root=JsonParser.parseString(body).asJsonObject
        if(root["status"]?.asBoolean!=true) return null
        val rows=root["data"]?.takeIf { it.isJsonArray }?.asJsonArray?:return null
        return rows.mapNotNull { item->
            val row=item.takeIf { it.isJsonObject }?.asJsonObject?:return@mapNotNull null
            fun value(name:String)=row[name]?.takeIf { it.isJsonPrimitive }?.asString
            if(value("station_train_code")!=key.number || value("station_telecode")!=station ||
                value("start_train_date")!=key.day.replace("-","")) return@mapNotNull null
            val model=validModel(value("train_style"))?:run {
                val coach=validModel(value("jiaolu_train_style"))
                    ?.takeIf { it.matches(Regex("25[A-Z][A-Z0-9-]*")) }?:return@mapNotNull null
                return@mapNotNull ModelRecord(coach,"",key.day,"12306 交路车体",true)
            }
            ModelRecord(model,"",key.day,"12306 车站大屏",true)
        }.distinct().singleOrNull()
    }

    @Synchronized fun fetch(key:ModelKey,station:String,stationDay:String):ModelRecord? {
        require(station.matches(Regex("[A-Z]{3}")) && stationDay.matches(Regex("\\d{8}")))
        val cacheKey="$station/$stationDay"
        fun now()=System.nanoTime()/1_000_000
        cache[cacheKey]?.takeIf { now()-it.first<300000 }?.let { return parse(it.second,key,station) }
        val wait=5000-(now()-lastRequest)
        if(wait>0) Thread.sleep(wait)
        lastRequest=now()
        val url="https://mobile.12306.cn/wxxcx/wechat/bigScreen/queryTrainByStation?train_start_date=$stationDay&train_station_code=$station"
        val conn=URL(url).openConnection() as HttpsURLConnection
        try {
            conn.requestMethod="POST"
            conn.connectTimeout=8000
            conn.readTimeout=12000
            conn.instanceFollowRedirects=false
            check(conn.responseCode==200)
            val bytes=conn.inputStream.use { it.readBytesLimited(4*1024*1024) }
            val body=bytes.decodeToString()
            if(cache.size>=3) cache.remove(cache.keys.first())
            cache[cacheKey]=now() to body
            return parse(body,key,station)
        } finally { conn.disconnect() }
    }
}
