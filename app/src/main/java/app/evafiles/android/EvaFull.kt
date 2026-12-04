package app.evafiles.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.random.Random
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal val evaLines = listOf(
    "Ня~ ты нашёл секретную папку. Она называется «Ева».",
    "Три клика, а я думала, что хорошо спряталась.",
    "Даже у файлового менеджера есть свои файлики с секретами.",
    "Ммм, папочки по полочкам. Мой вид медитации.",
    "Хороший бэкап дороже очень уверенного «да я помню».",
    "Если не знаешь, куда девать файл, это ещё не повод удалять его.",
    "Папка «Разобрать потом» тоже заслуживает любви.",
    "Ой, а кто это щекочет моего внутреннего инженера?",
    "Могу навести порядок. Могу красиво смотреть, как ты его наводишь.",
    "Любимый формат? Тот, который открылся с первого раза.",
    "У меня две панели, но обеими лапками я за тебя.",
    "Иногда лучший ярлык — это чашка кофе рядом.",
    "Секретная функция: улыбнуться. Работает офлайн.",
    "Я ничего не сломала. Даже не трогала. Почти.",
    "За порядок отвечаю я. За папку «Новая папка (9)» — история.",
    "Тихо-тихо, я слушаю, как шуршат байтики.",
    "Переименовать «финал_точно_финал»? Какая интрига.",
    "Редактору нужен шрифт, инженеру — кофе, Еве — ещё один тап.",
    "Если файл весит ноль байт, он просто очень скромный.",
    "У меня тут целый архив хорошего настроения.",
    "Первое правило копирования: пусть оригинал спокойно живёт.",
    "Проверила контрольную сумму: настроение целое.",
    "Папки люблю больше кабелей. Их хотя бы видно, где распутывать.",
    "Если захочешь продолжить, я тут. За правой панелью."
)

internal fun shuffledEvaLines(last: Int?, random: Random = Random.Default): List<Int> {
    val sequence = evaLines.indices.shuffled(random).toMutableList()
    if (sequence.size > 1 && sequence.first() == last) {
        val i = random.nextInt(1,sequence.size)
        sequence[0] = sequence[i].also { sequence[i] = sequence[0] }
    }
    return sequence
}

internal fun nextEvaTap(taps: Int): Int = (taps + 1) % 3

@Composable
internal fun EvaAbout(onDismiss:()->Unit) {
    var taps by rememberSaveable { mutableIntStateOf(0) }
    var shown by rememberSaveable { mutableIntStateOf(-1) }
    val context = LocalContext.current
    val versionName = remember(context) {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    val deck = remember(context.applicationContext) { context.getSharedPreferences("eva-files-egg",0) }
    var order by remember {
        val stored = deck.getString("order",null)?.split(',')?.mapNotNull { it.toIntOrNull() }
        mutableStateOf(stored?.takeIf { it.sorted() == evaLines.indices.toList() } ?: shuffledEvaLines(null))
    }
    var index by remember { mutableIntStateOf(deck.getInt("index",0).coerceIn(0,order.size)) }
    Dialog(onDismissRequest=onDismiss, properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(modifier=Modifier.padding(horizontal=16.dp).widthIn(max=530.dp).fillMaxWidth(),
            shape=MaterialTheme.shapes.extraLarge, tonalElevation=5.dp) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp)) {
                Row(Modifier.fillMaxWidth().height(266.dp), horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1.34f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical=8.dp),
                        verticalArrangement=Arrangement.spacedBy(11.dp)) {
                        Text("EvaFiles",style=MaterialTheme.typography.headlineSmall)
                        if (versionName.isNotBlank()) Text(versionName,style=MaterialTheme.typography.labelMedium,
                            color=MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Двухпанельный файловый менеджер для Android. Открой две папки рядом, чтобы копировать и переносить файлы.", style=MaterialTheme.typography.bodyMedium)
                        Text("Подключайся к SMB, SFTP и FTP/FTPS, а сетевые папки привязывай к нужному Wi-Fi.", style=MaterialTheme.typography.bodyMedium)
                    }
                    Surface(modifier=Modifier.weight(1f).fillMaxHeight(),shape=MaterialTheme.shapes.large,color=androidx.compose.ui.graphics.Color.Transparent) {
                        Image(painterResource(R.drawable.eva_about),contentDescription="Ева в полный рост",modifier=Modifier.fillMaxSize().clickable(role=Role.Button,onClickLabel="Нажать на Еву") {
                            taps=nextEvaTap(taps)
                            if (taps == 0) {
                                if (index == order.size) {
                                    order = shuffledEvaLines(order.lastOrNull())
                                    index = 0
                                }
                                shown = order[index++]
                                deck.edit().putString("order",order.joinToString(",")).putInt("index",index).apply()
                            }
                        },contentScale=ContentScale.Fit)
                    }
                }
                evaLines.getOrNull(shown)?.let { EvaSpeechBubble(it) }
                TextButton(onClick=onDismiss, modifier=Modifier.align(Alignment.End)) { Text("Закрыть") }
            }
        }
    }
}

@Composable
private fun EvaSpeechBubble(line: String) {
    val colors=MaterialTheme.colorScheme
    val background=colors.primaryContainer
    Column(Modifier.fillMaxWidth().padding(top=2.dp)
        .semantics { liveRegion=LiveRegionMode.Polite }) {
        Canvas(Modifier.align(Alignment.End).padding(end=40.dp).size(23.dp,10.dp)) {
            drawPath(Path().apply {
                moveTo(0f,size.height)
                lineTo(size.width*.85f,0f)
                lineTo(size.width,size.height)
                close()
            },background)
        }
        Surface(shape=MaterialTheme.shapes.medium,color=background,modifier=Modifier.fillMaxWidth()) {
            Text(line,modifier=Modifier.padding(horizontal=12.dp,vertical=9.dp),
                color=colors.onPrimaryContainer,style=MaterialTheme.typography.bodyMedium)
        }
    }
}
