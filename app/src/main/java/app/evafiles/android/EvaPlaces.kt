package app.evafiles.android

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class EvaPlace(val id: String = UUID.randomUUID().toString(), val label: String,
    val uri: String = "", val profileId: String = "", val segments: List<String> = emptyList()) {
    val isNetwork get() = profileId.isNotEmpty()
    val signature get() = if (isNetwork) "net:" + profileId + "/" + segments.joinToString("/") else "uri:" + uri
}

internal class EvaPlacesStore(context: Context) {
    private val prefs=context.getSharedPreferences("eva-files-quick-places",Context.MODE_PRIVATE)
    fun load(): List<EvaPlace> = runCatching {
        val a=JSONArray(prefs.getString("pins","[]"))
        buildList {
            repeat(minOf(a.length(),40)) { i ->
                val j=a.optJSONObject(i) ?: return@repeat
                val label=j.optString("label").trim()
                val id=j.optString("id")
                val uri=j.optString("uri")
                val profile=j.optString("profile")
                val list=j.optJSONArray("path")
                val segments=(0 until minOf(list?.length() ?: 0,40)).map { list!!.optString(it) }
                if(id.isNotBlank() && label.isNotBlank() && (uri.isNotBlank() xor profile.isNotBlank()) && segments.all(::isNetworkName))
                    add(EvaPlace(id,label,uri,profile,segments))
            }
        }
    }.getOrDefault(emptyList())
    fun save(pins: List<EvaPlace>) {
        val a=JSONArray()
        pins.distinctBy{it.signature}.take(40).forEach { p ->
            a.put(JSONObject().put("id",p.id).put("label",p.label).put("uri",p.uri)
                .put("profile",p.profileId).put("path",JSONArray(p.segments)))
        }
        prefs.edit().putString("pins",a.toString()).apply()
    }
}

@Composable
internal fun LilacFlexPanel(title: String, modifier: Modifier = Modifier, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(18.dp)
    Surface(modifier.fillMaxWidth(),shape=shape,color=c.surfaceContainer,
        border=androidx.compose.foundation.BorderStroke(1.dp,c.outlineVariant)) {
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(c.primaryContainer.copy(alpha=.27f),Color.Transparent)))
            .padding(horizontal=12.dp,vertical=4.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min=46.dp)) {
                Text(title, Modifier.fillMaxWidth().padding(horizontal = (maxWidth * .25f).coerceAtMost(80.dp))
                    .align(Alignment.Center), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                TextButton(onClick=onClose, modifier=Modifier.align(Alignment.CenterEnd)) { Text("Закрыть") }
            }
            HorizontalDivider(color=c.outlineVariant.copy(alpha=.52f))
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=3.dp,bottom=8.dp),
                verticalArrangement=Arrangement.spacedBy(4.dp),content=content)
        }
    }
}

@Composable
internal fun LilacFlexDockDialog(title: String, height: Dp?, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val device=LocalConfiguration.current
    val available=(height ?: (device.screenHeightDp * .46f).dp).coerceAtMost((device.screenHeightDp*.48f).dp)
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false, decorFitsSystemWindows=false)) {
        Box(Modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(horizontal=12.dp,vertical=5.dp),
            contentAlignment=Alignment.BottomCenter) {
            LilacFlexPanel(title,Modifier.widthIn(max=620.dp).height((available-10.dp).coerceAtLeast(104.dp)),onClose,content)
        }
    }
}

// Keep badges short and unique even for duplicate folder names or non-letter names.
internal fun pinBadgeLabels(labels: List<String>): List<String> {
    val used = mutableSetOf<String>()
    return labels.map { label ->
        val symbols = label.codePoints().filter { Character.isLetterOrDigit(it) }
            .limit(3).toArray().map { String(Character.toChars(it)) }
        val short = symbols.take(2).joinToString("").ifEmpty { "№" }
        val longer = symbols.joinToString("")
        sequence {
            yield(short)
            if (longer.length > short.length) yield(longer)
            var number = 2
            while (true) yield(short + number++)
        }.first { used.add(it.lowercase(java.util.Locale.ROOT)) }
    }
}

private val pinBadgeColors = listOf(
    Color(0xFFDFC6FF), Color(0xFFB6E6E0), Color(0xFFFFD29B), Color(0xFFF7C3D7), Color(0xFFC2D6FF)
)

private val pinBadgeDarkInks = listOf(
    Color(0xFF582983), Color(0xFF10554C), Color(0xFF773D05), Color(0xFF8B2855), Color(0xFF25497F)
)

@Composable
private fun pinBadgeInk(index: Int): Color {
    val colors = if (MaterialTheme.colorScheme.background.luminance() > .4f) pinBadgeDarkInks else pinBadgeColors
    return colors[index % colors.size]
}

@Composable
private fun PinBadgeText(badge: String, tint: Color) {
    Text(badge, Modifier.clearAndSetSemantics {}, color = tint,
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
        fontSize = (if (badge.codePointCount(0, badge.length) > 3) 10 else 12).sp,
        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun PinMenuContent(
    current: EvaPlace?,
    profiles: List<NetworkShare>,
    pinned: List<EvaPlace>,
    onCurrent: () -> Unit,
    onProfile: (NetworkShare) -> Unit,
    onRemove: (EvaPlace) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val badges = remember(pinned) { pinBadgeLabels(pinned.map { it.label }) }
    when {
        current == null -> LilacNetworkHint("Сначала откройте папку")
        pinned.any { it.signature == current.signature } -> LilacNetworkHint("Уже закреплено: ${current.label}")
        else -> LilacNetworkAction(onClick = onCurrent) {
            Text("Закрепить: ${current.label}", maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    if (pinned.isEmpty()) {
        Text("Пока нет закреплённых папок", Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
    pinned.forEachIndexed { index, pin ->
        key(pin.id) {
            val tint = pinBadgeInk(index)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).evaGlassControl().padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 40.dp, height = 30.dp)
                    .background(tint.copy(alpha = .15f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center) { PinBadgeText(badges[index], tint) }
                Text(pin.label, Modifier.weight(1f).padding(start = 9.dp), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { onRemove(pin) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("Открепить", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    val availableProfiles = profiles.filter { p -> pinned.none { it.profileId == p.id && it.segments.isEmpty() } }
    if (availableProfiles.isNotEmpty()) {
        LilacNetworkSection("Сохранённые подключения")
        availableProfiles.forEach { p ->
            LilacNetworkAction(onClick = { onProfile(p) }) {
                Text("${p.protocol.name} · ${p.label.ifBlank { p.host }}", maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// Move by the visible neighbour's stable ID, leaving filtered pins in place.
internal fun swapPinnedPlaces(pins: List<EvaPlace>, id: String, neighbour: String): List<EvaPlace> {
    val from = pins.indexOfFirst { it.id == id }
    val to = pins.indexOfFirst { it.id == neighbour }
    if (from < 0 || to < 0 || from == to) return pins
    return pins.toMutableList().also { it[from] = pins[to]; it[to] = pins[from] }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SourcePinStrip(
    pinned: List<EvaPlace>, current: EvaPlace?, open: (EvaPlace) -> Unit, add: () -> Unit,
    move: (String, String) -> Unit, unpin: (EvaPlace) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val badges = remember(pinned) { pinBadgeLabels(pinned.map { it.label }) }
    val canPin = current != null && pinned.none { it.signature == current.signature }
    var editPin by remember { mutableStateOf<String?>(null) }
    LilacNetworkSection(if (pinned.isEmpty()) "Закреплённое" else "Закреплённое · удержи значок")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        pinned.forEachIndexed { index, pin ->
            key(pin.id) {
                Box(Modifier.size(48.dp)) {
                    Box(Modifier.fillMaxSize().evaGlassControl().combinedClickable(
                        role = Role.Button, onClick = { open(pin) },
                        onLongClickLabel = "Управлять закреплённой папкой",
                        onLongClick = { editPin = pin.id })
                        .semantics { contentDescription = pin.label }, contentAlignment = Alignment.Center) {
                        PinBadgeText(badges[index], pinBadgeInk(index))
                    }
                    val left = pinned.getOrNull(index - 1)
                    val right = pinned.getOrNull(index + 1)
                    DropdownMenu(expanded = editPin == pin.id, onDismissRequest = { editPin = null },
                        containerColor = c.surfaceContainer) {
                        Text(pin.label, Modifier.widthIn(max = 240.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        DropdownMenuItem(text = { Text("Переместить влево") }, enabled = left != null, onClick = {
                            editPin = null
                            left?.let { move(pin.id, it.id) }
                        })
                        DropdownMenuItem(text = { Text("Переместить вправо") }, enabled = right != null, onClick = {
                            editPin = null
                            right?.let { move(pin.id, it.id) }
                        })
                        DropdownMenuItem(text = { Text("Открепить", color = c.error) }, onClick = {
                            editPin = null
                            unpin(pin)
                        })
                    }
                }
            }
        }
        val description = when {
            current == null -> "Сначала откройте папку"
            !canPin -> "Уже закреплено: ${current.label}"
            else -> "Закрепить: ${current.label}"
        }
        Box(Modifier.size(48.dp).evaGlassControl().clickable(enabled = canPin, role = Role.Button, onClick = add)
            .semantics { contentDescription = description }.drawBehind {
                val extent = 22.dp.toPx()
                val ink = if (canPin) c.primary else c.onSurfaceVariant.copy(alpha = .55f)
                drawPlaceMark(PlaceGlyph.ADD, ink, center - Offset(extent / 2f, extent / 2f), extent)
            })
    }
}

private enum class PlaceGlyph { PHONE, NETWORK, TELEGRAM, FOLDER, ADD, EXPAND, COLLAPSE }
private fun DrawScope.drawPlaceMark(icon: PlaceGlyph, ink: Color, origin: Offset, extent: Float) {
        val u=extent/24f
        fun p(x:Float,y:Float)=origin+Offset(x*u,y*u)
        fun l(a:Float,b:Float,c:Float,d:Float)=drawLine(ink,p(a,b),p(c,d),1.65f*u,StrokeCap.Round)
        fun r(x:Float,y:Float,w:Float,h:Float,rad:Float=2f)=drawRoundRect(ink,p(x,y),Size(w*u,h*u),CornerRadius(rad*u),style=Stroke(1.6f*u))
        fun o(x:Float,y:Float)=drawCircle(ink,1.9f*u,p(x,y))
        when(icon) {
            PlaceGlyph.PHONE -> { r(7f,3f,10f,18f);l(11f,18f,13f,18f) }
            PlaceGlyph.NETWORK -> { l(7f,12f,16f,6f);l(7f,12f,16f,18f);o(6f,12f);o(17f,5f);o(17f,19f) }
            PlaceGlyph.TELEGRAM -> { l(3f,10f,21f,4f);l(21f,4f,17f,20f);l(17f,20f,10f,14f);l(10f,14f,3f,10f);l(10f,14f,18f,8f) }
            PlaceGlyph.FOLDER -> { r(3f,8f,18f,12f);l(3f,7f,3f,5f);l(3f,5f,10f,5f);l(10f,5f,13f,8f) }
            PlaceGlyph.ADD -> { l(6f,12f,18f,12f);l(12f,6f,12f,18f) }
            PlaceGlyph.EXPAND -> { l(9f,6f,15f,12f);l(15f,12f,9f,18f) }
            PlaceGlyph.COLLAPSE -> { l(15f,6f,9f,12f);l(9f,12f,15f,18f) }
        }
}
internal val EvaGlassControlRadius = 12.dp
internal val EvaGlassRailWidth = 52.dp

@Composable
internal fun Modifier.evaGlassControl(selected: Boolean = false): Modifier {
    val c = MaterialTheme.colorScheme
    val look=LocalEvaAppearance.current
    return drawWithCache {
        val radius = EvaGlassControlRadius.toPx().coerceAtMost(size.minDimension / 2f)
        val edge = 1.dp.toPx()
        val inset = edge / 2f
        val shadow = 1.7.dp.toPx()
        val mask = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(radius))) }
        val glass = Brush.verticalGradient(listOf(
            c.primary.copy(alpha = (if (selected) .28f else .10f) * (1f-.33f*look.frost)),
            c.background.copy(alpha = look.alpha(.47f,.37f,.22f))
        ))
        val outline = c.primary.copy(alpha = if (selected) .48f else .19f)
        onDrawWithContent {
            // Draw the shadow and glass in place. A nested rectangular
            // hardware layer can re-composite glass in the glyph's bounds.
            drawRoundRect(Color.Black.copy(alpha=.07f), Offset(-shadow/2f,shadow/2f),
                Size(size.width+shadow,size.height+shadow), CornerRadius(radius+shadow))
            drawRoundRect(Color.Black.copy(alpha=.10f), Offset(0f,shadow/2f), size, CornerRadius(radius))
            drawRoundRect(glass,cornerRadius=CornerRadius(radius))
            clipPath(mask) { this@onDrawWithContent.drawContent() }
            drawRoundRect(outline,topLeft=Offset(inset,inset),
                size=Size((size.width-edge).coerceAtLeast(0f),(size.height-edge).coerceAtLeast(0f)),
                cornerRadius=CornerRadius((radius-inset).coerceAtLeast(0f)),style=Stroke(edge))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EvaPlacesRail(expanded:Boolean,expand:()->Unit,current:LilacSource?,busy:Boolean,
    pinned:List<EvaPlace>,onSource:(LilacSource)->Unit,onPlace:(EvaPlace)->Unit,
    onManage:()->Unit, modifier:Modifier=Modifier, telegramShown:Boolean=true) {
    val c=MaterialTheme.colorScheme
    @Composable fun Cell(label:String,icon:PlaceGlyph,selected:Boolean=false,long:(()->Unit)?=null,
        compactHeight:Boolean=false,badge:String?=null,badgeTint:Color=c.primary,act:()->Unit) {
        val interaction=remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val glow by animateFloatAsState(if(pressed && !busy) .25f else 0f,
            tween(if(pressed)75 else 220),label="rail press")
        Row(Modifier.fillMaxWidth().heightIn(min=if(compactHeight) 34.dp else 48.dp).evaGlassControl(selected)
            .semantics { contentDescription=label }
            .drawBehind {
                if(glow > 0f) {
                    val radius=size.minDimension*.48f
                    drawCircle(Brush.radialGradient(listOf(c.primary.copy(alpha=glow),Color.Transparent),
                        center=center,radius=radius),radius=radius)
                }
            }
            .combinedClickable(interactionSource=interaction,indication=null,
                enabled=!busy,role=Role.Button,onClick=act,onLongClick=long)
            .padding(horizontal=if(expanded)8.dp else 0.dp)
            .drawBehind {
                val extent=22.dp.toPx()
                val x=when {
                    !expanded -> (size.width-extent)/2f
                    layoutDirection==androidx.compose.ui.unit.LayoutDirection.Rtl -> size.width-extent
                    else -> 0f
                }
                if (badge == null || expanded) drawPlaceMark(icon,badgeTint,Offset(x,(size.height-extent)/2f),extent)
            },verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=if(expanded) Arrangement.Start else Arrangement.Center) {
            if (badge != null && !expanded) PinBadgeText(badge, badgeTint)
            else Spacer(Modifier.size(22.dp))
            if(expanded) Text(label,Modifier.weight(1f).padding(start=6.dp),maxLines=1,overflow=TextOverflow.Ellipsis,
                style=MaterialTheme.typography.labelMedium)
        }
    }
    BoxWithConstraints(modifier.fillMaxHeight().padding(top=2.dp,bottom=4.dp)) {
      val viewportHeight = maxHeight
      Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = viewportHeight),
        verticalArrangement=Arrangement.spacedBy(5.dp)) {
        Cell(if(expanded)"Свернуть" else "Раскрыть источники",if(expanded)PlaceGlyph.COLLAPSE else PlaceGlyph.EXPAND,compactHeight=true,act=expand)
        Cell("Телефон",PlaceGlyph.PHONE,current==LilacSource.PHONE){onSource(LilacSource.PHONE)}
        Cell("Сеть",PlaceGlyph.NETWORK,current==LilacSource.NETWORK){onSource(LilacSource.NETWORK)}
        if(telegramShown) Cell("Telegram",PlaceGlyph.TELEGRAM,current==LilacSource.TELEGRAM){onSource(LilacSource.TELEGRAM)}
        Spacer(Modifier.height(10.dp))
        if(expanded) Text("Закреплённое",Modifier.padding(horizontal=2.dp),style=MaterialTheme.typography.labelSmall)
        val badges = remember(pinned) { pinBadgeLabels(pinned.map { it.label }) }
        pinned.forEachIndexed { index, p ->
            key(p.id) {
                Cell(p.label, if (p.isNetwork) PlaceGlyph.NETWORK else PlaceGlyph.FOLDER,
                    long = onManage, badge = badges[index], badgeTint = pinBadgeInk(index)) { onPlace(p) }
            }
        }
        // Fill unused viewport space, but collapse the spacer when the list must scroll.
        Spacer(Modifier.weight(1f))
        Cell("Закрепить",PlaceGlyph.ADD,act=onManage)
      }
    }
}
