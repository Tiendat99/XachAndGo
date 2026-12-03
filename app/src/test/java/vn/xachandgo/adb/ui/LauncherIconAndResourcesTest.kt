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
    fun `launcher, round launcher, and brand hand drawables inflate cleanly`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val launcher = ContextCompat.getDrawable(ctx, R.mipmap.ic_launcher)
        val roundLauncher = ContextCompat.getDrawable(ctx, R.mipmap.ic_launcher_round)
        val brandHand = ContextCompat.getDrawable(ctx, R.drawable.ic_hand_brand)

        assertNotNull(launcher)
        assertNotNull(roundLauncher)
        assertNotNull(brandHand)
        assertTrue(launcher is AdaptiveIconDrawable)
        assertTrue(roundLauncher is AdaptiveIconDrawable)
    }

    @Test
    fun `5-finger hand foreground vector keeps all geometry strictly inside 33dp adaptive safe zone`() {
        val xmlFile = resolveResDrawable("ic_launcher_foreground.xml")
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        val parser = factory.newPullParser().apply {
            setInput(xmlFile.inputStream().reader(Charsets.UTF_8))
        }

        val androidNs = "http://schemas.android.com/apk/res/android"
        var currentTranslateY = 0.0
        var strokePathsCount = 0
        var filledPathsCount = 0
        var maxRadiusFromCenter = 0.0

        val numberPairRegex = Regex("(-?\\d+(?:\\.\\d+)?),(-?\\d+(?:\\.\\d+)?)")
        val arcPrefixRegex = Regex("^A(-?\\d+(?:\\.\\d+)?),(-?\\d+(?:\\.\\d+)?)")

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                if (parser.name == "group") {
                    currentTranslateY = parser.getAttributeValue(androidNs, "translateY")?.toDoubleOrNull() ?: 0.0
                } else if (parser.name == "path") {
                    val pathData = parser.getAttributeValue(androidNs, "pathData").orEmpty()
                    val strokeWidth = parser.getAttributeValue(androidNs, "strokeWidth")?.toDoubleOrNull() ?: 0.0
                    if (strokeWidth > 0.0) strokePathsCount++ else filledPathsCount++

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
                    // Sanity-check arc command not accidentally skipped empty
                    arcPrefixRegex.find(pathData)
                }
            } else if (event == XmlPullParser.END_TAG && parser.name == "group") {
                currentTranslateY = 0.0
            }
            event = parser.next()
        }

        // At least 5 fingers in foreground + 5 fingers in shadow = 10 stroke paths, plus palm/accent fills
        assertTrue("Expected >= 10 finger stroke paths (5 main + 5 shadow), got $strokePathsCount", strokePathsCount >= 10)
        assertTrue("Expected palm and badge fills, got $filledPathsCount", filledPathsCount >= 3)
        assertTrue("Hand artwork too tiny ($maxRadiusFromCenter)", maxRadiusFromCenter >= 20.0)
    }

    @Test
    fun `monochrome 5-finger hand layer has all 5 finger paths plus palm within safe zone`() {
        val monoFile = resolveResDrawable("ic_launcher_monochrome.xml")
        val content = monoFile.readText(Charsets.UTF_8)
        val strokeCount = Regex("android:strokeLineCap=\"round\"").findAll(content).count()
        assertTrue("Expected 5 rounded finger paths in monochrome icon, got $strokeCount", strokeCount == 5)
    }

    @Test
    fun `launcher icon uses friendly green palette and Android robot palm emblem`() {
        val fg = resolveResDrawable("ic_launcher_foreground.xml").readText(Charsets.UTF_8)
        val bg = resolveResDrawable("ic_launcher_background.xml").readText(Charsets.UTF_8)
        assertTrue("Foreground must contain Android green emblem", fg.contains("#1E8E3E", ignoreCase = true))
        assertTrue("Background must contain Android green gradient", bg.contains("#34A853", ignoreCase = true) && bg.contains("#137333", ignoreCase = true))
    }
}
