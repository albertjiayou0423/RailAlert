package cn.railalert

import com.google.gson.JsonParser
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class ModelKey(val number:String,val day:String)
data class ModelRecord(val model:String,val identifier:String,val date:String)

object TrainModels {
    private val identifier=Regex("^(CR[H]?\\d+[A-Z-]+)(\\d{4,5})$")
    fun parse(body:String,key:ModelKey):ModelRecord? {
        require(key.number.matches(Regex("[A-Z]?[0-9]{1,5}")) && key.day.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        val rows=JsonParser.parseString(body).asJsonArray
        val matches=rows.mapNotNull { row->
            val obj=row.takeIf { it.isJsonObject }?.asJsonObject?:return@mapNotNull null
            val date=obj["date"]?.takeIf { it.isJsonPrimitive }?.asString?.take(10)
            val number=obj["train_no"]?.takeIf { it.isJsonPrimitive }?.asString
            val emu=obj["emu_no"]?.takeIf { it.isJsonPrimitive }?.asString
            if(date!=key.day || number!=key.number || emu==null) return@mapNotNull null
            val model=identifier.matchEntire(emu)?.groupValues?.get(1)?:return@mapNotNull null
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
private fun java.io.InputStream.readBytesLimited(limit:Int):ByteArray {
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
