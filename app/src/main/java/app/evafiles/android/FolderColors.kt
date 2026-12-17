package app.evafiles.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal enum class PaneTint(val title: String, val color: Color) {
    VIOLET("Фиолетовый", Color(0xFF6B4DB2)),
    JADE("Зелёный", Color(0xFF257760)),
    BLUE("Синий", Color(0xFF2F67A7)),
    CYAN("Бирюзовый", Color(0xFF0F7188)),
    RASPBERRY("Малиновый", Color(0xFFA34674)),
    TERRA("Терракотовый", Color(0xFFA45534)),
    GOLD("Охра", Color(0xFF8B681D)),
    SLATE("Графитовый", Color(0xFF516274));

    companion object {
        fun default(side: Int) = if (side == 0) VIOLET else JADE
        fun restore(side: Int, name: String?) = entries.firstOrNull { it.name == name } ?: default(side)
    }
}

@Composable
internal fun FolderColors(palette:List<PaneTint>,choose:(Int,PaneTint)->Unit,lower:Boolean=false,
    lowerHeight:androidx.compose.ui.unit.Dp?=null,onDismiss:()->Unit) {
    val colors=MaterialTheme.colorScheme
    @Composable fun Fields() {
                for (side in 0..1) {
                    Column(Modifier.selectableGroup(),verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        val pane = if (side == 0) "А" else "Б"
                        Text("Папка $pane: " + palette[side].title,style=MaterialTheme.typography.labelLarge)
                        for (row in PaneTint.entries.chunked(4)) {
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                                for(tint in row) {
                                    val current = tint == palette[side]
                                    Box(Modifier.size(44.dp).clip(CircleShape)
                                        .selectable(current, role=Role.RadioButton) { choose(side,tint) }
                                        .semantics { contentDescription = "Папка $pane: " + tint.title },
                                        contentAlignment=Alignment.Center) {
                                        Box(Modifier.size(34.dp).background(tint.color,CircleShape),contentAlignment=Alignment.Center) {
                                            if (current) Text("✓",color=Color.White,style=MaterialTheme.typography.labelLarge)
                                        }
                                        if (current) Box(Modifier.size(42.dp).border(2.dp,colors.onSurface,CircleShape))
                                    }
                                }
                            }
                        }
                    }
                }
    }
    if(lower) LilacFlexDockDialog("Цвета папок A и Б",lowerHeight,onDismiss) {
        Fields()
        TextButton(onClick={for(side in 0..1)choose(side,PaneTint.default(side))}){Text("Сбросить")}
    } else AlertDialog(onDismissRequest=onDismiss,title={Text("Цвета папок A и Б", Modifier.fillMaxWidth(), textAlign=androidx.compose.ui.text.style.TextAlign.Center)},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){Fields()}},
        confirmButton={TextButton(onClick=onDismiss){Text("Готово")}},
        dismissButton={TextButton(onClick={for(side in 0..1)choose(side,PaneTint.default(side))}){Text("Сбросить")}})
}
