package id.optmobileku.ui

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Ikon vektor satu keluarga (garis 2dp, ujung membulat, kanvas 24)
 * digambar sendiri sebagai ImageVector: tanpa dependensi ikon besar
 * dan tanpa emoji sebagai ikon struktural. Warna mengikuti tint
 * pemanggil; ikon dekoratif bagi TalkBack (label dari teks/semantics).
 */
object OptIcons {

    private fun icon(
        name: String,
        block: ImageVector.Builder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

    private fun ImageVector.Builder.stroke(block: PathBuilder.() -> Unit) {
        path(
            fill = null,
            stroke = SolidColor(IconVectorInk),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }

    private fun ImageVector.Builder.filled(block: PathBuilder.() -> Unit) {
        path(fill = SolidColor(IconVectorInk), pathBuilder = block)
    }

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcTo(r, r, 0f, true, true, cx + r, cy)
        arcTo(r, r, 0f, true, true, cx - r, cy)
        close()
    }

    private fun PathBuilder.roundRect(
        x: Float, y: Float, w: Float, h: Float, r: Float,
    ) {
        moveTo(x + r, y)
        lineTo(x + w - r, y)
        arcTo(r, r, 0f, false, true, x + w, y + r)
        lineTo(x + w, y + h - r)
        arcTo(r, r, 0f, false, true, x + w - r, y + h)
        lineTo(x + r, y + h)
        arcTo(r, r, 0f, false, true, x, y + h - r)
        lineTo(x, y + r)
        arcTo(r, r, 0f, false, true, x + r, y)
        close()
    }

    val Home: ImageVector = icon("home") {
        stroke {
            moveTo(3f, 10.5f)
            lineTo(12f, 3f)
            lineTo(21f, 10.5f)
        }
        stroke {
            moveTo(5f, 9.5f)
            lineTo(5f, 21f)
            lineTo(19f, 21f)
            lineTo(19f, 9.5f)
        }
    }

    val HomeFilled: ImageVector = icon("home-filled") {
        filled {
            moveTo(12f, 3f)
            lineTo(21f, 10.5f)
            lineTo(19f, 10.5f)
            lineTo(19f, 21f)
            lineTo(14.5f, 21f)
            lineTo(14.5f, 15.5f)
            lineTo(9.5f, 15.5f)
            lineTo(9.5f, 21f)
            lineTo(5f, 21f)
            lineTo(5f, 10.5f)
            lineTo(3f, 10.5f)
            close()
        }
    }

    val GridFilled: ImageVector = icon("grid-filled") {
        filled { roundRect(3f, 3f, 8f, 8f, 2f) }
        filled { roundRect(13f, 3f, 8f, 8f, 2f) }
        filled { roundRect(3f, 13f, 8f, 8f, 2f) }
        filled { roundRect(13f, 13f, 8f, 8f, 2f) }
    }

    val Bolt: ImageVector = icon("bolt") {
        stroke {
            moveTo(13f, 2f)
            lineTo(4f, 14f)
            lineTo(10f, 14f)
            lineTo(9f, 22f)
            lineTo(20f, 10f)
            lineTo(13f, 10f)
            close()
        }
    }

    val BoltFilled: ImageVector = icon("bolt-filled") {
        filled {
            moveTo(13f, 2f)
            lineTo(4f, 14f)
            lineTo(10f, 14f)
            lineTo(9f, 22f)
            lineTo(20f, 10f)
            lineTo(13f, 10f)
            close()
        }
    }

    val Grid: ImageVector = icon("grid") {
        stroke { roundRect(3f, 3f, 8f, 8f, 2f) }
        stroke { roundRect(13f, 3f, 8f, 8f, 2f) }
        stroke { roundRect(3f, 13f, 8f, 8f, 2f) }
        stroke { roundRect(13f, 13f, 8f, 8f, 2f) }
    }

    val More: ImageVector = icon("more") {
        filled { circle(5f, 12f, 1.9f) }
        filled { circle(12f, 12f, 1.9f) }
        filled { circle(19f, 12f, 1.9f) }
    }

    val EyeOff: ImageVector = icon("eye-off") {
        stroke {
            moveTo(2f, 12f)
            curveTo(5f, 5.5f, 19f, 5.5f, 22f, 12f)
            curveTo(19f, 18.5f, 5f, 18.5f, 2f, 12f)
            close()
        }
        stroke { circle(12f, 12f, 3f) }
        stroke {
            moveTo(4f, 4f)
            lineTo(20f, 20f)
        }
    }

    val Terminal: ImageVector = icon("terminal") {
        stroke { roundRect(3f, 4f, 18f, 16f, 3f) }
        stroke {
            moveTo(7f, 9f)
            lineTo(10.5f, 12f)
            lineTo(7f, 15f)
        }
        stroke {
            moveTo(13f, 15.5f)
            lineTo(17f, 15.5f)
        }
    }

    val Log: ImageVector = icon("log") {
        stroke { roundRect(5f, 3f, 14f, 18f, 2f) }
        stroke {
            moveTo(8.5f, 8f)
            lineTo(15.5f, 8f)
        }
        stroke {
            moveTo(8.5f, 12f)
            lineTo(15.5f, 12f)
        }
        stroke {
            moveTo(8.5f, 16f)
            lineTo(12.5f, 16f)
        }
    }

    val Info: ImageVector = icon("info") {
        stroke { circle(12f, 12f, 9f) }
        stroke {
            moveTo(12f, 11f)
            lineTo(12f, 16.5f)
        }
        filled { circle(12f, 7.8f, 1.3f) }
    }

    val Sliders: ImageVector = icon("sliders") {
        stroke {
            moveTo(4f, 7f)
            lineTo(20f, 7f)
        }
        stroke {
            moveTo(4f, 12f)
            lineTo(20f, 12f)
        }
        stroke {
            moveTo(4f, 17f)
            lineTo(20f, 17f)
        }
        filled { circle(9f, 7f, 2.3f) }
        filled { circle(15f, 12f, 2.3f) }
        filled { circle(8f, 17f, 2.3f) }
    }

    val Check: ImageVector = icon("check") {
        stroke {
            moveTo(4.5f, 12.5f)
            lineTo(9.5f, 17.5f)
            lineTo(19.5f, 6.5f)
        }
    }

    val ChevronRight: ImageVector = icon("chevron-right") {
        stroke {
            moveTo(9f, 5f)
            lineTo(16f, 12f)
            lineTo(9f, 19f)
        }
    }

    val Battery: ImageVector = icon("battery") {
        stroke {
            roundRect(2.5f, 8f, 16f, 8f, 2.5f)
            moveTo(21.5f, 10.5f)
            lineTo(21.5f, 13.5f)
        }
        filled { roundRect(5f, 10.5f, 7f, 3f, 1f) }
    }

    val Lock: ImageVector = icon("lock") {
        stroke {
            roundRect(5f, 10.5f, 14f, 9.5f, 2f)
            moveTo(8.5f, 10.5f)
            lineTo(8.5f, 8f)
            arcTo(3.5f, 3.5f, 0f, false, true, 15.5f, 8f)
            lineTo(15.5f, 10.5f)
        }
        filled { circle(12f, 15.2f, 1.6f) }
    }

    val Warning: ImageVector = icon("warning") {
        stroke {
            moveTo(12f, 3.5f)
            lineTo(21.5f, 20f)
            lineTo(2.5f, 20f)
            close()
        }
        stroke {
            moveTo(12f, 10f)
            lineTo(12f, 14.5f)
        }
        filled { circle(12f, 17.2f, 1.2f) }
    }

    val ChevronUp: ImageVector = icon("chevron-up") {
        stroke {
            moveTo(5f, 15f)
            lineTo(12f, 8f)
            lineTo(19f, 15f)
        }
    }

    val ChevronDown: ImageVector = icon("chevron-down") {
        stroke {
            moveTo(5f, 9f)
            lineTo(12f, 16f)
            lineTo(19f, 9f)
        }
    }

    val Search: ImageVector = icon("search") {
        stroke {
            circle(10.5f, 10.5f, 6f)
            moveTo(15.2f, 15.2f)
            lineTo(20.5f, 20.5f)
        }
    }

    val Refresh: ImageVector = icon("refresh") {
        stroke { moveTo(20f,12f); arcTo(8f,8f,0f,true,true,12f,20f); arcTo(8f,8f,0f,true,true,4f,12f); arcTo(8f,8f,0f,true,true,12f,4f); arcTo(8f,8f,0f,true,false,18.5f,7f) }
        stroke { moveTo(18.5f,3.5f); lineTo(18.5f,7.5f); lineTo(14.5f,7.5f) }
    }
    val Shield: ImageVector = icon("shield") {
        stroke { moveTo(12f,3f); lineTo(19f,5.5f); lineTo(19f,11f); curveTo(19f,16f,16f,19.5f,12f,21f); curveTo(8f,19.5f,5f,16f,5f,11f); lineTo(5f,5.5f); close() }
        stroke { moveTo(9f,12f); lineTo(11.2f,14.2f); lineTo(15f,9.8f) }
    }
    val Trash: ImageVector = icon("trash") {
        stroke { moveTo(4f,7f); lineTo(20f,7f); moveTo(9f,7f); lineTo(9.5f,4f); lineTo(14.5f,4f); lineTo(15f,7f) }
        stroke { moveTo(6f,7f); lineTo(7f,20f); lineTo(17f,20f); lineTo(18f,7f); moveTo(10f,11f); lineTo(10.3f,16f); moveTo(14f,11f); lineTo(13.7f,16f) }
    }
    val Globe: ImageVector = icon("globe") {
        stroke { circle(12f,12f,9f) }
        stroke { moveTo(3f,12f); lineTo(21f,12f); moveTo(12f,3f); curveTo(15.5f,7f,15.5f,17f,12f,21f); curveTo(8.5f,17f,8.5f,7f,12f,3f) }
    }
    val Wifi: ImageVector = icon("wifi") {
        stroke { moveTo(3f,9.5f); curveTo(8f,5f,16f,5f,21f,9.5f); moveTo(6f,13f); curveTo(9.5f,10f,14.5f,10f,18f,13f); moveTo(9f,16.5f); curveTo(11f,15f,13f,15f,15f,16.5f) }
        filled { circle(12f,19.5f,1.4f) }
    }
    val Display: ImageVector = icon("display") {
        stroke { roundRect(3f,4.5f,18f,13f,2.5f); moveTo(9f,21f); lineTo(15f,21f); moveTo(12f,17.5f); lineTo(12f,21f) }
    }
    val Sun: ImageVector = icon("sun") {
        stroke { circle(12f,12f,4f) }
        stroke { moveTo(12f,2.5f); lineTo(12f,5f); moveTo(12f,19f); lineTo(12f,21.5f); moveTo(2.5f,12f); lineTo(5f,12f); moveTo(19f,12f); lineTo(21.5f,12f); moveTo(5f,5f); lineTo(6.8f,6.8f); moveTo(17.2f,17.2f); lineTo(19f,19f); moveTo(19f,5f); lineTo(17.2f,6.8f); moveTo(6.8f,17.2f); lineTo(5f,19f) }
    }
    val Moon: ImageVector = icon("moon") {
        stroke { moveTo(20f,14.5f); curveTo(16.5f,17f,11f,16.5f,8f,13f); curveTo(5.5f,10f,5.8f,5.5f,8.5f,3.5f); curveTo(6f,6f,6f,10f,8.5f,13f); curveTo(11.5f,16.5f,16.5f,17.5f,20f,14.5f); close() }
    }
    val Clock: ImageVector = icon("clock") {
        stroke { circle(12f,12f,9f); moveTo(12f,7f); lineTo(12f,12f); lineTo(15.5f,14f) }
    }
    val Bell: ImageVector = icon("bell") {
        stroke { moveTo(6f,16f); lineTo(6f,10.5f); curveTo(6f,6.5f,8.5f,4f,12f,4f); curveTo(15.5f,4f,18f,6.5f,18f,10.5f); lineTo(18f,16f); lineTo(19.5f,18.5f); lineTo(4.5f,18.5f); close() }
        filled { circle(12f,20.8f,1.3f) }
    }
    val Rotate: ImageVector = icon("rotate") {
        stroke { roundRect(7f,3f,10f,18f,2.5f); moveTo(10.5f,18f); lineTo(13.5f,18f) }
    }
    val Activity: ImageVector = icon("activity") {
        stroke { moveTo(3f,12f); lineTo(8f,12f); lineTo(11f,5f); lineTo(14.5f,19f); lineTo(17f,12f); lineTo(21f,12f) }
    }
    val Gear: ImageVector = icon("gear") {
        stroke { circle(12f,12f,3.2f) }
        stroke { moveTo(12f,3f); lineTo(12f,6f); moveTo(12f,18f); lineTo(12f,21f); moveTo(3f,12f); lineTo(6f,12f); moveTo(18f,12f); lineTo(21f,12f); moveTo(5.6f,5.6f); lineTo(7.7f,7.7f); moveTo(16.3f,16.3f); lineTo(18.4f,18.4f); moveTo(18.4f,5.6f); lineTo(16.3f,7.7f); moveTo(7.7f,16.3f); lineTo(5.6f,18.4f) }
    }
    val Database: ImageVector = icon("database") {
        stroke { moveTo(4f,6f); arcTo(8f,3f,0f,true,false,20f,6f); arcTo(8f,3f,0f,true,false,4f,6f); moveTo(4f,6f); lineTo(4f,18f); arcTo(8f,3f,0f,true,false,20f,18f); lineTo(20f,6f); moveTo(4f,12f); arcTo(8f,3f,0f,true,false,20f,12f) }
    }
    val Gamepad: ImageVector = icon("gamepad") {
        stroke { roundRect(2.5f,7.5f,19f,10f,5f); moveTo(8f,10.5f); lineTo(8f,14.5f); moveTo(6f,12.5f); lineTo(10f,12.5f) }
        filled { circle(15.5f,11f,1.2f); circle(18f,13.8f,1.2f) }
    }
    val Snow: ImageVector = icon("snow") {
        stroke { moveTo(12f,3f); lineTo(12f,21f); moveTo(4.2f,7.5f); lineTo(19.8f,16.5f); moveTo(19.8f,7.5f); lineTo(4.2f,16.5f); moveTo(9f,5f); lineTo(12f,7f); lineTo(15f,5f); moveTo(9f,19f); lineTo(12f,17f); lineTo(15f,19f) }
    }
    val Stop: ImageVector = icon("stop") { filled { roundRect(6f,6f,12f,12f,2.5f) } }
    val Play: ImageVector = icon("play") { filled { moveTo(8f,5f); lineTo(19f,12f); lineTo(8f,19f); close() } }
    val Copy: ImageVector = icon("copy") {
        stroke { roundRect(9f,9f,11f,11f,2.5f); moveTo(5f,15f); lineTo(5f,6.5f); curveTo(5f,5f,6f,4f,7.5f,4f); lineTo(15f,4f) }
    }
    val Share: ImageVector = icon("share") {
        stroke { moveTo(12f,15f); lineTo(12f,3.5f); moveTo(7.5f,7.5f); lineTo(12f,3f); lineTo(16.5f,7.5f); moveTo(5f,12f); lineTo(5f,19f); curveTo(5f,20f,6f,21f,7f,21f); lineTo(17f,21f); curveTo(18f,21f,19f,20f,19f,19f); lineTo(19f,12f) }
    }
    val Save: ImageVector = icon("save") {
        stroke { moveTo(5f,4f); lineTo(16f,4f); lineTo(20f,8f); lineTo(20f,20f); lineTo(5f,20f); close(); moveTo(8f,4f); lineTo(8f,9f); lineTo(15f,9f); lineTo(15f,4f); roundRect(8f,14f,8f,6f,1f) }
    }
    val Download: ImageVector = icon("download") {
        stroke { moveTo(12f,3.5f); lineTo(12f,15f); moveTo(7f,10.5f); lineTo(12f,15.5f); lineTo(17f,10.5f); moveTo(4f,19f); lineTo(20f,19f) }
    }
    val Undo: ImageVector = icon("undo") {
        stroke { moveTo(8f,6f); lineTo(4f,10f); lineTo(8f,14f); moveTo(4.5f,10f); lineTo(14f,10f); curveTo(18f,10f,20f,13f,20f,16f); curveTo(20f,19f,17.5f,20.5f,14f,20.5f); lineTo(9f,20.5f) }
    }
    val Wrench: ImageVector = icon("wrench") {
        stroke { moveTo(14.5f,6.5f); curveTo(16f,4f,19f,3.5f,20.5f,4.5f); curveTo(19.5f,7f,18f,8.5f,15.5f,9f); lineTo(8f,16.5f); curveTo(6f,18.5f,3.5f,18f,3f,15.5f); curveTo(3.5f,13f,6f,11.5f,8.5f,12f); lineTo(13f,7.5f); curveTo(13.5f,7f,14f,6.8f,14.5f,6.5f); close() }
    }
    val Eye: ImageVector = icon("eye") {
        stroke { moveTo(2f,12f); curveTo(5f,5.5f,19f,5.5f,22f,12f); curveTo(19f,18.5f,5f,18.5f,2f,12f); close() }
        stroke { circle(12f,12f,3f) }
    }
    val Key: ImageVector = icon("key") {
        stroke { circle(8f,14f,4.5f); moveTo(11.2f,10.8f); lineTo(20f,3f); moveTo(16.5f,6.5f); lineTo(19.5f,9.5f); moveTo(13.8f,9.2f); lineTo(16f,11.4f) }
    }
    val Gauge: ImageVector = icon("gauge") {
        stroke { moveTo(4f,19f); arcTo(9f,9f,0f,true,true,20f,19f); moveTo(12f,15f); lineTo(16f,9f) }
        filled { circle(12f,15.5f,1.5f) }
    }
    val Layers: ImageVector = icon("layers") {
        stroke { moveTo(12f,3.5f); lineTo(21f,8f); lineTo(12f,12.5f); lineTo(3f,8f); close(); moveTo(4f,12.5f); lineTo(12f,16.5f); lineTo(20f,12.5f); moveTo(4f,16.5f); lineTo(12f,20.5f); lineTo(20f,16.5f) }
    }
    val Language: ImageVector = icon("language") {
        stroke { moveTo(4f,6f); lineTo(13f,6f); moveTo(8.5f,4f); lineTo(8.5f,6f); curveTo(8.5f,10f,6f,13.5f,3.5f,15.5f); moveTo(6f,10f); curveTo(8f,13f,10.5f,15f,13.5f,16f); moveTo(13f,20.5f); lineTo(16.5f,11f); lineTo(20f,20.5f); moveTo(14.3f,17.5f); lineTo(18.7f,17.5f) }
    }
    val History: ImageVector = icon("history") {
        stroke { moveTo(4f,12f); arcTo(8f,8f,0f,true,true,12f,20f); arcTo(8f,8f,0f,true,true,20f,12f); arcTo(8f,8f,0f,true,true,12f,4f); arcTo(8f,8f,0f,true,false,5.5f,7f); moveTo(5.5f,3.5f); lineTo(5.5f,7.5f); lineTo(9.5f,7.5f); moveTo(12f,8f); lineTo(12f,12.5f); lineTo(15.5f,14.5f) }
    }
}
