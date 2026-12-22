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
}
