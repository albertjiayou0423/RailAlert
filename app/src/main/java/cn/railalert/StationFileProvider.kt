package cn.railalert

import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** User-selected document, read only while visible. Never retain the URI after process exit. */
class StationFileProvider(
    baseline:StationBoard,
    private val open:()->InputStream,
    private val now:()->Long={System.currentTimeMillis()/1000}
):AuthorizedRealtimeProvider {
    private var current=baseline.withoutUpdates()
    private var accepted:String?=null
    val revision get()=current.updates.revision
    override suspend fun refresh(sinceRevision:Long?):Long {
        val original=current
        require(sinceRevision==null || sinceRevision==revision)
        val last=accepted
        val (next,body)=withContext(Dispatchers.IO) {
            val input=open().use { stream->
                val buffer=ByteArray(1024*1024+1)
                var used=0
                while(used<buffer.size) {
                    val n=stream.read(buffer,used,buffer.size-used)
                    if(n<0) break
                    require(n>0)
                    used+=n
                }
                require(used in 1 until buffer.size){"修正文件须小于等于 1 MiB"}
                buffer.decodeToString(0,used).removePrefix("\uFEFF")
            }
            if(input==last) original to input else {
                val candidate=original.corrected(input,now())
                require(candidate.updates.revision>original.updates.revision){"文件变更须递增版本"}
                candidate to input
            }
        }
        if(original===current && next.updates.revision>revision) {
            current=next
            accepted=body
        }
        return revision
    }
    override fun events(now:Double)=if(revision==0L) emptyList() else current.events(now)
}
