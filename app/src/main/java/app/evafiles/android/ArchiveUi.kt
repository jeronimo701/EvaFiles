package app.evafiles.android

import android.content.ClipData
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException

internal data class ArchiveView(val side: Int, val row: FileRow, val entries: List<ZipItem>)
internal data class EditView(val side: Int, val row: FileRow, val original: PlainText)

@Composable internal fun ZipBrowser(
    archive: ArchiveView, busy: Boolean, canExtract: Boolean, feedback: String?,
    close: ()->Unit, open: (ZipItem, Boolean)->Unit
) {
    var current by remember(archive) { mutableStateOf("") }
    var selected by remember(archive) { mutableStateOf<ZipItem?>(null) }
    AlertDialog(
        onDismissRequest={ if (!busy) { if (current.isEmpty()) close() else {
            current=current.substringBeforeLast('/', ""); selected=null
        } } },
        title={ Text(archive.row.label, maxLines=2) },
        text={
            Column {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(current.isNotEmpty()) TextButton(enabled=!busy,onClick={
                        current=current.substringBeforeLast('/', ""); selected=null
                    }) { Text("↑ Вверх") }
                    Text(if(current.isEmpty()) "Содержимое ZIP" else current,Modifier.padding(top=12.dp))
                }
                val rows=remember(archive,current){archive.entries.filter { it.parent==current }}
                if(rows.isEmpty()) Text("Пусто",Modifier.padding(vertical=16.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=310.dp)) {
                    items(rows,key={it.path}) { item ->
                        TextButton(modifier=Modifier.fillMaxWidth(), enabled=!busy, onClick={
                            if(item.directory) { current=item.path; selected=null } else selected=item
                        }) {
                            Text((if(item.directory) "▸ " else if(selected==item) "✓ " else "") + item.label,
                                modifier=Modifier.fillMaxWidth(), maxLines=2)
                        }
                    }
                }
                selected?.let { entry ->
                    Text(entry.label, modifier=Modifier.padding(top=10.dp), maxLines=2)
                    if(!canExtract) Text("Чтобы извлечь файл, выбери локальную папку в соседней панели.")
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        TextButton(enabled=!busy,onClick={open(entry,false)}) { Text("Открыть") }
                        TextButton(enabled=!busy && canExtract,onClick={open(entry,true)}) { Text("Извлечь ↗") }
                    }
                }
                feedback?.let { Text(it, modifier=Modifier.padding(top=8.dp)) }
                if(busy) LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
            }
        },
        confirmButton={ TextButton(enabled=!busy,onClick=close) { Text("Закрыть") } }
    )
}

@Composable internal fun PlainEditor(
    editor: EditView, busy: Boolean, feedback: String?, close: ()->Unit, outside: ()->Unit, save: (String)->Unit
) {
    // Keep the draft out of saved-state Bundles: a large document can exceed Android's transaction limit.
    var draft by remember(editor) { mutableStateOf(editor.original.value) }
    var confirmClose by remember(editor) { mutableStateOf(false) }
    val dirty=draft!=editor.original.value
    val exit = { if(dirty) confirmClose=true else close() }
    AlertDialog(
        onDismissRequest={if(!busy) exit()},
        title={ Text(editor.row.label,maxLines=2) },
        text={
            Column {
                Text("UTF-8 · сохранение в копию, оригинал не меняется.")
                OutlinedTextField(draft,{ if(it.length<=MAX_TEXT) draft=it }, enabled=!busy,
                    modifier=Modifier.fillMaxWidth().heightIn(min=120.dp,max=260.dp).padding(top=8.dp),
                    textStyle=MaterialTheme.typography.bodyMedium.copy(fontFamily=UbuntuMono),
                    keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.None, autoCorrectEnabled=false))
                TextButton(enabled=!busy,onClick=outside) { Text("Открыть в другом приложении") }
                feedback?.let { Text(it, modifier=Modifier.padding(top=8.dp)) }
                if(busy) LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
            }
        },
        confirmButton={ TextButton(enabled=dirty && !busy,onClick={save(draft)}) { Text("Сохранить копию") } },
        dismissButton={ TextButton(enabled=!busy,onClick=exit) { Text("Закрыть") } }
    )
    if(confirmClose) AlertDialog(
        onDismissRequest={confirmClose=false},
        title={Text("Закрыть без сохранения?")},
        text={Text("Правки в этой копии будут потеряны.")},
        confirmButton={TextButton(onClick=close){Text("Не сохранять")}},
        dismissButton={TextButton(onClick={confirmClose=false}){Text("Продолжить править")}}
    )
}

internal fun createZipPreviewFile(context: android.content.Context, label: String, requested: Long?): File {
    val root=File(context.cacheDir,"zip-view")
    if(!root.isDirectory && !root.mkdirs()) throw IOException("Кэш недоступен.")
    val lifetime=24*60*60*1000L
    root.listFiles()?.forEach { dir ->
        if(dir.isDirectory && dir.name.startsWith("entry-") && System.currentTimeMillis()-dir.lastModified()>lifetime) {
            dir.listFiles()?.filter { it.isFile }?.forEach(File::delete)
            dir.delete()
        }
    }
    val reserved = root.listFiles().orEmpty().filter(File::isDirectory)
        .flatMap { it.listFiles().orEmpty().asList() }.filter(File::isFile).sumOf(File::length)
    if (reserved + (requested ?: MAX_ARCHIVE_MEMBER) > 512L * 1024 * 1024)
        throw IOException("Кэш просмотра заполнен. Используй «Извлечь» или очисти кэш EvaFiles в Android.")
    val dir=java.nio.file.Files.createTempDirectory(root.toPath(),"entry-").toFile()
    return File(dir,Storage.availableName(label,emptyList()))
}

internal fun zipPreviewIntent(context: android.content.Context, file: File): Intent {
    val uri=FileProvider.getUriForFile(context,context.packageName+".zip-preview",file)
    val mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
    return Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .also{it.clipData=ClipData.newRawUri(file.name,uri)}
}
