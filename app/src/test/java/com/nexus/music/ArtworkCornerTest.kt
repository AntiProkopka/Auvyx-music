package com.nexus.music

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.nexus.music.ui.theme.ArtworkReflection
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Guards the full player artwork corners. The blurred artwork reflection sits directly behind
 * the cover, so any of it that survives outside the rounded silhouette reads as a translucent
 * square layer at the four corners. Renders the real [ArtworkReflection] and checks the corner
 * pixels against the player background. Output: app/build/cover-render
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArtworkCornerTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    private val service = object : org.junit.rules.ExternalResource() {
        private lateinit var controller: org.robolectric.android.controller.ServiceController<com.nexus.music.playback.PlaybackService>
        override fun before() {
            val app = org.robolectric.RuntimeEnvironment.getApplication()
            org.robolectric.Shadows.shadowOf(app.packageManager)
                .setPackagesForUid(android.os.Process.myUid(), app.packageName)
            controller = org.robolectric.Robolectric.buildService(com.nexus.music.playback.PlaybackService::class.java).create()
            val name = android.content.ComponentName(app, com.nexus.music.playback.PlaybackService::class.java)
            val intent = android.content.Intent(androidx.media3.session.MediaSessionService.SERVICE_INTERFACE).setComponent(name)
            org.robolectric.Shadows.shadowOf(app).setComponentNameAndServiceForBindService(name, controller.get().onBind(intent))
        }
        override fun after() {
            (org.robolectric.RuntimeEnvironment.getApplication() as NexusApp).appScope.cancel()
            controller.destroy()
        }
    }

    @get:Rule val rules: org.junit.rules.TestRule = org.junit.rules.RuleChain.outerRule(service).around(compose)

    private val dir = File(System.getProperty("user.dir"), "build/cover-render").apply { mkdirs() }

    private val background = Color(0xFF101010)
    private val coverSide = 240.dp

    private var lightCover by mutableStateOf(true)
    private var withReflection by mutableStateOf(false)
    private var showCover by mutableStateOf(true)

    private fun bitmap(tone: Boolean): Bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
        eraseColor(if (tone) android.graphics.Color.rgb(250, 248, 244) else android.graphics.Color.rgb(8, 12, 40))
    }

    @Composable
    private fun Stack() {
        val cover = if (lightCover) lightBitmap else darkBitmap
        Box(Modifier.fillMaxSize().background(background), contentAlignment = Alignment.Center) {
            if (withReflection) ArtworkReflection(cover, Modifier.size(coverSide))
            if (showCover) Box(Modifier.size(coverSide).clip(RoundedCornerShape(30.dp))) {
                Image(cover.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }

    private val lightBitmap by lazy { bitmap(true) }
    private val darkBitmap by lazy { bitmap(false) }

    private fun capture(name: String): Bitmap {
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        FileOutputStream(File(dir, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    /** Corner of the cover's bounding square, 2dp inside it, i.e. outside the 30dp arc. */
    private fun cornerPixels(bitmap: Bitmap): List<Int> {
        val side = (coverSide.value * 2f).toInt()
        val left = (bitmap.width - side) / 2
        val top = (bitmap.height - side) / 2
        val inset = 4
        return listOf(
            bitmap.getPixel(left + inset, top + inset),
            bitmap.getPixel(left + side - inset, top + inset),
            bitmap.getPixel(left + inset, top + side - inset),
            bitmap.getPixel(left + side - inset, top + side - inset)
        )
    }

    private fun assertMatchesBackground(pixel: Int, where: String) {
        val expected = 0x10
        val channels = listOf(pixel shr 16 and 0xFF, pixel shr 8 and 0xFF, pixel and 0xFF)
        assertTrue(
            "$where leaked a layer behind the rounded corner: #${Integer.toHexString(pixel)}",
            channels.all { abs(it - expected) <= 2 }
        )
    }

    @Test
    fun reflectionNeverPaintsTheCoverCorners() {
        compose.runOnUiThread {
            compose.activity.setContent { Stack() }
        }
        for (light in listOf(true, false)) {
            val tone = if (light) "light" else "dark"
            compose.runOnUiThread { lightCover = light }
            for (reflection in listOf(true, false)) {
                compose.runOnUiThread { withReflection = reflection }
                val suffix = if (reflection) "reflection" else "cover-only"
                val bitmap = capture("corner-$tone-$suffix")
                cornerPixels(bitmap).forEachIndexed { index, pixel ->
                    assertMatchesBackground(pixel, "$tone cover corner $index ($suffix)")
                }
            }
        }
    }

    @Test
    fun reflectionStillRendersAndKeepsItsOwnRoundedShape() {
        compose.runOnUiThread {
            compose.activity.setContent { Stack() }
            lightCover = true
            withReflection = true
            showCover = false
        }
        val reflectionOnly = capture("reflection-only")
        val center = reflectionOnly.getPixel(reflectionOnly.width / 2, reflectionOnly.height / 2)
        assertTrue(
            "the reflection layer stopped drawing: #${Integer.toHexString(center)}",
            (center shr 16 and 0xFF) > 0x10 + 4
        )
        // Without the cover in the way the layer is fully visible, and it must still be
        // rounded: the corners of its bounding square stay background.
        cornerPixels(reflectionOnly).forEachIndexed { index, pixel ->
            assertMatchesBackground(pixel, "reflection-only corner $index")
        }
    }
}
