package app.evafiles.android

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// BasicFileAttributes may substitute the epoch or last-modified when birth time is unsupported.
// Equal timestamps are deliberately treated as ambiguous rather than advertised as creation time.
internal fun trustedLocalCreation(created: Long?, modified: Long?, accessed: Long?): Long? =
    created?.takeIf { it > 0 && it != modified && it != accessed }

internal fun entryDateLabel(created: Long?, modified: Long?): String {
    val trueCreation = created?.takeIf { it > 0 }
    val shown = trueCreation ?: modified?.takeIf { it > 0 } ?: return "—"
    val day = SimpleDateFormat("dd.MM.yy", Locale.forLanguageTag("ru-RU")).format(Date(shown))
    return (if (trueCreation != null) "Созд. " else "Изм. ") + day
}

internal fun fileKind(item: PaneFile): String = when {
    item.isDirectory -> "Папка"
    item.mime?.startsWith("image/") == true -> "Изображение"
    item.mime?.startsWith("video/") == true -> "Видео"
    item.mime?.startsWith("audio/") == true -> "Аудио"
    else -> item.name.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 7 }?.uppercase(Locale.ROOT) ?: "Файл"
}

internal fun sizeLabel(bytes: Long?): String {
    if (bytes == null || bytes < 0) return "—"
    if (bytes < 1024) return "$bytes Б"
    val units = arrayOf("КБ", "МБ", "ГБ", "ТБ")
    var amount = bytes.toDouble() / 1024
    var index = 0
    while (amount >= 1024 && index < units.lastIndex) { amount /= 1024; index++ }
    val number = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).apply { maximumFractionDigits = 1 }.format(amount)
    return "$number " + units[index]
}
