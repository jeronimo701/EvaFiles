package app.evafiles.android

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min

internal data class FileBadgeStyle(val foreground:Color,val background:Color)
internal fun badgeContrast(a:Color,b:Color):Float {
    val x=a.luminance();val y=b.luminance()
    return (max(x,y)+.05f)/(min(x,y)+.05f)
}
internal fun fileBadgeStyle(kind:FormatKind,accent:Color,surface:Color,onSurface:Color):FileBadgeStyle {
    val muted=when(kind) {
        FormatKind.PDF->Color(0xFFC27B80)
        FormatKind.SHEET->Color(0xFF77A98B)
        FormatKind.DOCUMENT->Color(0xFF789CC6)
        FormatKind.PRESENTATION->Color(0xFFC58D70)
        FormatKind.IMAGE->Color(0xFFB291C6)
        FormatKind.AUDIO->Color(0xFFB9A071)
        FormatKind.VIDEO->Color(0xFF9A91BE)
        FormatKind.ARCHIVE->Color(0xFFC4A77A)
        FormatKind.APK->Color(0xFF86AE8B)
        FormatKind.TEXT->Color(0xFF9CA4B0)
        FormatKind.CODE->Color(0xFF78A9AF)
        FormatKind.GENERIC->lerp(surface,onSurface,.48f)
    }
    val tint=if(kind==FormatKind.GENERIC)muted else lerp(accent,muted,.84f)
    val background=lerp(surface,tint,.13f)
    var foreground=lerp(tint,onSurface,.26f)
    repeat(8){if(badgeContrast(foreground,background)<4.0f)foreground=lerp(foreground,onSurface,.22f)}
    return FileBadgeStyle(foreground,background)
}

/** Hand-drawn normalized glyphs, with different silhouettes independent of colour. */
@Composable internal fun FileTypeGlyph(kind:FormatKind,tint:Color,modifier:Modifier=Modifier) {
    Canvas(modifier) {
        val unit=min(size.width,size.height)
        val origin=Offset((size.width-unit)/2f,(size.height-unit)/2f)
        fun pt(x:Float,y:Float)=origin+Offset(x*unit,y*unit)
        val width=unit*.075f
        val stroke=Stroke(width,cap=StrokeCap.Round,join=StrokeJoin.Round)
        fun line(x:Float,y:Float,x2:Float,y2:Float)=drawLine(tint,pt(x,y),pt(x2,y2),width,StrokeCap.Round)
        fun path(vararg points:Float,closed:Boolean=false,filled:Boolean=false) {
            val p=Path().apply {
                moveTo(pt(points[0],points[1]).x,pt(points[0],points[1]).y)
                for(i in 2 until points.size step 2)lineTo(pt(points[i],points[i+1]).x,pt(points[i],points[i+1]).y)
                if(closed)close()
            }
            if(filled)drawPath(p,tint)else drawPath(p,tint,style=stroke)
        }
        fun rect(x:Float,y:Float,w:Float,h:Float)=drawRect(tint,pt(x,y),Size(unit*w,unit*h),style=stroke)
        fun dot(x:Float,y:Float,r:Float=.06f)=drawCircle(tint,r*unit,pt(x,y))
        fun sheet() {
            path(.24f,.09f,.61f,.09f,.82f,.30f,.82f,.91f,.18f,.91f,.18f,.09f,closed=true)
            path(.61f,.09f,.61f,.30f,.82f,.30f)
        }
        when(kind) {
            FormatKind.IMAGE->{
                rect(.10f,.13f,.80f,.74f);dot(.69f,.34f,.09f)
                path(.15f,.73f,.39f,.46f,.55f,.65f,.68f,.53f,.86f,.75f)
            }
            FormatKind.VIDEO->{
                rect(.08f,.20f,.84f,.60f)
                path(.42f,.35f,.42f,.65f,.70f,.50f,closed=true,filled=true)
            }
            FormatKind.AUDIO->{
                path(.40f,.72f,.40f,.21f,.82f,.12f,.82f,.60f)
                line(.40f,.36f,.82f,.26f);dot(.28f,.75f,.13f);dot(.70f,.63f,.13f)
            }
            FormatKind.APK->{
                // Android robot head: recognizable antennae, cap and eyes.
                val head=Path().apply{
                    moveTo(pt(.12f,.69f).x,pt(.12f,.69f).y)
                    quadraticBezierTo(pt(.12f,.29f).x,pt(.12f,.29f).y,pt(.50f,.29f).x,pt(.50f,.29f).y)
                    quadraticBezierTo(pt(.88f,.29f).x,pt(.88f,.29f).y,pt(.88f,.69f).x,pt(.88f,.69f).y)
                }
                drawPath(head,tint,style=stroke)
                line(.12f,.69f,.88f,.69f);line(.30f,.33f,.19f,.15f);line(.70f,.33f,.81f,.15f)
                dot(.33f,.53f);dot(.67f,.53f)
            }
            FormatKind.PDF->{
                sheet()
                // Compact PDF ribbon silhouette, distinct from document text rows.
                path(.35f,.72f,.46f,.46f,.53f,.40f,.56f,.52f,.45f,.67f,.70f,.63f,.73f,.70f,.56f,.73f,.35f,.72f)
            }
            FormatKind.DOCUMENT->{sheet();line(.31f,.47f,.68f,.47f);line(.31f,.62f,.68f,.62f);line(.31f,.77f,.56f,.77f)}
            FormatKind.SHEET->{
                rect(.10f,.14f,.80f,.72f);line(.10f,.38f,.90f,.38f);line(.10f,.62f,.90f,.62f)
                line(.37f,.14f,.37f,.86f);line(.64f,.14f,.64f,.86f)
            }
            FormatKind.PRESENTATION->{
                rect(.10f,.15f,.80f,.58f);line(.50f,.73f,.50f,.90f);line(.33f,.90f,.67f,.90f)
                line(.27f,.51f,.45f,.35f);line(.45f,.35f,.61f,.51f);line(.61f,.51f,.76f,.29f)
            }
            FormatKind.ARCHIVE->{
                rect(.16f,.11f,.68f,.78f)
                repeat(4){val y=.18f+it*.12f;line(if(it%2==0).43f else .50f,y,if(it%2==0).50f else .57f,y)}
                rect(.43f,.68f,.14f,.13f)
            }
            FormatKind.CODE->{
                path(.33f,.30f,.10f,.50f,.33f,.70f);path(.69f,.30f,.90f,.50f,.69f,.70f);line(.59f,.20f,.41f,.80f)
            }
            FormatKind.TEXT->{
                line(.17f,.22f,.83f,.22f);line(.17f,.40f,.83f,.40f);line(.17f,.58f,.83f,.58f);line(.17f,.76f,.60f,.76f)
            }
            FormatKind.GENERIC->sheet()
        }
    }
}
