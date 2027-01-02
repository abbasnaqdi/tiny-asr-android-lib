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
        line(color, 2.1f) {
            moveTo(12f, 14.5f)
            curveTo(14.2f, 14.5f, 15.9f, 12.7f, 15.9f, 10.5f)
            lineTo(15.9f, 5.5f)
            curveTo(15.9f, 3.3f, 14.2f, 1.5f, 12f, 1.5f)
            curveTo(9.8f, 1.5f, 8.1f, 3.3f, 8.1f, 5.5f)
            lineTo(8.1f, 10.5f)
            curveTo(8.1f, 12.7f, 9.8f, 14.5f, 12f, 14.5f)
            close()
        }
        line(color, 2.1f) {
            moveTo(5.5f, 10.5f)
            curveTo(5.5f, 14.2f, 8.4f, 17.1f, 12f, 17.1f)
            curveTo(15.6f, 17.1f, 18.5f, 14.2f, 18.5f, 10.5f)
        }
        line(color, 2.1f) {
            moveTo(12f, 17.1f); lineTo(12f, 21.2f)
            moveTo(8.4f, 21.2f); lineTo(15.6f, 21.2f)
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
        // Rounded gear (Material-style settings), cleaner than a menu-like sliders glyph.
        path(fill = SolidColor(color)) {
            moveTo(19.14f, 12.94f)
            curveTo(19.18f, 12.64f, 19.2f, 12.33f, 19.2f, 12f)
            curveTo(19.2f, 11.68f, 19.18f, 11.36f, 19.13f, 11.06f)
            lineTo(21.16f, 9.48f)
            curveTo(21.34f, 9.34f, 21.39f, 9.07f, 21.28f, 8.87f)
            lineTo(19.36f, 5.55f)
            curveTo(19.24f, 5.33f, 18.99f, 5.26f, 18.77f, 5.33f)
            lineTo(16.38f, 6.29f)
            curveTo(15.88f, 5.91f, 15.35f, 5.59f, 14.76f, 5.35f)
            lineTo(14.4f, 2.81f)
            curveTo(14.36f, 2.57f, 14.16f, 2.4f, 13.92f, 2.4f)
            lineTo(10.08f, 2.4f)
            curveTo(9.84f, 2.4f, 9.65f, 2.57f, 9.61f, 2.81f)
            lineTo(9.25f, 5.35f)
            curveTo(8.66f, 5.59f, 8.12f, 5.92f, 7.63f, 6.29f)
            lineTo(5.24f, 5.33f)
            curveTo(5.02f, 5.25f, 4.77f, 5.33f, 4.65f, 5.55f)
            lineTo(2.74f, 8.87f)
            curveTo(2.62f, 9.08f, 2.66f, 9.34f, 2.86f, 9.48f)
            lineTo(4.89f, 11.06f)
            curveTo(4.84f, 11.36f, 4.8f, 11.69f, 4.8f, 12f)
            curveTo(4.8f, 12.31f, 4.82f, 12.64f, 4.87f, 12.94f)
            lineTo(2.84f, 14.52f)
            curveTo(2.66f, 14.66f, 2.61f, 14.93f, 2.72f, 15.13f)
            lineTo(4.64f, 18.45f)
            curveTo(4.76f, 18.67f, 5.01f, 18.74f, 5.23f, 18.67f)
            lineTo(7.62f, 17.71f)
            curveTo(8.12f, 18.09f, 8.65f, 18.41f, 9.24f, 18.65f)
            lineTo(9.6f, 21.19f)
            curveTo(9.65f, 21.43f, 9.84f, 21.6f, 10.08f, 21.6f)
            lineTo(13.92f, 21.6f)
            curveTo(14.16f, 21.6f, 14.36f, 21.43f, 14.39f, 21.19f)
            lineTo(14.75f, 18.65f)
            curveTo(15.34f, 18.41f, 15.88f, 18.09f, 16.37f, 17.71f)
            lineTo(18.76f, 18.67f)
            curveTo(18.98f, 18.75f, 19.23f, 18.67f, 19.35f, 18.45f)
            lineTo(21.27f, 15.13f)
            curveTo(21.39f, 14.91f, 21.34f, 14.66f, 21.15f, 14.52f)
            close()
            moveTo(12f, 15.6f)
            curveTo(10.02f, 15.6f, 8.4f, 13.98f, 8.4f, 12f)
            curveTo(8.4f, 10.02f, 10.02f, 8.4f, 12f, 8.4f)
            curveTo(13.98f, 8.4f, 15.6f, 10.02f, 15.6f, 12f)
            curveTo(15.6f, 13.98f, 13.98f, 15.6f, 12f, 15.6f)
            close()
        }
        path(fill = SolidColor(Color.Transparent)) { }
    }

    fun search(color: Color): ImageVector = strokeIcon("Search") {
        line(color, 2.2f) {
            moveTo(11f, 4.2f)
            curveTo(7.2f, 4.2f, 4.2f, 7.2f, 4.2f, 11f)
            curveTo(4.2f, 14.8f, 7.2f, 17.8f, 11f, 17.8f)
            curveTo(14.8f, 17.8f, 17.8f, 14.8f, 17.8f, 11f)
            curveTo(17.8f, 7.2f, 14.8f, 4.2f, 11f, 4.2f)
            close()
            moveTo(15.7f, 15.7f); lineTo(20.2f, 20.2f)
        }
    }

    fun close(color: Color): ImageVector = strokeIcon("Close") {
        line(color, 2.2f) {
            moveTo(6.2f, 6.2f); lineTo(17.8f, 17.8f)
            moveTo(17.8f, 6.2f); lineTo(6.2f, 17.8f)
        }
    }

    fun chevronDown(color: Color): ImageVector = strokeIcon("ChevronDown") {
        line(color, 2.2f) {
            moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f)
        }
    }

    fun check(color: Color): ImageVector = strokeIcon("Check") {
        line(color, 2.4f) {
            moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7.2f)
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
        line(color, 2.1f) {
            moveTo(9f, 8.5f); lineTo(17.5f, 8.5f)
            curveTo(18.6f, 8.5f, 19.5f, 9.4f, 19.5f, 10.5f)
            lineTo(19.5f, 19f)
            curveTo(19.5f, 20.1f, 18.6f, 21f, 17.5f, 21f)
            lineTo(9f, 21f)
            curveTo(7.9f, 21f, 7f, 20.1f, 7f, 19f)
            lineTo(7f, 10.5f)
            curveTo(7f, 9.4f, 7.9f, 8.5f, 9f, 8.5f)
            close()
        }
        line(color, 2.1f) {
            moveTo(5f, 15.5f); lineTo(5f, 5.5f)
            curveTo(5f, 4.4f, 5.9f, 3.5f, 7f, 3.5f)
            lineTo(16f, 3.5f)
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
        line(color, 2.1f) {
            moveTo(8.5f, 6.2f); lineTo(19.2f, 6.2f)
            curveTo(20.3f, 6.2f, 21.2f, 7.1f, 21.2f, 8.2f)
            lineTo(21.2f, 15.8f)
            curveTo(21.2f, 16.9f, 20.3f, 17.8f, 19.2f, 17.8f)
            lineTo(8.5f, 17.8f)
            lineTo(3.2f, 12f); close()
            moveTo(11f, 9.6f); lineTo(16.4f, 14.4f)
            moveTo(16.4f, 9.6f); lineTo(11f, 14.4f)
        }
    }

    fun enter(color: Color): ImageVector = strokeIcon("Enter") {
        line(color, 2.2f) {
            moveTo(19.2f, 5.8f); lineTo(19.2f, 12.2f); lineTo(5.8f, 12.2f)
            moveTo(10f, 8f); lineTo(5.8f, 12.2f); lineTo(10f, 16.4f)
        }
    }

    fun send(color: Color): ImageVector = strokeIcon("Send") {
        line(color) {
            moveTo(4f, 11.5f); lineTo(20f, 4f); lineTo(16.5f, 20f); lineTo(12.5f, 13.2f); close()
            moveTo(12.5f, 13.2f); lineTo(20f, 4f)
        }
    }

    fun emoji(color: Color): ImageVector = strokeIcon("Emoji") {
        line(color, 2.1f) {
            moveTo(12f, 3.2f)
            curveTo(7.1f, 3.2f, 3.2f, 7.1f, 3.2f, 12f)
            curveTo(3.2f, 16.9f, 7.1f, 20.8f, 12f, 20.8f)
            curveTo(16.9f, 20.8f, 20.8f, 16.9f, 20.8f, 12f)
            curveTo(20.8f, 7.1f, 16.9f, 3.2f, 12f, 3.2f)
            close()
            moveTo(8.9f, 9.4f); lineTo(9.05f, 9.4f)
            moveTo(14.95f, 9.4f); lineTo(15.1f, 9.4f)
            moveTo(8.4f, 13.8f)
            curveTo(9.8f, 15.9f, 14.2f, 15.9f, 15.6f, 13.8f)
        }
    }

    fun shift(color: Color): ImageVector = strokeIcon("Shift") {
        line(color, 2.1f) {
            moveTo(12f, 3.6f); lineTo(4f, 12.4f); lineTo(8.8f, 12.4f); lineTo(8.8f, 20f)
            lineTo(15.2f, 20f); lineTo(15.2f, 12.4f); lineTo(20f, 12.4f); close()
        }
    }

    fun globe(color: Color): ImageVector = strokeIcon("Globe") {
        // Solid Material "public" globe: immediately readable at key/gutter sizes.
        path(fill = SolidColor(color)) {
            moveTo(12f, 2f)
            curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f)
            curveTo(2f, 17.52f, 6.48f, 22f, 12f, 22f)
            curveTo(17.52f, 22f, 22f, 17.52f, 22f, 12f)
            curveTo(22f, 6.48f, 17.52f, 2f, 12f, 2f)
            close()
            moveTo(11f, 19.93f)
            curveTo(7.05f, 19.44f, 4f, 16.08f, 4f, 12f)
            curveTo(4f, 11.38f, 4.08f, 10.79f, 4.21f, 10.21f)
            lineTo(9f, 15f)
            lineTo(9f, 16f)
            curveTo(9f, 17.1f, 9.9f, 18f, 11f, 18f)
            close()
            moveTo(17.9f, 17.39f)
            curveTo(17.64f, 16.58f, 16.9f, 16f, 16f, 16f)
            lineTo(15f, 16f)
            lineTo(15f, 13f)
            curveTo(15f, 12.45f, 14.55f, 12f, 14f, 12f)
            lineTo(8f, 12f)
            lineTo(8f, 10f)
            lineTo(10f, 10f)
            curveTo(10.55f, 10f, 11f, 9.55f, 11f, 9f)
            lineTo(11f, 7f)
            lineTo(13f, 7f)
            curveTo(14.1f, 7f, 15f, 6.1f, 15f, 5f)
            lineTo(15f, 4.59f)
            curveTo(17.93f, 5.78f, 20f, 8.65f, 20f, 12f)
            curveTo(20f, 14.08f, 19.2f, 15.97f, 17.9f, 17.39f)
            close()
        }
    }

    fun chevronRight(color: Color): ImageVector = strokeIcon("ChevronRight") {
        line(color, 2.2f) {
            moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f)
        }
    }

    fun translate(color: Color): ImageVector = strokeIcon("Translate") {
        // Standard rounded Material translate glyph (A + 文), immediately recognizable.
        path(fill = SolidColor(color)) {
            moveTo(12.87f, 15.07f)
            lineTo(10.33f, 12.56f)
            lineTo(10.36f, 12.53f)
            curveTo(12.1f, 10.59f, 13.34f, 8.36f, 14.07f, 6f)
            lineTo(17f, 6f); lineTo(17f, 4f); lineTo(10f, 4f); lineTo(10f, 2f); lineTo(8f, 2f); lineTo(8f, 4f)
            lineTo(1f, 4f); lineTo(1f, 6f); lineTo(12.17f, 6f)
            curveTo(11.55f, 7.92f, 10.49f, 9.75f, 9.05f, 11.35f)
            curveTo(8.12f, 10.32f, 7.35f, 9.19f, 6.74f, 8f)
            lineTo(4.74f, 8f)
            curveTo(5.49f, 9.63f, 6.49f, 11.17f, 7.74f, 12.56f)
            lineTo(2.65f, 17.58f); lineTo(4.06f, 19f); lineTo(9.05f, 14f)
            lineTo(12.16f, 17.11f); lineTo(12.87f, 15.07f); close()
            moveTo(18.5f, 10f)
            lineTo(16.5f, 10f)
            lineTo(12f, 22f)
            lineTo(14f, 22f)
            lineTo(15.12f, 19f)
            lineTo(19.87f, 19f)
            lineTo(21f, 22f)
            lineTo(23f, 22f)
            lineTo(18.5f, 10f); close()
            moveTo(15.88f, 17f)
            lineTo(17.5f, 12.67f)
            lineTo(19.12f, 17f)
            lineTo(15.88f, 17f); close()
        }
    }

}
