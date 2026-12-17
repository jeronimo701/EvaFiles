package app.evafiles.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.roundToInt

internal data class ThemeInk(
    val wall: Long, val far: Long, val solid: Long, val base: Long, val edge: Long,
    val bright: Long, val foreground: Long, val muted: Long, val accent: Long,
)

internal enum class EvaTheme(val title: String, val light: Boolean, private val ink: ThemeInk) {
    LILAC("Сирень",false,ThemeInk(0xff211829,0xff473254,0xff35283f,0xff2e2338,0xff776282,0xffa18cab,0xfffaf2ff,0xffd9cce3,0xffdfc2ff)),
    IRIS("Ночной ирис",false,ThemeInk(0xff121116,0xff211d29,0xff25222c,0xff19171f,0xff78658f,0xffb493df,0xfffaf4ff,0xffd7c9e3,0xffd7bbf7)),
    AMBER("Чёрный янтарь",false,ThemeInk(0xff12110f,0xff221a11,0xff27211a,0xff181613,0xff926d39,0xffe39d39,0xfffff6e7,0xffe5d0b3,0xffffbd5f)),
    LILAC_DESK("Сиреневое стекло",false,ThemeInk(0xff100d24,0xff36254f,0xff312643,0xff251b38,0xff8064a4,0xffa88acb,0xfff9f3ff,0xffdfcfed,0xffe8caff)),
    LAVENDER("Бумажная лаванда",true,ThemeInk(0xffeee8f5,0xffddd2ea,0xfff9f4fd,0xffe6dcef,0xffafa0be,0xff72518b,0xff30213d,0xff554365,0xff57376b)),
    MINT("Мятная лагуна",false,ThemeInk(0xff071c20,0xff245152,0xff173d3c,0xff112c30,0xff4d9290,0xff6abea9,0xffecfffa,0xffc0ede4,0xffa1f2d7)),
    MALACHITE("Малахитовое стекло",false,ThemeInk(0xff122721,0xff23483d,0xff294b40,0xff1a332b,0xff58776a,0xff83bc9f,0xfff0f8f2,0xffd0e7dc,0xffb7e8d0)),
    FROST("Морозный свет",true,ThemeInk(0xffdbe9f5,0xffaeccdf,0xfff6fbff,0xffdbeaf6,0xff7092aa,0xff355c79,0xff152b3d,0xff293a4f,0xff1d3b59)),
    RIME("Яркая изморозь",true,ThemeInk(0xffe2f4ff,0xffa9d8f4,0xfff3fbff,0xffcee8fb,0xff659cc7,0xff226fa9,0xff102d4e,0xff21476a,0xff095584)),
    PEACH_TEA("Персиковый чай",true,ThemeInk(0xffffeee1,0xfff2d8ca,0xfffff8f2,0xfff4e3d8,0xffbc9b91,0xff8a4c42,0xff352327,0xff62434a,0xff793e36)),
    PEACH_SPARK("Персиковая искра",true,ThemeInk(0xffffe2ce,0xfff6b49a,0xfffff2e8,0xfffbd4bf,0xffc48369,0xffad4e31,0xff492319,0xff663f32,0xff90361e)),
    AMBER_PASTEL("Янтарная пастель",true,ThemeInk(0xfffbf2da,0xffefe1ba,0xfffff9eb,0xfff1e4c8,0xffc5ab79,0xff885920,0xff32251a,0xff5e4d31,0xff73450c)),
    AMBER_SMOKE("Дымчатый янтарь",false,ThemeInk(0xff282322,0xff42352b,0xff473a31,0xff312821,0xff89694c,0xffc2a06b,0xfffff1d8,0xffe9d1ac,0xffefca8f)),
    GRAPHITE_FLAME("Графит и пламя",false,ThemeInk(0xff18191c,0xff26252b,0xff2e2f34,0xff202126,0xff76695e,0xffd7a484,0xfffff5eb,0xffead7c9,0xffdfb499)),
    MOON_GRAPHITE("Лунный графит",false,ThemeInk(0xff181820,0xff27263a,0xff333145,0xff262538,0xff77728a,0xffaaa2c7,0xfff5f1ff,0xffdad2ea,0xffc7b8e0));
    val wall get() = Color(ink.wall)
    val far get() = Color(ink.far)
    val tone get() = Color(ink.accent)
    val foreground get() = Color(ink.foreground)
    val muted get() = Color(ink.muted)
    val solid get() = Color(ink.solid)

    fun scheme(base: ColorScheme): ColorScheme {
        if (this == LILAC) return base
        val template=if(light) lightColorScheme() else base
        val accent=tone
        val low=Color(ink.base)
        val container=solid
        val contrast=if(light) Color.White else wall
        return template.copy(
            background=wall, onBackground=foreground, surface=container, onSurface=foreground,
            surfaceVariant=lerp(container,accent,.13f), onSurfaceVariant=muted,
            primary=accent, onPrimary=contrast, primaryContainer=lerp(container,accent,.19f), onPrimaryContainer=foreground,
            secondary=if(light)muted else Color(ink.bright), onSecondary=contrast, secondaryContainer=lerp(container,accent,.13f),
            onSecondaryContainer=foreground, outline=Color(ink.bright), outlineVariant=Color(ink.edge), surfaceTint=accent,
            surfaceContainerLowest=container, surfaceContainerLow=lerp(container,low,.38f), surfaceContainer=container,
            surfaceContainerHigh=lerp(container,accent,if(light).055f else .08f), surfaceContainerHighest=lerp(container,accent,.13f)
        )
    }
}

internal enum class EvaPattern(val title: String, val deskId: Int) {
    NONE("Без узора",2), WORKSHOP("Мастерская",3), BOOKS("Книжные каракули",0),
    POST("Лунная почта",1), TRAILS("Горные тропы",4), SEA("Море и ветер",5),
    SKY("Ночное небо",6), CRYSTALS("Кристаллы",7), GARDEN("Сад",8)
}

internal data class EvaAppearance(
    val theme: EvaTheme = EvaTheme.LILAC, val pattern: EvaPattern = EvaPattern.NONE,
    val clarity: Int = 30, val matte: Int = 20,
) {
    val frost get() = matte.coerceIn(0,100) / 100f
    fun alpha(rest: Float, maxShift: Float, minimum: Float = .25f): Float =
        (rest + (30f - clarity.coerceIn(0,100)) * maxShift / 100f).coerceIn(minimum,.98f)
}

internal class EvaAppearanceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("eva-files-style", Context.MODE_PRIVATE)
    var value by mutableStateOf(EvaAppearance(
        theme = EvaTheme.entries.firstOrNull { it.name == prefs.getString("theme",null) } ?: EvaTheme.LILAC,
        pattern = EvaPattern.entries.firstOrNull { it.name == prefs.getString("pattern",null) } ?: EvaPattern.NONE,
        clarity = prefs.getInt("clarity",30).coerceIn(0,100), matte = prefs.getInt("matte",20).coerceIn(0,100),
    ))
        private set

    fun apply(next: EvaAppearance) {
        value = next
        prefs.edit().putString("theme",next.theme.name).putString("pattern",next.pattern.name)
            .putInt("clarity",next.clarity).putInt("matte",next.matte).apply()
    }
}

internal val LocalEvaAppearance = compositionLocalOf { EvaAppearance() }
internal val LocalEvaAppearanceStore = compositionLocalOf<EvaAppearanceStore?> { null }
internal val LocalEvaBaseColors = compositionLocalOf<ColorScheme?> { null }

private data class WallFrames(val sharp: ImageBitmap, val matte: ImageBitmap, val viewport: IntSize)
private class WallOrigin { var point by mutableStateOf(Offset.Zero) }
private val LocalWall = compositionLocalOf<Pair<WallFrames,WallOrigin>?> { null }

private fun wallFrames(style: EvaAppearance, width: Int, height: Int, density: Float): WallFrames? {
    if (width <= 0 || height <= 0) return null
    // One pair per viewport/appearance, reused while scrolling and during slider movement.
    val scale = minOf(1f, 920f/maxOf(width,height))
    val pxW = (width*scale).roundToInt().coerceAtLeast(1)
    val pxH = (height*scale).roundToInt().coerceAtLeast(1)
    val ink = EvaWallpaperInk(style.pattern.deskId)
    val unit = density*scale
    ink.layout(pxW/unit,pxH/unit)
    fun frame(soft: Boolean): ImageBitmap {
        val bitmap=Bitmap.createBitmap(pxW,pxH,Bitmap.Config.ARGB_8888)
        val canvas=AndroidCanvas(bitmap)
        val far=style.theme.far.toArgb()
        val wall=style.theme.wall.toArgb()
        val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader=LinearGradient(0f,0f,pxW.toFloat(),pxH.toFloat(),intArrayOf(far,wall,far),floatArrayOf(0f,.56f,1f),Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f,0f,pxW.toFloat(),pxH.toFloat(),fill)
        if(style.pattern!=EvaPattern.NONE) {
            canvas.save()
            canvas.scale(unit,unit)
            ink.draw(canvas,style.theme.muted.toArgb(),style.theme.light,soft)
            canvas.restore()
        }
        return bitmap.asImageBitmap()
    }
    val sharp=frame(false)
    return WallFrames(sharp,if(style.pattern==EvaPattern.NONE)sharp else frame(true),IntSize(width,height))
}

@Composable
internal fun EvaWallpaperSurface(modifier: Modifier = Modifier, inset: Boolean = true,
    style: EvaAppearance = LocalEvaAppearance.current, content: @Composable BoxScope.() -> Unit) {
    val density=LocalDensity.current
    val origin=remember { WallOrigin() }
    BoxWithConstraints(modifier.onGloballyPositioned { origin.point=it.positionInRoot() }) {
        val w=with(density) { maxWidth.roundToPx() }
        val h=with(density) { maxHeight.roundToPx() }
        val frames=remember(style.theme,style.pattern,w,h,density.density) { wallFrames(style,w,h,density.density) }
        val local=remember(frames,origin){ frames?.let { it to origin } }
        CompositionLocalProvider(LocalWall provides local, LocalEvaAppearance provides style) {
            Box(Modifier.fillMaxSize().background(style.theme.wall).drawBehind {
                if(frames!=null) drawImage(frames.sharp,dstSize=frames.viewport)
            }.then(if(inset)Modifier.safeDrawingPadding() else Modifier),content=content)
        }
    }
}

@Composable
internal fun Modifier.evaFrostedWallpaper(): Modifier {
    val wall = LocalWall.current ?: return this
    val amount = LocalEvaAppearance.current.frost
    if (amount <= 0f || wall.first.sharp === wall.first.matte) return this
    val own=remember { WallOrigin() }
    return onGloballyPositioned { own.point=it.positionInRoot() }.drawBehind {
        val offset=wall.second.point-own.point
        drawImage(wall.first.matte,dstOffset=IntOffset(offset.x.roundToInt(),offset.y.roundToInt()),
            dstSize=wall.first.viewport,alpha=amount)
    }
}

@Composable
internal fun EvaAppearanceDialog(store: EvaAppearanceStore, tabletop: Boolean, lowerHeight: Dp?, close: () -> Unit) {
    val installed=store.value
    var value by remember { mutableStateOf(installed) }
    var glass by remember { mutableStateOf(false) }
    val base=LocalEvaBaseColors.current ?: MaterialTheme.colorScheme
    val label=MaterialTheme.typography.labelLarge
    val sampleShape=RoundedCornerShape(14.dp)

    @Composable fun Preview() {
        val sample=value.copy(pattern=if(glass && value.pattern==EvaPattern.NONE) EvaPattern.BOOKS else value.pattern)
        val caption=if(glass && value.pattern==EvaPattern.NONE) "Предпросмотр · пробный узор" else "Предпросмотр"
        Text(caption,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        val sampleColors=value.theme.scheme(base)
        EvaWallpaperSurface(Modifier.fillMaxWidth().height(87.dp).clip(sampleShape),inset=false,style=sample) {
            val shape=RoundedCornerShape(12.dp)
            Box(Modifier.align(Alignment.Center).fillMaxWidth(.72f).height(49.dp).clip(shape)
                .evaFrostedWallpaper()
                .background(Brush.verticalGradient(listOf(sampleColors.surfaceContainerHigh.copy(alpha=value.alpha(.53f,.60f,.20f)),
                    sampleColors.surface.copy(alpha=value.alpha(.66f,.62f,.22f)))))
                .border(1.dp,sampleColors.primary.copy(alpha=.49f),shape),
                contentAlignment=Alignment.Center) {
                Text("Папка A", color=sampleColors.onSurface, style=label)
            }
        }
    }
    @Composable fun Setting(name: String, current: Int, onMove: (Int) -> Unit) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("$name: $current%",Modifier.weight(.47f),style=MaterialTheme.typography.labelMedium)
            Slider(value=current.toFloat(),onValueChange={onMove(it.roundToInt())},valueRange=0f..100f,
                modifier=Modifier.weight(.53f).semantics { contentDescription=name })
        }
    }

    LilacNetworkDialog(onDismiss=close,title="Темы и стекло",eyebrow="Eva Files · оформление",
        bodyKey=glass,tabletop=tabletop,maxPopupHeight=lowerHeight,
        confirm={Button(onClick={store.apply(value);close()}){Text("Применить")}},
        dismiss={TextButton(onClick=close){Text("Отмена")}}) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally)) {
            FilterChip(selected=!glass,onClick={glass=false},label={Text("Тема и узор")})
            FilterChip(selected=glass,onClick={glass=true},label={Text("Стекло")})
        }
        if(glass) {
            Preview()
            Setting("Прозрачность",value.clarity){value=value.copy(clarity=it)}
            Setting("Матовость",value.matte){value=value.copy(matte=it)}
            TextButton(onClick={val d=EvaAppearance();value=value.copy(clarity=d.clarity,matte=d.matte)}){Text("Сбросить стекло")}
        } else {
            val themeRow=rememberLazyListState(initialFirstVisibleItemIndex=value.theme.ordinal)
            val patternRow=rememberLazyListState(initialFirstVisibleItemIndex=value.pattern.ordinal)
            PickerRowLabel("Тема")
            LazyRow(Modifier.fillMaxWidth().semantics { contentDescription="Лента тем" },state=themeRow,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                items(EvaTheme.entries,key={it.name}) { theme ->
                    FilterChip(selected=theme==value.theme,onClick={value=value.copy(theme=theme)},
                        leadingIcon={
                            Box(Modifier.size(19.dp).clip(CircleShape).background(Brush.linearGradient(listOf(theme.wall,theme.tone)))
                                .border(1.dp,MaterialTheme.colorScheme.outlineVariant,CircleShape))
                        },
                        label={Text(theme.title,maxLines=1,softWrap=false,overflow=TextOverflow.Ellipsis)})
                }
            }
            PickerRowLabel("Узор фона")
            LazyRow(Modifier.fillMaxWidth().semantics { contentDescription="Лента узоров" },state=patternRow,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                items(EvaPattern.entries,key={it.name}) { pattern ->
                    FilterChip(selected=pattern==value.pattern,onClick={value=value.copy(pattern=pattern)},
                        leadingIcon={PatternSwatch(pattern,value.theme)},
                        label={Text(pattern.title,maxLines=1,softWrap=false,overflow=TextOverflow.Ellipsis)})
                }
            }
            Preview()
        }
    }
}

@Composable
private fun PickerRowLabel(title: String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
        verticalAlignment=Alignment.CenterVertically) {
        LilacNetworkSection(title)
        Text("Листай вбок",color=MaterialTheme.colorScheme.onSurfaceVariant,
            style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
private fun PatternSwatch(pattern: EvaPattern, theme: EvaTheme) {
    val sample=remember(pattern) { EvaWallpaperInk(pattern.deskId) }
    val shape=RoundedCornerShape(5.dp)
    Spacer(Modifier.size(width=27.dp,height=21.dp).clip(shape).background(theme.far)
        .drawBehind { drawIntoCanvas { canvas ->
            sample.preview(canvas.nativeCanvas,size.width,size.height,theme.foreground.toArgb(),theme.tone.toArgb())
        } }.border(1.dp,theme.muted.copy(alpha=.42f),shape))
}
