package app.evafiles.android

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.OutputStream
import kotlin.math.ceil

internal data class TransferState(
    val token: Any, val title: String, val name: String, val bytes:Long, val total:Long?,
    val bytesPerSecond:Long?, val secondsLeft:Long?, val finishing:Boolean
)

/** A single producer counts bytes written, independent of protocol. UI frames are throttled. */
internal class TransferReporter(private val token:Any,private val title:String,private val name:String,
    private val emit:(TransferState)->Unit) {
    private val start=SystemClock.elapsedRealtime()
    private var lastPublish=start
    private var bytes=0L
    private var total:Long?=null
    fun update(copied:Long, advertised:Long?) {
        bytes=copied
        total=advertised?.takeIf { it>0 && it>=copied }
        val now=SystemClock.elapsedRealtime()
        if(now-lastPublish<175L && bytes!=total) return
        val elapsed=now-start
        val rate=if(elapsed>=750L && bytes>0) (bytes.toDouble()*1000/elapsed).toLong().takeIf { it>0 } else null
        val eta=if(rate!=null && total!=null && bytes<total!!) ceil((total!!-bytes).toDouble()/rate).toLong() else null
        lastPublish=now
        emit(TransferState(token,title,name,bytes,total,rate,eta,false))
    }
    fun finishPhase() { emit(TransferState(token,title,name,bytes,total,null,null,true)) }
    fun counting(out:OutputStream,total:Long?):OutputStream = object:OutputStream() {
        private var written=0L
        override fun write(b:Int) { out.write(b); written=Math.addExact(written,1L); update(written,total) }
        override fun write(b:ByteArray,off:Int,len:Int) {
            out.write(b,off,len);written=Math.addExact(written,len.toLong());update(written,total)
        }
        override fun flush() { out.flush() }
    }
}
@Composable internal fun TransferProgressDialog(state: TransferState) {
    val c=MaterialTheme.colorScheme
    Dialog(onDismissRequest={},properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false)) {
        Surface(shape=MaterialTheme.shapes.large,color=c.surfaceContainerHigh,tonalElevation=4.dp) {
            Column(Modifier.fillMaxWidth().padding(22.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(state.title,style=MaterialTheme.typography.titleLarge)
                Text(state.name,maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium)
                val total=state.total
                val ratio=total?.let { (state.bytes.toDouble()/it).coerceIn(0.0,1.0).toFloat() }
                if(ratio==null || state.finishing) LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress={ratio},modifier=Modifier.fillMaxWidth())
                val counts=android.text.format.Formatter.formatFileSize(androidx.compose.ui.platform.LocalContext.current,state.bytes)
                val totalLabel=total?.let { android.text.format.Formatter.formatFileSize(androidx.compose.ui.platform.LocalContext.current,it) }
                Text(when {
                    state.finishing -> "Запись и проверка копии…"
                    state.bytes==0L && total==null -> "Подготовка…"
                    ratio!=null -> "$counts / $totalLabel · ${(ratio*100).toInt()}%"
                    else -> "$counts · общий размер неизвестен"
                },style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
                val rate=state.bytesPerSecond?.let { android.text.format.Formatter.formatFileSize(androidx.compose.ui.platform.LocalContext.current,it)+"/с" }
                val eta=state.secondsLeft?.let { if(it<60L) "осталось ≈ $it с" else "осталось ≈ ${ceil(it/60.0).toLong()} мин" }
                val detail=listOfNotNull(rate,eta).joinToString(" · ")
                if(detail.isNotEmpty()) Text(detail,style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
            }
        }
    }
}
