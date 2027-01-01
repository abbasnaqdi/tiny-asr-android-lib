package com.tinyasr.sample.ui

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
    fun sun(color: Color): ImageVector = strokeIcon("Sun") {
        line(color) {
            moveTo(12f, 8f)
            curveTo(9.8f, 8f, 8f, 9.8f, 8f, 12f)
            curveTo(8f, 14.2f, 9.8f, 16f, 12f, 16f)
            curveTo(14.2f, 16f, 16f, 14.2f, 16f, 12f)
            curveTo(16f, 9.8f, 14.2f, 8f, 12f, 8f)
            close()
            moveTo(12f, 2.5f); lineTo(12f, 5f)
            moveTo(12f, 19f); lineTo(12f, 21.5f)
            moveTo(2.5f, 12f); lineTo(5f, 12f)
            moveTo(19f, 12f); lineTo(21.5f, 12f)
            moveTo(5.3f, 5.3f); lineTo(7.1f, 7.1f)
            moveTo(16.9f, 16.9f); lineTo(18.7f, 18.7f)
            moveTo(18.7f, 5.3f); lineTo(16.9f, 7.1f)
            moveTo(7.1f, 16.9f); lineTo(5.3f, 18.7f)
        }
    }

    fun moon(color: Color): ImageVector = strokeIcon("Moon") {
        path(fill = SolidColor(color)) {
            moveTo(20.6f, 14.6f)
            curveTo(19.0f, 15.3f, 17.2f, 15.6f, 15.4f, 15.3f)
            curveTo(11.2f, 14.7f, 8.2f, 10.9f, 8.7f, 6.7f)
            curveTo(8.8f, 5.5f, 9.1f, 4.3f, 9.6f, 3.3f)
            curveTo(5.4f, 4.2f, 2.5f, 8.2f, 3.3f, 12.6f)
            curveTo(4.1f, 17.0f, 8.3f, 20.0f, 12.7f, 19.2f)
            curveTo(16.0f, 18.6f, 18.8f, 16.1f, 20.1f, 12.9f)
            curveTo(20.3f, 13.4f, 20.5f, 14.0f, 20.6f, 14.6f)
            close()
        }
    }

    fun copy(color: Color): ImageVector = strokeIcon("Copy") {
        line(color) {
            moveTo(8.5f, 8.5f); lineTo(18.5f, 8.5f); lineTo(18.5f, 20f); lineTo(8.5f, 20f); close()
            moveTo(5.5f, 15.5f); lineTo(5.5f, 4f); lineTo(15.5f, 4f); lineTo(15.5f, 6.5f)
        }
    }

    fun share(color: Color): ImageVector = strokeIcon("Share") {
        line(color) {
            moveTo(12f, 15.5f); lineTo(12f, 3.5f)
            moveTo(8f, 7.5f); lineTo(12f, 3.5f); lineTo(16f, 7.5f)
            moveTo(5f, 12.5f); lineTo(5f, 20f); lineTo(19f, 20f); lineTo(19f, 12.5f)
        }
    }

    fun info(color: Color): ImageVector = strokeIcon("Info") {
        line(color) {
            moveTo(12f, 3.5f)
            curveTo(7.3f, 3.5f, 3.5f, 7.3f, 3.5f, 12f)
            curveTo(3.5f, 16.7f, 7.3f, 20.5f, 12f, 20.5f)
            curveTo(16.7f, 20.5f, 20.5f, 16.7f, 20.5f, 12f)
            curveTo(20.5f, 7.3f, 16.7f, 3.5f, 12f, 3.5f)
            close()
            moveTo(12f, 10.5f); lineTo(12f, 16.5f)
            moveTo(12f, 7.3f); lineTo(12.05f, 7.3f)
        }
    }


    fun keyboard(color: Color): ImageVector = strokeIcon("Keyboard") {
        line(color) {
            moveTo(4f, 6.5f); lineTo(20f, 6.5f); curveTo(21.1f, 6.5f, 22f, 7.4f, 22f, 8.5f)
            lineTo(22f, 15.5f); curveTo(22f, 16.6f, 21.1f, 17.5f, 20f, 17.5f)
            lineTo(4f, 17.5f); curveTo(2.9f, 17.5f, 2f, 16.6f, 2f, 15.5f)
            lineTo(2f, 8.5f); curveTo(2f, 7.4f, 2.9f, 6.5f, 4f, 6.5f); close()
            moveTo(6f, 10f); lineTo(6.1f, 10f)
            moveTo(9f, 10f); lineTo(9.1f, 10f)
            moveTo(12f, 10f); lineTo(12.1f, 10f)
            moveTo(15f, 10f); lineTo(15.1f, 10f)
            moveTo(18f, 10f); lineTo(18.1f, 10f)
            moveTo(7f, 14f); lineTo(17f, 14f)
        }
    }

    fun backspace(color: Color): ImageVector = strokeIcon("Backspace") {
        line(color) {
            moveTo(8f, 6f); lineTo(20f, 6f); lineTo(20f, 18f); lineTo(8f, 18f); close()
            moveTo(4f, 12f); lineTo(8f, 6f)
            moveTo(4f, 12f); lineTo(8f, 18f)
            moveTo(11.5f, 9.5f); lineTo(16.5f, 14.5f)
            moveTo(16.5f, 9.5f); lineTo(11.5f, 14.5f)
        }
    }

    fun enter(color: Color): ImageVector = strokeIcon("Enter") {
        line(color) {
            moveTo(19f, 6f); lineTo(19f, 12f); lineTo(6f, 12f)
            moveTo(10f, 8f); lineTo(6f, 12f); lineTo(10f, 16f)
        }
    }

    fun send(color: Color): ImageVector = strokeIcon("Send") {
        line(color) {
            moveTo(4f, 11.5f); lineTo(20f, 4f); lineTo(16.5f, 20f); lineTo(12.5f, 13.2f); close()
            moveTo(12.5f, 13.2f); lineTo(20f, 4f)
        }
    }

    fun emoji(color: Color): ImageVector = strokeIcon("Emoji") {
        line(color) {
            moveTo(12f, 3.5f)
            curveTo(7.3f, 3.5f, 3.5f, 7.3f, 3.5f, 12f)
            curveTo(3.5f, 16.7f, 7.3f, 20.5f, 12f, 20.5f)
            curveTo(16.7f, 20.5f, 20.5f, 16.7f, 20.5f, 12f)
            curveTo(20.5f, 7.3f, 16.7f, 3.5f, 12f, 3.5f); close()
            moveTo(9f, 9.5f); lineTo(9.01f, 9.5f)
            moveTo(15f, 9.5f); lineTo(15.01f, 9.5f)
            moveTo(8.5f, 14f); curveTo(9.8f, 15.8f, 14.2f, 15.8f, 15.5f, 14f)
        }
    }

    fun shift(color: Color): ImageVector = strokeIcon("Shift") {
        line(color) {
            moveTo(12f, 4f); lineTo(4.5f, 12.5f); lineTo(9f, 12.5f); lineTo(9f, 19f)
            lineTo(15f, 19f); lineTo(15f, 12.5f); lineTo(19.5f, 12.5f); close()
        }
    }

    fun globe(color: Color): ImageVector = strokeIcon("Globe") {
        line(color) {
            moveTo(12f, 3.5f)
            curveTo(7.3f, 3.5f, 3.5f, 7.3f, 3.5f, 12f)
            curveTo(3.5f, 16.7f, 7.3f, 20.5f, 12f, 20.5f)
            curveTo(16.7f, 20.5f, 20.5f, 16.7f, 20.5f, 12f)
            curveTo(20.5f, 7.3f, 16.7f, 3.5f, 12f, 3.5f); close()
            moveTo(3.8f, 12f); lineTo(20.2f, 12f)
            moveTo(12f, 3.5f)
            curveTo(9.6f, 6f, 8.5f, 8.9f, 8.5f, 12f)
            curveTo(8.5f, 15.1f, 9.6f, 18f, 12f, 20.5f)
            curveTo(14.4f, 18f, 15.5f, 15.1f, 15.5f, 12f)
            curveTo(15.5f, 8.9f, 14.4f, 6f, 12f, 3.5f)
        }
    }


    fun translate(color: Color): ImageVector = strokeIcon("Translate") {
        line(color, 1.8f) {
            moveTo(4f, 15.5f); lineTo(7.2f, 7.5f); lineTo(10.4f, 15.5f)
            moveTo(5.3f, 12.8f); lineTo(9.1f, 12.8f)
            moveTo(13.5f, 5.5f); lineTo(20f, 5.5f)
            moveTo(16.8f, 3.8f); lineTo(16.8f, 7.2f)
            moveTo(13.2f, 8.6f); lineTo(20.3f, 8.6f)
            moveTo(15.2f, 8.6f)
            curveTo(15.1f, 12.5f, 13.6f, 15.2f, 11.5f, 17f)
            moveTo(15.8f, 10.8f)
            curveTo(17f, 13.2f, 18.4f, 15f, 20.5f, 16.6f)
        }
    }

}
