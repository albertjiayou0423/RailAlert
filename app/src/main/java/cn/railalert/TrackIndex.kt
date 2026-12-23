package cn.railalert

import com.google.gson.JsonParser
import java.io.*
import java.util.zip.GZIPInputStream
import kotlin.math.*

data class TrackPoint(val code:String,val fractions:Map<String,Double>,val codes:List<String> = listOf(code))

class TrackIndex(private val open:(String)->InputStream) {
    fun locate(lat:Double,lon:Double):TrackPoint? {
        val scale=111195.0
        val east=scale*cos(Math.toRadians(lat))
        val stations=open("tracks.json").bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
        val grid=open("track_grid.json").bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
        val cell="${floor(lat*4).toInt()},${floor(lon*4).toInt()}"
        val codesInCell=grid[cell]?.asJsonArray?:return null
        val nearest=codesInCell.map { it.asString }.distinct().mapNotNull { code->
            val a=stations[code]?.asJsonArray?:return@mapNotNull null
            code to hypot((a[2].asDouble-lat)*scale,(a[3].asDouble-lon)*east)
        }.sortedBy { it.second }
        val all=mutableMapOf<String,Double>()
        val codes=mutableListOf<String>()
        for((code,_) in nearest){
            val a=stations[code].asJsonArray
            val bytes=ByteArray(a[1].asInt)
            DataInputStream(open("tracks.bin")).use {
                require(it.skipBytes(a[0].asInt)==a[0].asInt)
                it.readFully(bytes)
            }
            val hits=mutableMapOf<String,Double>()
            DataInputStream(GZIPInputStream(bytes.inputStream()).buffered()).use { data->
                while(true){
                    val size=try {data.readInt()} catch(_:EOFException){break}
                    val n=data.readInt()
                    val keys=ByteArray(size)
                    data.readFully(keys)
                    var best=120.0
                    var point=0.0
                    var first=-1
                    var last=-1
                    var x=0.0
                    var y=0.0
                    for(i in 0 until n){
                        val ny=(data.readInt()/1e5-lat)*scale
                        val nx=(data.readInt()/1e5-lon)*east
                        val dx=nx-x
                        val dy=ny-y
                        if(i>0){
                            val f=(-(x*dx+y*dy)/max(1e-9,dx*dx+dy*dy)).coerceIn(0.0,1.0)
                            val d=hypot(x+dx*f,y+dy*f)
                            if(d<120){
                                if(first<0) first=i
                                last=i
                                if(d<best){best=d;point=(i-1+f)/(n-1)}
                            }
                        }
                        x=nx
                        y=ny
                    }
                    if(first>=0 && last-first<=3 && point>0.001){
                        keys.decodeToString().split(',').forEach { hits[it]=point }
                    }
                }
            }
            if(hits.isNotEmpty()){codes.add(code);all.putAll(hits)}
        }
        return codes.firstOrNull()?.let { TrackPoint(it,all,codes) }
    }
}
