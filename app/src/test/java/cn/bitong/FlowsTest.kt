package cn.bitong

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.junit.Assert.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FlowsTest {
    // Robolectric may reuse the app data directory between native-graphics scenarios.
    @org.junit.After fun cleanup() {
        android.util.AtomicFile(File(ui.activity.noBackupFilesDir,"plans.json")).delete()
    }

    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun await(label: String) {
        try {
            ui.waitUntil(7000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("Missing $label: " + ui.onRoot().printToString(), e)
        }
        ui.waitForIdle()
    }
    private fun click(label: String) {
        await(label)
        ui.onNodeWithText(label).performClick()
    }
    // Find a list by a label, then keep the node itself: the label may scroll out of view.
    private fun listWith(label: String): SemanticsNodeInteraction {
        val id = ui.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)
            and hasAnyDescendant(hasText(label))).fetchSemanticsNode().id
        return ui.onNode(SemanticsMatcher("list $id") { it.id == id })
    }
    private fun disk() = decode(File(ui.activity.noBackupFilesDir,"plans.json").readText()).first()

    @Test fun planningKeepsAppendingAndRestoresPosition() {
        click("新建计划")
        ui.onNodeWithText("总期数").assertDoesNotExist()
        click("创建计划")
        await("记录盈亏")
        assertNull(disk().goal)
        click("规划")
        await("交易计划")
        val list = ui.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange))
        list.performScrollToIndex(48)
        ui.waitForIdle()
        list.performScrollToIndex(96)
        ui.waitForIdle()
        list.performScrollToIndex(109)
        await("第 108 期")
        ui.onNode(hasText("第 108 期") and hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        ui.onNodeWithText("指定收益率 (%)").performTextReplacement("1.25")
        click("保存目标")
        await("指定  1.25%")
        assertEquals(1.25,disk().overrides.getValue(107).toDouble(),0.0)
    }

    @Test fun fixedPlanAndSwitching() {
        click("新建计划")
        ui.onNodeWithText("计划名称").performTextReplacement("周计划")
        click("周")
        ui.onNodeWithText("固定盈利").performScrollTo().performClick()
        ui.onNode(isToggleable()).performScrollTo().performTouchInput { click() }
        click("创建计划")
        await("记录盈亏")
        assertEquals(Period.WEEK, disk().period)
        assertEquals(Mode.FIXED,disk().mode)
        assertFalse(disk().auto)
        ui.onNodeWithContentDescription("新建计划").performClick()
        click("创建计划")
        await("记录盈亏")
        ui.onNodeWithContentDescription("管理计划").performClick()
        await("切换计划")
        click("周计划")
        await("记录盈亏")
        assertEquals("周计划",disk().name)
    }

    @Test fun createLossReopenCorrectAndUndo() {
        click("新建计划")
        click("创建计划")
        click("记录盈亏")
        click("亏损")
        ui.onNodeWithText("实际净盈亏 · USDT").performTextReplacement("175.50")
        click("保存盈亏")
        await("第 2 期")
        assertEquals(-175.5, disk().entries.single().pnl.toDouble(), 0.0)
        assertTrue(disk().report().next!!.rate > .01)
        ui.activityRule.scenario.recreate()
        await("第 2 期")
        click("复盘")
        await("累计曲线")
        listWith("累计曲线").performScrollToNode(hasText("第 1 期") and hasClickAction())
        ui.onNode(hasText("第 1 期") and hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        click("盈利")
        click("保存盈亏")
        // The list is still scrolled to the record, past the chart.
        await("期末总资产")
        assertEquals(175.5, disk().entries.single().pnl.toDouble(), 0.0)
        ui.onNode(hasText("第 1 期") and hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        ui.onNodeWithText("撤销本期结算").performScrollTo().performClick()
        click("确认")
        await("还没有结算记录")
        assertTrue(disk().entries.isEmpty())
    }

    @Test fun changePeriodModeAndTarget() {
        click("新建计划")
        click("多日")
        ui.onNodeWithText("每期天数").performTextReplacement("5")
        ui.onNodeWithText("混合").performScrollTo().performClick()
        ui.onNodeWithText("目标总资产 · USDT（可选）").performTextReplacement("13500")
        click("创建计划")
        await("记录盈亏")
        val p = disk()
        assertEquals(5,p.days)
        assertEquals(Mode.MIXED,p.mode)
        assertEquals(13500.0,p.goal!!.toDouble(),0.0)
        click("规划")
        await("交易计划")
        listWith("交易计划").performScrollToNode(hasText("第 1 期") and hasClickAction())
        ui.onNode(hasText("第 1 期") and hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        ui.onNodeWithText("指定收益率 (%)").performTextReplacement("3")
        click("保存目标")
        await("指定  3.00%")
        assertEquals(3.0,disk().overrides[0]!!.toDouble(),0.0)
    }
}
