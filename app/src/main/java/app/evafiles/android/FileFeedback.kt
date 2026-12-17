package app.evafiles.android

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal enum class FileCue { HOLD, TARGET, CONFIRM }

internal data class CueOptions(val haptics: Boolean = true, val sound: Boolean = false) {
    fun vibration(cue: FileCue): Int? =
        if (!haptics) null else when(cue) {
            FileCue.HOLD -> HapticFeedbackConstants.LONG_PRESS
            FileCue.TARGET -> HapticFeedbackConstants.CLOCK_TICK
            FileCue.CONFIRM -> HapticFeedbackConstants.KEYBOARD_TAP
        }
    fun shouldClick(cue: FileCue) = sound && cue == FileCue.CONFIRM
}

internal class FileFeedback(context: Context) {
    private val prefs=context.applicationContext.getSharedPreferences("file-feedback-v1",Context.MODE_PRIVATE)
    var options by mutableStateOf(CueOptions(prefs.getBoolean("haptics",true),prefs.getBoolean("sound",false)))
        private set
    fun update(next:CueOptions) {
        prefs.edit().putBoolean("haptics",next.haptics).putBoolean("sound",next.sound).apply()
        options=next
    }
    fun signal(view:View,cue:FileCue) {
        // No ignore-settings flags: both effects are mediated by Android.
        options.vibration(cue)?.let { view.performHapticFeedback(it) }
        if(options.shouldClick(cue)) view.playSoundEffect(SoundEffectConstants.CLICK)
    }
}

@Composable
internal fun rememberFileFeedback(): FileFeedback {
    val context=LocalContext.current.applicationContext
    return remember(context) { FileFeedback(context) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedbackSettings(feedback:FileFeedback,lower:Boolean=false,lowerHeight:androidx.compose.ui.unit.Dp?=null,onDismiss:()->Unit) {
    val options=feedback.options
    @Composable fun Fields() {
        FeedbackToggle("Тактильный отклик",options.haptics) { feedback.update(options.copy(haptics=it)) }
        FeedbackToggle("Звук подтверждения",options.sound) { feedback.update(options.copy(sound=it)) }
        Text("Системные настройки Android могут отключать оба сигнала.",style=MaterialTheme.typography.bodySmall)
    }
    if(lower) LilacFlexDockDialog("Отклик",lowerHeight,onDismiss){Fields()}
    else ModalBottomSheet(onDismissRequest=onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=18.dp)) {
            Text("Отклик",style=MaterialTheme.typography.titleLarge)
            Fields()
            TextButton(onClick=onDismiss,modifier=Modifier.align(Alignment.End)){Text("Готово")}
        }
    }
}

@Composable
private fun FeedbackToggle(label:String, value:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).toggleable(value=value,role=Role.Switch,onValueChange=onChange),
        verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Switch(checked=value,onCheckedChange=null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourceSettings(telegramShown:Boolean,onChange:(Boolean)->Unit,onTelegramSettings:()->Unit,onAppearance:()->Unit,lower:Boolean=false,
    lowerHeight:androidx.compose.ui.unit.Dp?=null,onDismiss:()->Unit) {
    @Composable fun Fields() {
        FeedbackToggle("Показывать Telegram",telegramShown,onChange)
        Text("Если выключить, источник исчезнет с панелей. Привязка группы сохранится.",style=MaterialTheme.typography.bodySmall)
        if(telegramShown) LilacNetworkAction(onClick=onTelegramSettings){Text("Настройки Telegram")}
        LilacNetworkAction(onClick=onAppearance){Text("Темы и стекло")}
    }
    if(lower) LilacFlexDockDialog("Настройки",lowerHeight,onDismiss){Fields()}
    else ModalBottomSheet(onDismissRequest=onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=18.dp)) {
            Text("Настройки",style=MaterialTheme.typography.titleLarge)
            Fields()
            TextButton(onClick=onDismiss,modifier=Modifier.align(Alignment.End)){Text("Готово")}
        }
    }
}
