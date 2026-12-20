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

    val SpeedBolt: ImageVector by lazy {
        ImageVector.Builder("SpeedBolt", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(13f, 2f)
                lineTo(4f, 14f)
                horizontalLineTo(11f)
                lineTo(10f, 22f)
                lineTo(20f, 10f)
                horizontalLineTo(13f)
                lineTo(13f, 2f)
                close()
            }
        }.build()
    }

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

    val HistoryRestore: ImageVector by lazy {
        ImageVector.Builder("HistoryRestore", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(13f, 3f)
                curveTo(8.03f, 3f, 4f, 7.03f, 4f, 12f)
                horizontalLineTo(1f)
                lineTo(4.89f, 15.89f)
                lineTo(4.96f, 16.03f)
                lineTo(9f, 12f)
                horizontalLineTo(6f)
                curveTo(6f, 8.13f, 9.13f, 5f, 13f, 5f)
                reflectiveCurveTo(20f, 8.13f, 20f, 12f)
                reflectiveCurveTo(16.87f, 19f, 13f, 19f)
                curveTo(11.07f, 19f, 9.32f, 18.21f, 8.06f, 16.94f)
                lineTo(6.64f, 18.36f)
                curveTo(8.27f, 19.99f, 10.51f, 21f, 13f, 21f)
                curveTo(17.97f, 21f, 22f, 16.97f, 22f, 12f)
                reflectiveCurveTo(17.97f, 3f, 13f, 3f)
                close()
                moveTo(12f, 8f)
                verticalLineTo(13f)
                lineTo(16.28f, 15.54f)
                lineTo(17f, 14.33f)
                lineTo(13.5f, 12.25f)
                verticalLineTo(8f)
                horizontalLineTo(12f)
                close()
            }
        }.build()
    }

    val BugReport: ImageVector by lazy {
        ImageVector.Builder("BugReport", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(20f, 8f); horizontalLineTo(17.19f)
                curveTo(16.74f, 7.22f, 16.12f, 6.55f, 15.37f, 6.04f)
                lineTo(17f, 4.41f); lineTo(15.59f, 3f); lineTo(13.42f, 5.17f)
                curveTo(12.96f, 5.06f, 12.49f, 5f, 12f, 5f)
                reflectiveCurveTo(11.04f, 5.06f, 10.59f, 5.17f)
                lineTo(8.41f, 3f); lineTo(7f, 4.41f); lineTo(8.62f, 6.04f)
                curveTo(7.88f, 6.55f, 7.26f, 7.22f, 6.81f, 8f)
                horizontalLineTo(4f); verticalLineTo(10f); horizontalLineTo(6.09f)
                curveTo(6.04f, 10.33f, 6f, 10.66f, 6f, 11f)
                verticalLineTo(12f); horizontalLineTo(4f); verticalLineTo(14f); horizontalLineTo(6f)
                verticalLineTo(15f); curveTo(6f, 15.34f, 6.04f, 15.67f, 6.09f, 16f)
                horizontalLineTo(4f); verticalLineTo(18f); horizontalLineTo(6.81f)
                curveTo(7.85f, 19.79f, 9.78f, 21f, 12f, 21f)
                reflectiveCurveTo(16.15f, 19.79f, 17.19f, 18f)
                horizontalLineTo(20f); verticalLineTo(16f); horizontalLineTo(17.91f)
                curveTo(17.96f, 15.67f, 18f, 15.34f, 18f, 15f)
                verticalLineTo(14f); horizontalLineTo(20f); verticalLineTo(12f); horizontalLineTo(18f)
                verticalLineTo(11f); curveTo(18f, 10.66f, 17.96f, 10.33f, 17.91f, 10f)
                horizontalLineTo(20f); verticalLineTo(8f); close()
                moveTo(14f, 16f); horizontalLineTo(10f); verticalLineTo(14f); horizontalLineTo(14f); verticalLineTo(16f); close()
                moveTo(14f, 12f); horizontalLineTo(10f); verticalLineTo(10f); horizontalLineTo(14f); verticalLineTo(12f); close()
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
}
