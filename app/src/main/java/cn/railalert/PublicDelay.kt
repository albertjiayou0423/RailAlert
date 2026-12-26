package cn.railalert

import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import java.io.InputStream
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt

object PublicDelay {
    fun fetch(board:StationBoard):StationBoard {
        val c=URL("https://yupiao.info/api/delay/live").openConnection() as HttpsURLConnection
        try {
            c.connectTimeout=8000
            c.readTimeout=12000
            c.instanceFollowRedirects=false
            c.useCaches=false
            check(c.responseCode==200)
            return c.inputStream.use { parse(board,it,System.currentTimeMillis()/1000) }
        } finally { c.disconnect() }
    }

    fun parse(board:StationBoard,input:InputStream,now:Long):StationBoard {
        val today=Instant.ofEpochSecond(now).atZone(china).toLocalDate()
        val legs=board.segments.flatMap { leg->
            leg.dates.filter { it in today.minusDays(3).format(BASIC_ISO_DATE)..today.format(BASIC_ISO_DATE) }
                .map { (leg.number+"|"+LocalDate.parse(it,BASIC_ISO_DATE)) to leg }
        }.groupBy({it.first},{it.second})
        val changes=mutableMapOf<String,Adjustment>()
        var revision=0L
        var stamp=0L
        var version=0
        var date=""
        var mode=""
        var count=0
        val bounded=object:java.io.FilterInputStream(input){
            var total=0
            override fun read(b:ByteArray,off:Int,len:Int):Int {
                val n=super.read(b,off,len)
                if(n>0) total+=n
                require(total<=16*1024*1024)
                return n
            }
        }
        JsonReader(bounded.bufferedReader()).use { reader->
            reader.beginObject()
            while(reader.hasNext()) when(reader.nextName()){
                "v"->version=reader.nextInt()
                "date"->date=reader.nextString()
                "mode"->mode=reader.nextString()
                "ts"->stamp=reader.nextDouble().toLong()
                "rev"->revision=reader.nextLong()
                "runs"->{
                    reader.beginObject()
                    while(reader.hasNext()){
                        val key=reader.nextName()
                        count++
                        val leg=legs[key]?.singleOrNull()
                        if(leg==null){reader.skipValue();continue}
                        val run=JsonParser.parseReader(reader).asJsonObject
                        val id=key.substringAfter('|').replace("-","")+"/"+leg.number
                        if(run["stop"]?.asInt==1){
                            val obs=run["obs"]?.takeIf { it.isJsonArray }?.asJsonArray?.get(0)?.asLong
                            if(obs!=null && obs in now-900..now+30) changes[id]=Adjustment(0,0,true,obs)
                            continue
                        }
                        val rows=run["s"]?.asJsonArray?.map { it.asJsonArray }?:continue
                        fun offset(name:String,column:Int):Pair<Int,Long>? {
                            val r=rows.singleOrNull { it.size()>=6 && it[0].asString==name }?:return null
                            if(r[column].isJsonNull || r[5].isJsonNull) return null
                            val observed=r[5].asLong
                            val minutes=r[column].asDouble
                            if(observed !in now-900..now+30 || minutes !in -60.0..360.0) return null
                            return (minutes*60).roundToInt() to observed
                        }
                        val arr=offset(leg.to.ifEmpty {board.station},1)
                        val dep=offset(leg.from,2)
                        val anchor=arr?:dep?:continue
                        val start=dep?.first?:anchor.first
                        if(leg.arrive+anchor.first<=leg.depart+start) continue
                        val model=validModel(run["model"]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
                            ?:run["trainStyle"]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString)
                        changes[id]=Adjustment(start,anchor.first,false,minOf(anchor.second,dep?.second?:anchor.second),
                            model,arrivalObserved=arr!=null)
                    }
                    reader.endObject()
                }
                else->reader.skipValue()
            }
            reader.endObject()
            require(reader.peek()==com.google.gson.stream.JsonToken.END_DOCUMENT)
        }
        require(count>0 && version==1 && mode=="full" && date==today.toString() && revision>0)
        require(stamp in now-900..now+30)
        return board.fromPublic(StationUpdates(revision,changes),stamp)
    }
}
