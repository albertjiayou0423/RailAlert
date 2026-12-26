package cn.railalert

import com.google.gson.JsonParser
import java.time.LocalDate
import java.time.ZoneId
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class ModelKey(val number:String,val day:String)
data class ModelRecord(val model:String,val identifier:String,val date:String,
    val source:String="rail.re",val reference:Boolean=false)

object TrainModels {
    private val modelFamily="(?:CRH?\\d+[A-Z][A-Z0-9-]*|HXD\\d+[A-Z][A-Z0-9-]*|HXN\\d+[A-Z][A-Z0-9-]*|SS\\d+[A-Z-]*|DF\\d+[A-Z-]*|FXD\\d+[A-Z-]*|ND\\d+[A-Z-]*|NJ\\d+[A-Z-]*)"
    private val identifier=Regex("^($modelFamily)(\\d{4,5})$")
    private val separated=Regex("^($modelFamily)-(\\d{4,5})$")
    private fun modelOf(code:String):String? =
        separated.matchEntire(code)?.groupValues?.get(1)?:identifier.matchEntire(code)?.groupValues?.get(1)

    fun parseTrackerHistory(body:String,key:ModelKey):ModelRecord? {
        val root=JsonParser.parseString(body).asJsonObject
        if(root["ok"]?.asBoolean!=true) return null
        val data=root["data"].asJsonObject
        val code=data["trainCode"]?.asJsonObject?:return null
        if(code["prefix"].asString+code["number"].asString!=key.number) return null
        val day=LocalDate.parse(key.day).toEpochDay()
        val mappings=data["emuCodeMappings"]?.asJsonObject?:return null
        return data["items"].asJsonArray.mapNotNull { item->
            val row=item.asJsonObject
            if(row["serviceDay"].asLong!=day) return@mapNotNull null
            val emu=mappings[row["emuId"].asString]?.asString?:return@mapNotNull null
            val model=modelOf(emu)?:return@mapNotNull null
            ModelRecord(model,emu,key.day,"Open CRH Tracker")
        }.distinct().singleOrNull()
    }

    fun parseTrackerReference(body:String,key:ModelKey):ModelRecord? {
        val root=JsonParser.parseString(body).asJsonObject
        if(root["ok"]?.asBoolean!=true) return null
        val data=root["data"].asJsonObject
        val code=data["requestTrainCode"]?.asJsonObject?:return null
        if(code["prefix"].asString+code["number"].asString!=key.number) return null
        val models=data["referenceModels"]?.asJsonArray?:return null
        val model=models.mapNotNull { validModel(it.asJsonObject["model"]?.asString) }
            .distinct().singleOrNull()?:return null
        return ModelRecord(model,"",key.day,"Open CRH Tracker",true)
    }

    private var lastTrackerRequest=0L
    @Synchronized private fun trackerGet(path:String):String {
        val wait=6500L-(System.nanoTime()/1_000_000-lastTrackerRequest)
        if(wait>0) Thread.sleep(wait)
        lastTrackerRequest=System.nanoTime()/1_000_000
        return get("https://crh.lihugang.top/api/v2/$path")
    }
    private fun get(address:String):String {
        val conn=URL(address).openConnection() as HttpsURLConnection
        try {
            conn.connectTimeout=8000
            conn.readTimeout=10000
            conn.instanceFollowRedirects=false
            check(conn.responseCode==200)
            return conn.inputStream.use { it.readBytesLimited(128*1024) }.decodeToString()
        } finally { conn.disconnect() }
    }
    fun fetchWithFallback(key:ModelKey):ModelRecord? {
        require(key.number.matches(Regex("[A-Z]?[0-9]{1,5}")))
        val primary=runCatching { fetch(key) }.getOrNull()
        if(primary!=null) return primary
        val day=LocalDate.parse(key.day)
        val start=day.atStartOfDay(ZoneId.of("Asia/Shanghai")).toEpochSecond()
        val end=day.plusDays(1).atStartOfDay(ZoneId.of("Asia/Shanghai")).toEpochSecond()-1
        val history=runCatching {
            parseTrackerHistory(trackerGet("history/train/${key.number}?start=$start&end=$end&limit=200"),key)
        }.getOrNull()
        if(history!=null) return history
        return runCatching {
            parseTrackerReference(trackerGet("timetable/train/${key.number}/current"),key)
        }.getOrNull()
    }
    fun parse(body:String,key:ModelKey):ModelRecord? {
        require(key.number.matches(Regex("[A-Z]?[0-9]{1,5}")) && key.day.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        val rows=JsonParser.parseString(body).asJsonArray
        val matches=rows.mapNotNull { row->
            val obj=row.takeIf { it.isJsonObject }?.asJsonObject?:return@mapNotNull null
            val date=obj["date"]?.takeIf { it.isJsonPrimitive }?.asString?.take(10)
            val number=obj["train_no"]?.takeIf { it.isJsonPrimitive }?.asString
            val emu=obj["emu_no"]?.takeIf { it.isJsonPrimitive }?.asString
            if(date!=key.day || number!=key.number || emu==null) return@mapNotNull null
            val model=modelOf(emu)?:return@mapNotNull null
            ModelRecord(model,emu,date)
        }.distinct()
        return matches.singleOrNull()
    }
    fun fetch(key:ModelKey):ModelRecord? {
        require(key.number.matches(Regex("[A-Z]?[0-9]{1,5}")))
        val conn=URL("https://api.rail.re/train/${key.number}").openConnection() as HttpsURLConnection
        try {
            conn.connectTimeout=8000
            conn.readTimeout=10000
            conn.instanceFollowRedirects=false
            check(conn.responseCode==200)
            val bytes=conn.inputStream.use { it.readBytesLimited(128*1024) }
            return parse(bytes.decodeToString(),key)
        } finally { conn.disconnect() }
    }
}
internal fun java.io.InputStream.readBytesLimited(limit:Int):ByteArray {
    val out=java.io.ByteArrayOutputStream()
    val buf=ByteArray(4096)
    while(true){
        val n=read(buf)
        if(n<0) break
        require(out.size()+n<=limit)
        out.write(buf,0,n)
    }
    return out.toByteArray()
}
