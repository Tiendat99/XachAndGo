package vn.xachandgo.adb.ui

import android.content.Context
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import vn.xachandgo.adb.R
import java.io.File
import kotlin.math.hypot

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LauncherIconAndResourcesTest {

    private fun resolveResDrawable(name: String): File {
        val candidates = listOf(
            File("app/src/main/res/drawable/$name"),
            File("src/main/res/drawable/$name")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate drawable $name from ${File(".").absolutePath}")
    }

    @Test
    fun `launcher, round launcher, brand mark, and notification status drawables inflate cleanly`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val launcher = ContextCompat.getDrawable(ctx, R.mipmap.ic_launcher)
        val roundLauncher = ContextCompat.getDrawable(ctx, R.mipmap.ic_launcher_round)
        val brandMark = ContextCompat.getDrawable(ctx, R.drawable.ic_app_brand)
        val statusIcon = ContextCompat.getDrawable(ctx, R.drawable.ic_stat_app)

        assertNotNull(launcher)
        assertNotNull(roundLauncher)
        assertNotNull(brandMark)
        assertNotNull(statusIcon)
        assertTrue(launcher is AdaptiveIconDrawable)
        assertTrue(roundLauncher is AdaptiveIconDrawable)
    }

    @Test
    fun `minimalist phone-check foreground vector keeps all geometry strictly inside 33dp adaptive safe zone`() {
        val xmlFile = resolveResDrawable("ic_launcher_foreground.xml")
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        val parser = factory.newPullParser().apply {
            setInput(xmlFile.inputStream().reader(Charsets.UTF_8))
        }

        val androidNs = "http://schemas.android.com/apk/res/android"
        var currentTranslateY = 0.0
        var pathCount = 0
        var maxRadiusFromCenter = 0.0

        val numberPairRegex = Regex("(-?\\d+(?:\\.\\d+)?),(-?\\d+(?:\\.\\d+)?)")

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                if (parser.name == "group") {
                    currentTranslateY = parser.getAttributeValue(androidNs, "translateY")?.toDoubleOrNull() ?: 0.0
                } else if (parser.name == "path") {
                    pathCount++
                    val pathData = parser.getAttributeValue(androidNs, "pathData").orEmpty()
                    val strokeWidth = parser.getAttributeValue(androidNs, "strokeWidth")?.toDoubleOrNull() ?: 0.0

                    // Skip arc radii numbers ("A rx,ry ...") when scanning coordinate pairs
                    val cleaned = pathData.replace(Regex("A\\s*-?\\d+(?:\\.\\d+)?,-?\\d+(?:\\.\\d+)?\\s+\\d+\\s+\\d,\\d"), "")
                    numberPairRegex.findAll(cleaned).forEach { match ->
                        val x = match.groupValues[1].toDouble()
                        val y = match.groupValues[2].toDouble() + currentTranslateY
                        val dist = hypot(x - 54.0, y - 54.0) + (strokeWidth / 2.0)
                        if (dist > maxRadiusFromCenter) {
                            maxRadiusFromCenter = dist
                        }
                        assertTrue(
                            "Coordinate ($x, $y) with stroke=$strokeWidth exceeds 33dp safe zone (dist=$dist)",
                            dist <= 33.0
                        )
                    }
                }
            } else if (event == XmlPullParser.END_TAG && parser.name == "group") {
                currentTranslateY = 0.0
            }
            event = parser.next()
        }

        assertTrue("Expected clean minimalist foreground geometry (3..8 paths), got $pathCount", pathCount in 3..8)
        assertTrue("Icon artwork too tiny ($maxRadiusFromCenter)", maxRadiusFromCenter >= 18.0)
    }

    @Test
    fun `monochrome adaptive layer uses crisp evenOdd cutout and stays simple`() {
        val monoContent = resolveResDrawable("ic_launcher_monochrome.xml").readText(Charsets.UTF_8)
        assertTrue(monoContent.contains("android:fillType=\"evenOdd\""))
        val pathCount = Regex("<path\\b").findAll(monoContent).count()
        assertTrue("Expected minimalist monochrome paths (1..4), got $pathCount", pathCount in 1..4)
    }

    @Test
    fun `launcher icon uses calm friendly green palette`() {
        val fg = resolveResDrawable("ic_launcher_foreground.xml").readText(Charsets.UTF_8)
        val bg = resolveResDrawable("ic_launcher_background.xml").readText(Charsets.UTF_8)
        assertTrue("Foreground must contain Android green accent", fg.contains("#1E8E3E", ignoreCase = true))
        assertTrue("Background must contain Android green gradient", bg.contains("#34A853", ignoreCase = true) && bg.contains("#137333", ignoreCase = true))
    }

    @Test
    fun `file_paths xml covers updates, logs, and profiles and FileProvider resolves them`() {
        val xmlCandidates = listOf(
            File("app/src/main/res/xml/file_paths.xml"),
            File("src/main/res/xml/file_paths.xml")
        )
        val xmlFile = xmlCandidates.firstOrNull { it.exists() }
            ?: error("Could not locate xml/file_paths.xml from ${File(".").absolutePath}")

        val declaredPaths = mutableSetOf<String>()
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser().apply {
            setInput(xmlFile.inputStream().reader(Charsets.UTF_8))
        }
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "cache-path") {
                parser.getAttributeValue(null, "path")?.let { declaredPaths += it }
            }
            event = parser.next()
        }

        val requiredDirs = listOf("updates", "logs", "profiles")
        requiredDirs.forEach { dir ->
            assertTrue(
                "Expected file_paths.xml to declare cache-path '$dir/', found $declaredPaths",
                "$dir/" in declaredPaths || dir in declaredPaths
            )
        }

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        requiredDirs.forEach { dirName ->
            val dir = File(ctx.cacheDir, dirName).apply { mkdirs() }
            val probeFile = File(dir, "probe.txt")
            try {
                probeFile.writeText("ok", Charsets.UTF_8)
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    ctx,
                    "${ctx.packageName}.fileprovider",
                    probeFile
                )
                assertNotNull("FileProvider returned null URI for $dirName/probe.txt", uri)
                assertTrue(
                    "Expected content URI for $dirName/probe.txt, got $uri",
                    uri.toString().startsWith("content://${ctx.packageName}.fileprovider/")
                )
            } finally {
                probeFile.delete()
            }
        }
    }

    @Test
    fun `data_extraction_rules xml excludes both adb_private pk8 and enc from device transfer`() {
        val xmlCandidates = listOf(
            File("app/src/main/res/xml/data_extraction_rules.xml"),
            File("src/main/res/xml/data_extraction_rules.xml")
        )
        val xmlFile = xmlCandidates.firstOrNull { it.exists() }
            ?: error("Could not locate xml/data_extraction_rules.xml from ${File(".").absolutePath}")

        val excludedDeviceTransferFiles = mutableSetOf<String>()
        var inDeviceTransfer = false
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser().apply {
            setInput(xmlFile.inputStream().reader(Charsets.UTF_8))
        }
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "device-transfer" -> inDeviceTransfer = true
                    "exclude" -> if (inDeviceTransfer && parser.getAttributeValue(null, "domain") == "file") {
                        parser.getAttributeValue(null, "path")?.let { excludedDeviceTransferFiles += it }
                    }
                }
                XmlPullParser.END_TAG -> if (parser.name == "device-transfer") {
                    inDeviceTransfer = false
                }
            }
            event = parser.next()
        }

        assertTrue(
            "Expected device-transfer to exclude adb_private.pk8, found $excludedDeviceTransferFiles",
            "adb_private.pk8" in excludedDeviceTransferFiles
        )
        assertTrue(
            "Expected device-transfer to exclude adb_private.pk8.enc, found $excludedDeviceTransferFiles",
            "adb_private.pk8.enc" in excludedDeviceTransferFiles
        )
    }
}
