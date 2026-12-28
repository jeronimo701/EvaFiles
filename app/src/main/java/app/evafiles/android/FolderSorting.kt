package app.evafiles.android

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.MessageDigest
import java.text.Collator
import java.text.DateFormat
import java.util.Date
import java.util.Locale

internal enum class FolderOrder(val byTime: Boolean) {
    NAME_ASC(false), NAME_DESC(false), NEWEST(true), OLDEST(true)
}

internal class SortRules(
    val global: FolderOrder = FolderOrder.NAME_ASC,
    val overrides: Map<String, FolderOrder> = emptyMap(),
    val foldersFirst: Boolean = true
) {
    fun order(key: String?) = key?.let(overrides::get) ?: global
    fun current(key: String, order: FolderOrder): SortRules {
        val updated = if(order==global) overrides-key else overrides+Pair(key,order)
        return SortRules(global,updated,foldersFirst)
    }
    fun all(order: FolderOrder) = SortRules(order,foldersFirst=foldersFirst)
    fun withFoldersFirst(value:Boolean) = SortRules(global,overrides,value)
}

internal class FolderSortStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("folder-sort-v1",Context.MODE_PRIVATE)
    var rules by mutableStateOf(read())
        private set

    private fun read(): SortRules {
        val records = prefs.all.mapNotNull { (key,value) ->
            if(!key.matches(Regex("f_[0-9a-f]{64}"))) null
            else runCatching { key to FolderOrder.valueOf(value as String) }.getOrNull()
        }.toMap()
        val global = runCatching { FolderOrder.valueOf(prefs.getString("all",null).orEmpty()) }
            .getOrDefault(FolderOrder.NAME_ASC)
        return SortRules(global,records,runCatching{prefs.getBoolean("folders_first",true)}.getOrDefault(true))
    }

    fun chooseCurrent(key: String, newOrder: FolderOrder) {
        val next = rules.current(key,newOrder)
        prefs.edit().apply {
            if(newOrder==next.global) remove(key) else putString(key,newOrder.name)
        }.apply()
        rules = next
    }

    fun chooseAll(newOrder: FolderOrder) {
        prefs.edit().apply {
            rules.overrides.keys.forEach { remove(it) }
            putString("all",newOrder.name)
        }.apply()
        rules = rules.all(newOrder)
    }
    fun chooseFoldersFirst(enabled:Boolean) {
        prefs.edit().putBoolean("folders_first",enabled).apply()
        rules = rules.withFoldersFirst(enabled)
    }
}

internal fun folderSortKey(vararg parts: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (p in parts) {
        val bytes = p.toByteArray(Charsets.UTF_8)
        digest.update((bytes.size ushr 24).toByte())
        digest.update((bytes.size ushr 16).toByte())
        digest.update((bytes.size ushr 8).toByte())
        digest.update(bytes.size.toByte())
        digest.update(bytes)
    }
    return "f_" + digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

internal fun sortedFolderRows(rows: List<PaneFile>, order: FolderOrder, foldersFirst:Boolean=true): List<PaneFile> {
    val name = Collator.getInstance(Locale.forLanguageTag("ru-RU")).apply { strength=Collator.PRIMARY }
    val alphabet = Comparator<PaneFile> { a,b ->
        name.compare(a.name,b.name).takeIf { it!=0 } ?: a.name.compareTo(b.name)
    }
    val stableId = compareBy<PaneFile> { it.id }
    val group = if(foldersFirst) compareByDescending<PaneFile>{ it.isDirectory } else Comparator<PaneFile>{ _,_->0 }
    if(!order.byTime) {
        val direction=if(order==FolderOrder.NAME_DESC) alphabet.reversed() else alphabet
        return rows.sortedWith(group.then(direction).then(stableId))
    }
    val timeOrder = Comparator<PaneFile> { a,b ->
        val x=a.sortModifiedAt()
        val y=b.sortModifiedAt()
        when {
            x==null && y==null -> 0
            x==null -> 1
            y==null -> -1
            order==FolderOrder.NEWEST -> y.compareTo(x)
            else -> x.compareTo(y)
        }
    }
    return rows.sortedWith(group.then(timeOrder).then(alphabet).then(stableId))
}

internal fun PaneFile.sortModifiedAt(): Long? =
    (if(isDirectory)contentsModifiedAt?.takeIf{it>0L} ?: modifiedAt else modifiedAt)?.takeIf{it>0L}

internal fun FolderOrder.title(): String = when(this) {
    FolderOrder.NAME_ASC -> "По имени: А–Я"
    FolderOrder.NAME_DESC -> "По имени: Я–А"
    FolderOrder.NEWEST -> "По изменению: сначала новые"
    FolderOrder.OLDEST -> "По изменению: сначала старые"
}

internal fun modificationLabel(value: Long?): String =
    value?.takeIf { it>0 }?.let {
        DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT,Locale.forLanguageTag("ru-RU")).format(Date(it))
    } ?: "Дата неизвестна"
