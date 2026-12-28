package app.evafiles.android

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_USB_SELECTION=32

@Composable
internal fun UsbEjectDialog(
    disk: UsbDisk,
    connected: Boolean,
    busy: Boolean,
    tabletop: Boolean,
    height: Dp?,
    onDismiss: () -> Unit,
    onSystem: () -> Unit,
    onSmallDelete: (SmallUsbPlan, Set<String>, Boolean, (UsbEject.Result)->Unit) -> Unit,
) {
    val context=LocalContext.current
    val prefs=remember(context){context.getSharedPreferences("usb_small_folders",0)}
    var limit by remember(prefs){mutableStateOf(prefs.getInt("limit_kib",16).takeIf{it in listOf(16,32,64)} ?: 16)}
    var targetConfirmed by remember(disk){mutableStateOf(false)}
    var scanSerial by remember(disk){mutableIntStateOf(0)}
    var scanning by remember(disk){mutableStateOf(false)}
    var plan by remember(disk){mutableStateOf<SmallUsbPlan?>(null)}
    var overrides by remember(disk){mutableStateOf<Map<String, Boolean>>(emptyMap())}
    var confirming by remember(disk){mutableStateOf(false)}
    var systemApproved by remember(disk){mutableStateOf(false)}
    var thenEject by remember(disk){mutableStateOf(false)}
    var submitting by remember(disk){mutableStateOf(false)}
    var outcome by remember(disk){mutableStateOf<UsbEject.Result?>(null)}
    val entries=plan?.rows.orEmpty()
    val autoRows=entries.filter{it.eligible && !it.system && it.complete && (it.bytes?.let{b->b<=limit*1024L}==true)}
    val manual=entries.filter{it.eligible && overrides[it.name]==true}.map{it.name}
    val selected=(manual+autoRows.take(MAX_USB_SELECTION).filter{it.name !in overrides}.map{it.name}).take(MAX_USB_SELECTION).toSet()
    val chosen=entries.filter{it.name in selected}
    val systemCount=chosen.count{it.system}
    val locked=busy || submitting
    LaunchedEffect(disk,connected,scanSerial){
        if(!connected){
            plan=null;scanning=false;confirming=false;targetConfirmed=false;overrides=emptyMap();systemApproved=false
        }else if(scanSerial>0 && targetConfirmed){
            scanning=true;plan=null;overrides=emptyMap();outcome=null
            plan=withContext(Dispatchers.IO){UsbEject.inspectSmall(context,disk,limit)}
            scanning=false
        }
    }

    LilacNetworkDialog(
        onDismiss={if(!locked)onDismiss()},
        title=if(confirming && connected) "Удалить выбранные папки?" else "Подготовка к извлечению",
        eyebrow="${disk.label} · ${disk.uuid}",
        bodyKey=listOf("usb-eject",disk,confirming,outcome!=null),tabletop=tabletop,maxPopupHeight=height,
        confirm={
            if(confirming && connected) TextButton(enabled=!locked && selected.isNotEmpty() && (systemCount==0 || systemApproved),onClick={
                val snapshot=plan
                if(snapshot!=null && !submitting){
                    submitting=true
                    onSmallDelete(snapshot,selected,systemApproved){ result ->
                        submitting=false;outcome=result;confirming=false;plan=null;overrides=emptyMap()
                        if(thenEject && result.removed.isNotEmpty() && result.skipped.isEmpty() &&
                            result.markerOnly.isEmpty() && result.partialCache.isEmpty() && result.partialSmall.isEmpty()) onSystem()
                    }
                }
            }){Text(if(thenEject) "Удалить и к извлечению" else "Удалить с диска")}
            else TextButton(enabled=!locked,onClick=onDismiss){Text("Закрыть")}
        },
        dismiss={if(confirming && connected) TextButton(enabled=!locked,onClick={confirming=false;systemApproved=false}){Text("Назад")}},
    ){
        val done=outcome
        if(done!=null){
            LilacNetworkHint("Удалено папок: ${done.removed.size}.")
            if(done.skipped.isNotEmpty()) LilacNetworkHint("Пропущены: ${done.skipped.joinToString(", ")}. Изменились после проверки или недоступны.",alert=true)
            if(done.partialSmall.isNotEmpty()) LilacNetworkHint("Удалены не полностью: ${done.partialSmall.joinToString(", ")}.",alert=true)
            if(done.markerOnly.isNotEmpty()) LilacNetworkHint("Удалён только .nomedia: ${done.markerOnly.joinToString(", ")}.",alert=true)
            if(done.partialCache.isNotEmpty()) LilacNetworkHint("Частично очищен кэш: ${done.partialCache.keys.joinToString(", ")}.",alert=true)
        }else if(!connected){
            LilacNetworkHint("Диск отключён или Android больше не подтверждает доступ.",alert=true)
        }else if(!targetConfirmed){
            LilacNetworkHint("Сверь название и ID. Проверка ничего не удаляет.")
            if(!locked) LilacNetworkAction(onClick={targetConfirmed=true;scanning=true;scanSerial++}){
                Text(if(disk.manual) "Это нужный внешний диск" else "Проверить этот USB-диск")
            }
        }else if(confirming){
            LilacNetworkHint("Папок: ${chosen.size} · размер: ${usbReviewBytes(chosen.sumOf{it.bytes?:0L})}. Удаление без корзины.",alert=true)
            chosen.forEach { row ->
                Text("${row.name} · ${row.bytes?.let(::usbReviewBytes) ?: "Размер неизвестен"}${if(row.system) " · системная" else ""}",
                    style=MaterialTheme.typography.bodySmall)
            }
            if(systemCount>0){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Checkbox(checked=systemApproved,onCheckedChange={systemApproved=it},enabled=!locked)
                    Text("Осознанно удаляю вручную отмеченные системные папки")
                }
                LilacNetworkHint("Это может повлиять на приложения или данные на этом диске.",alert=true)
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Checkbox(checked=thenEject,onCheckedChange={thenEject=it},enabled=!locked)
                Text("Открыть извлечение в Android после очистки")
            }
        }else if(scanning){
            LilacNetworkHint("Проверяем папки и размер содержимого…")
        }else if(plan==null){
            LilacNetworkHint("Нет доступа для безопасной проверки. Можно перейти к извлечению без очистки.",alert=true)
        }else{
            LilacNetworkHint("Автоотметка по размеру. Ручные отметки сохраняются при смене порога.")
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                for(value in listOf(16,32,64)) FilterChip(
                    modifier=Modifier.weight(1f),selected=value==limit,
                    enabled=!locked,onClick={limit=value;prefs.edit().putInt("limit_kib",value).apply()},
                    label={Text("$value КиБ",maxLines=1)}
                )
            }
            LilacNetworkHint("Выбрано: ${selected.size} из ${entries.size} папок.")
            if(autoRows.size+manual.size>MAX_USB_SELECTION) LilacNetworkHint("Лимит: $MAX_USB_SELECTION за раз. Сними отметку, чтобы выбрать другую.")
            if(selected.isNotEmpty()) TextButton(enabled=!locked,onClick={overrides=entries.associate{it.name to false}}){Text("Снять всё")}
            entries.forEach { item ->
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Checkbox(checked=item.name in selected,enabled=!locked && item.eligible &&
                        (item.name in selected || selected.size<MAX_USB_SELECTION),onCheckedChange={on->
                        overrides=overrides+(item.name to on)
                    })
                    Column(Modifier.padding(vertical=4.dp)){
                        Text(item.name,style=MaterialTheme.typography.bodyMedium)
                        Text(listOfNotNull(when{
                            item.bytes==null -> "Размер неизвестен"
                            !item.complete -> "Не менее ${usbReviewBytes(item.bytes)}"
                            else -> usbReviewBytes(item.bytes)
                        },item.count?.let{"Файлов: $it"},if(item.system) "Системная" else null,usbReviewModified(item.modified),item.reason.takeIf{it.isNotBlank()})
                            .joinToString(" · "),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if(plan?.truncated==true) LilacNetworkHint("Показана только проверенная часть папок. Остальные папки не затрагиваются.",alert=true)
            if(entries.isEmpty()) LilacNetworkHint("В корне диска папок нет.")
            if(selected.isNotEmpty() && !locked) LilacNetworkAction(onClick={systemApproved=false;confirming=true}){
                Text("Проверить выбранное · ${selected.size}")
            }
        }
        if(!confirming && !locked) LilacNetworkAction(onClick=onSystem){
            Text(if(done==null) "К извлечению без удаления" else "Открыть извлечение в Android")
        }
    }
}

private fun usbReviewBytes(bytes: Long): String = when{
    bytes<1024L -> "$bytes Б"
    bytes<1024L*1024L -> String.format(java.util.Locale.forLanguageTag("ru"),"%.1f КиБ",bytes/1024.0)
    bytes<1024L*1024L*1024L -> String.format(java.util.Locale.forLanguageTag("ru"),"%.1f МиБ",bytes/1048576.0)
    else -> String.format(java.util.Locale.forLanguageTag("ru"),"%.2f ГиБ",bytes/1073741824.0)
}

private fun usbReviewModified(seconds: Long): String? =
    if(seconds<=0L || seconds>Long.MAX_VALUE/1000L) null
    else java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT)
        .format(java.util.Date(seconds*1000L))