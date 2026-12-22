package vn.xachandgo.adb.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lightweight inline vector icons keeping APK size minimal (no material-icons-extended dependency).
 */
object AppIcons {

    val CleanApps: ImageVector by lazy {
        ImageVector.Builder("CleanApps", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(4f, 4f); horizontalLineTo(10f); verticalLineTo(10f); horizontalLineTo(4f); close()
                moveTo(14f, 4f); horizontalLineTo(20f); verticalLineTo(10f); horizontalLineTo(14f); close()
                moveTo(4f, 14f); horizontalLineTo(10f); verticalLineTo(20f); horizontalLineTo(4f); close()
                moveTo(14f, 16f); horizontalLineTo(20f); verticalLineTo(18f); horizontalLineTo(14f); close()
            }
        }.build()
    }

    val UpdateDownload: ImageVector by lazy {
        ImageVector.Builder("UpdateDownload", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 4f); lineTo(12f, 15f)
                moveTo(7.5f, 10.5f); lineTo(12f, 15.5f); lineTo(16.5f, 10.5f)
                moveTo(5f, 19f); lineTo(19f, 19f)
            }
        }.build()
    }

    val CheckCircle: ImageVector by lazy {
        ImageVector.Builder("CheckCircle", 20.dp, 20.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(7.5f, 12.5f); lineTo(10.5f, 15.5f); lineTo(16.5f, 9f)
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.0f) {
                moveTo(12f, 3f)
                curveTo(16.97f, 3f, 21f, 7.03f, 21f, 12f)
                reflectiveCurveTo(16.97f, 21f, 12f, 21f)
                reflectiveCurveTo(3f, 16.97f, 3f, 12f)
                reflectiveCurveTo(7.03f, 3f, 12f, 3f)
                close()
            }
        }.build()
    }

    val ErrorTriangle: ImageVector by lazy {
        ImageVector.Builder("ErrorTriangle", 20.dp, 20.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3.5f); lineTo(21f, 19.5f); horizontalLineTo(3f); close()
                moveTo(12f, 10f); lineTo(12f, 14f)
                moveTo(12f, 17f); lineTo(12.01f, 17f)
            }
        }.build()
    }

    val RefreshIcon: ImageVector by lazy {
        ImageVector.Builder("RefreshIcon", 20.dp, 20.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(20f, 11f)
                curveTo(19.5f, 6.8f, 16f, 4f, 12f, 4f)
                curveTo(8.3f, 4f, 5.2f, 6.5f, 4.3f, 10f)
                moveTo(4f, 13f)
                curveTo(4.5f, 17.2f, 8f, 20f, 12f, 20f)
                curveTo(15.7f, 20f, 18.8f, 17.5f, 19.7f, 14f)
                moveTo(17f, 4f); lineTo(20f, 4f); lineTo(20f, 7f)
                moveTo(4f, 17f); lineTo(4f, 20f); lineTo(7f, 20f)
            }
        }.build()
    }

    val SunLight: ImageVector by lazy {
        ImageVector.Builder("SunLight", 20.dp, 20.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(12f, 7.5f)
                curveTo(14.48f, 7.5f, 16.5f, 9.52f, 16.5f, 12f)
                reflectiveCurveTo(14.48f, 16.5f, 12f, 16.5f)
                reflectiveCurveTo(7.5f, 14.48f, 7.5f, 12f)
                reflectiveCurveTo(9.52f, 7.5f, 12f, 7.5f)
                close()
                moveTo(12f, 2.5f); lineTo(12f, 4.5f)
                moveTo(12f, 19.5f); lineTo(12f, 21.5f)
                moveTo(2.5f, 12f); lineTo(4.5f, 12f)
                moveTo(19.5f, 12f); lineTo(21.5f, 12f)
                moveTo(5.3f, 5.3f); lineTo(6.7f, 6.7f)
                moveTo(17.3f, 17.3f); lineTo(18.7f, 18.7f)
                moveTo(18.7f, 5.3f); lineTo(17.3f, 6.7f)
                moveTo(6.7f, 17.3f); lineTo(5.3f, 18.7f)
            }
        }.build()
    }

    val MoonDark: ImageVector by lazy {
        ImageVector.Builder("MoonDark", 20.dp, 20.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12.2f, 3f)
                curveTo(7.3f, 3.1f, 3.4f, 7.1f, 3.4f, 12f)
                curveTo(3.4f, 16.97f, 7.43f, 21f, 12.4f, 21f)
                curveTo(16.1f, 21f, 19.25f, 18.76f, 20.6f, 15.55f)
                curveTo(19.5f, 16f, 18.3f, 16.25f, 17f, 16.25f)
                curveTo(12.45f, 16.25f, 8.75f, 12.55f, 8.75f, 8f)
                curveTo(8.75f, 6.1f, 9.4f, 4.35f, 10.5f, 2.96f)
                curveTo(11.05f, 2.98f, 11.6f, 2.99f, 12.2f, 3f)
                close()
            }
        }.build()
    }

    val SettingsGear: ImageVector by lazy {
        ImageVector.Builder("SettingsGear", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 8.8f)
                curveTo(13.77f, 8.8f, 15.2f, 10.23f, 15.2f, 12f)
                reflectiveCurveTo(13.77f, 15.2f, 12f, 15.2f)
                reflectiveCurveTo(8.8f, 13.77f, 8.8f, 12f)
                reflectiveCurveTo(10.23f, 8.8f, 12f, 8.8f)
                close()
                moveTo(12f, 2.8f); lineTo(12f, 5.2f)
                moveTo(12f, 18.8f); lineTo(12f, 21.2f)
                moveTo(2.8f, 12f); lineTo(5.2f, 12f)
                moveTo(18.8f, 12f); lineTo(21.2f, 12f)
                moveTo(5.5f, 5.5f); lineTo(7.2f, 7.2f)
                moveTo(16.8f, 16.8f); lineTo(18.5f, 18.5f)
                moveTo(18.5f, 5.5f); lineTo(16.8f, 7.2f)
                moveTo(7.2f, 16.8f); lineTo(5.5f, 18.5f)
            }
        }.build()
    }

    val HomeTab: ImageVector by lazy {
        ImageVector.Builder("HomeTab", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(10f, 20f); verticalLineTo(14f); horizontalLineTo(14f); verticalLineTo(20f)
                horizontalLineTo(19f); verticalLineTo(12f); horizontalLineTo(22f)
                lineTo(12f, 3f); lineTo(2f, 12f); horizontalLineTo(5f); verticalLineTo(20f); close()
            }
        }.build()
    }

    val TuneSliders: ImageVector by lazy {
        ImageVector.Builder("TuneSliders", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(4f, 7f); lineTo(20f, 7f)
                moveTo(4f, 12f); lineTo(20f, 12f)
                moveTo(4f, 17f); lineTo(20f, 17f)
                moveTo(9f, 4.5f); lineTo(9f, 9.5f)
                moveTo(15f, 9.5f); lineTo(15f, 14.5f)
                moveTo(10f, 14.5f); lineTo(10f, 19.5f)
            }
        }.build()
    }

    val SearchGlass: ImageVector by lazy {
        ImageVector.Builder("SearchGlass", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(11f, 4.5f)
                curveTo(14.59f, 4.5f, 17.5f, 7.41f, 17.5f, 11f)
                curveTo(17.5f, 14.59f, 14.59f, 17.5f, 11f, 17.5f)
                curveTo(7.41f, 17.5f, 4.5f, 14.59f, 4.5f, 11f)
                curveTo(4.5f, 7.41f, 7.41f, 4.5f, 11f, 4.5f)
                close()
                moveTo(15.7f, 15.7f); lineTo(19.8f, 19.8f)
            }
        }.build()
    }

    val LockClosed: ImageVector by lazy {
        ImageVector.Builder("LockClosed", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(7f, 11f)
                horizontalLineTo(17f)
                curveTo(18.1f, 11f, 19f, 11.9f, 19f, 13f)
                verticalLineTo(19f)
                curveTo(19f, 20.1f, 18.1f, 21f, 17f, 21f)
                horizontalLineTo(7f)
                curveTo(5.9f, 21f, 5f, 20.1f, 5f, 19f)
                verticalLineTo(13f)
                curveTo(5f, 11.9f, 5.9f, 11f, 7f, 11f)
                close()
                moveTo(8f, 11f)
                verticalLineTo(8f)
                curveTo(8f, 5.79f, 9.79f, 4f, 12f, 4f)
                reflectiveCurveTo(16f, 5.79f, 16f, 8f)
                verticalLineTo(11f)
            }
        }.build()
    }

    val Close: ImageVector by lazy {
        ImageVector.Builder("Close", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(6.5f, 6.5f); lineTo(17.5f, 17.5f)
                moveTo(17.5f, 6.5f); lineTo(6.5f, 17.5f)
            }
        }.build()
    }

    val ChevronDown: ImageVector by lazy {
        ImageVector.Builder("ChevronDown", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(6.5f, 9.5f); lineTo(12f, 15f); lineTo(17.5f, 9.5f)
            }
        }.build()
    }

    val Delete: ImageVector by lazy {
        ImageVector.Builder("Delete", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 7f); horizontalLineTo(20f)
                moveTo(9f, 7f); verticalLineTo(4.5f); horizontalLineTo(15f); verticalLineTo(7f)
                moveTo(6.5f, 7f); lineTo(7.5f, 19.5f); horizontalLineTo(16.5f); lineTo(17.5f, 7f)
                moveTo(10f, 11f); verticalLineTo(16f)
                moveTo(14f, 11f); verticalLineTo(16f)
            }
        }.build()
    }
}
