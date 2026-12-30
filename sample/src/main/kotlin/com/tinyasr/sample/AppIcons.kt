package com.tinyasr.sample

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

private fun strokeIcon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .apply(block).build()

private fun ImageVector.Builder.line(color: Color, width: Float = 1.8f, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) {
    path(fill = null, stroke = SolidColor(color), strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block)
}

internal object AppIcons {
    fun mic(color: Color): ImageVector = strokeIcon("Mic") {
        line(color) {
            moveTo(12f, 3f)
            curveTo(10.34f, 3f, 9f, 4.34f, 9f, 6f)
            lineTo(9f, 11f)
            curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f)
            curveTo(13.66f, 14f, 15f, 12.66f, 15f, 11f)
            lineTo(15f, 6f)
            curveTo(15f, 4.34f, 13.66f, 3f, 12f, 3f)
            close()
        }
        line(color) {
            moveTo(5.5f, 11f)
            curveTo(5.5f, 14.6f, 8.4f, 17.5f, 12f, 17.5f)
            curveTo(15.6f, 17.5f, 18.5f, 14.6f, 18.5f, 11f)
        }
        line(color) {
            moveTo(12f, 17.5f); lineTo(12f, 21f)
            moveTo(8.5f, 21f); lineTo(15.5f, 21f)
        }
    }

    fun stop(color: Color): ImageVector = strokeIcon("Stop") {
        line(color, 2.2f) {
            moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 17f); lineTo(7f, 17f); close()
        }
    }

    fun file(color: Color): ImageVector = strokeIcon("File") {
        line(color) {
            moveTo(7f, 3.5f); lineTo(14f, 3.5f); lineTo(18.5f, 8f); lineTo(18.5f, 20.5f); lineTo(7f, 20.5f); close()
            moveTo(14f, 3.5f); lineTo(14f, 8f); lineTo(18.5f, 8f)
            moveTo(10f, 12.5f); lineTo(15.5f, 12.5f)
            moveTo(10f, 16f); lineTo(15.5f, 16f)
        }
    }

    fun sliders(color: Color): ImageVector = strokeIcon("Settings") {
        line(color) {
            moveTo(4f, 7f); lineTo(20f, 7f)
            moveTo(4f, 12f); lineTo(20f, 12f)
            moveTo(4f, 17f); lineTo(20f, 17f)
        }
        line(color) {
            moveTo(9f, 5f); lineTo(9f, 9f)
            moveTo(15f, 10f); lineTo(15f, 14f)
            moveTo(8f, 15f); lineTo(8f, 19f)
        }
    }

    fun search(color: Color): ImageVector = strokeIcon("Search") {
        line(color) {
            moveTo(11f, 4.5f)
            curveTo(7.4f, 4.5f, 4.5f, 7.4f, 4.5f, 11f)
            curveTo(4.5f, 14.6f, 7.4f, 17.5f, 11f, 17.5f)
            curveTo(14.6f, 17.5f, 17.5f, 14.6f, 17.5f, 11f)
            curveTo(17.5f, 7.4f, 14.6f, 4.5f, 11f, 4.5f)
            close()
            moveTo(15.5f, 15.5f); lineTo(20f, 20f)
        }
    }

    fun close(color: Color): ImageVector = strokeIcon("Close") {
        line(color) {
            moveTo(6f, 6f); lineTo(18f, 18f)
            moveTo(18f, 6f); lineTo(6f, 18f)
        }
    }

    fun chevronDown(color: Color): ImageVector = strokeIcon("ChevronDown") {
        line(color) {
            moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f)
        }
    }

    fun check(color: Color): ImageVector = strokeIcon("Check") {
        line(color, 2.0f) {
            moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7.5f)
        }
    }

    fun plus(color: Color): ImageVector = strokeIcon("Plus") {
        line(color) { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }
    }

    fun minus(color: Color): ImageVector = strokeIcon("Minus") {
        line(color) { moveTo(5f, 12f); lineTo(19f, 12f) }
    }
}
