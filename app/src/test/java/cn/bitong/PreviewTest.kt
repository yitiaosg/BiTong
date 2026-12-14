package cn.bitong

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Sample data lives inside the test sandbox only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], qualifiers = "zh-rCN-w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PreviewTest {
    // Robolectric may reuse the app data directory between native-graphics scenarios.
    @org.junit.After fun cleanup() {
        android.util.AtomicFile(File(ui.activity.noBackupFilesDir,"plans.json")).delete()
    }

    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun screen(label: String, filename: String) {
        try {
            ui.waitUntil(7000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("Missing $label: " + ui.onRoot().printToString(), e)
        }
        ui.waitForIdle()
        val bitmap = ui.runOnIdle {
            val view = ui.activity.window.decorView
            Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also {
                view.draw(android.graphics.Canvas(it))
            }
        }
        val dir = File("build/previews").apply { mkdirs() }
        File(dir, "$filename.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
    }

    @Test fun render() {
        screen("新建计划", "welcome")
        ui.onNodeWithText("新建计划").performClick()
        screen("创建计划","setup")
        ui.onNodeWithText("创建计划").performClick()
        screen("记录盈亏","overview")
    }
}
