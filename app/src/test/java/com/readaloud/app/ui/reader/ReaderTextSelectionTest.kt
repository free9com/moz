package com.readaloud.app.ui.reader

import android.content.pm.ActivityInfo
import android.widget.Magnifier
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ReaderTextSelectionTest.NoopMagnifier::class])
class ReaderTextSelectionTest {

    /** Robolectric 未实现 Magnifier 的原生 surface，这里禁用放大镜，专注验证选择菜单。 */
    @Implements(Magnifier::class)
    class NoopMagnifier {
        @Implementation
        fun show(x: Float, y: Float) = Unit

        @Implementation
        fun dismiss() = Unit

        @Implementation
        fun update() = Unit
    }

    @get:Rule(order = 1)
    val registerTestActivity = object : TestWatcher() {
        override fun starting(description: Description) {
            super.starting(description)
            val app = RuntimeEnvironment.getApplication()
            val info = ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = app.packageName
            }
            shadowOf(app.packageManager).addOrUpdateActivity(info)
        }
    }

    @get:Rule(order = 2)
    val compose = createComposeRule()

    @Test
    fun longPressParagraphText_showsReadAloudMenuWithoutTurningPage() {
        var pageTaps = 0
        compose.setContent {
            Box(Modifier.readerPageTap { _, _ -> pageTaps++ }) {
                SelectableParagraphText(
                    text = TEXT,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.Unspecified,
                    onReadAloud = {},
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }

        compose.onNodeWithText(TEXT).performTouchInput { longClick() }
        compose.waitForIdle()

        compose.onNodeWithText("朗读").assertExists()
        compose.onNodeWithText("复制").assertExists()
        assertEquals("长按不应触发翻页", 0, pageTaps)
    }

    @Test
    fun selectionMenu_readAloudPassesCharacterOffset() {
        var readOffset = -1
        compose.setContent {
            SelectableParagraphText(
                text = TEXT,
                style = MaterialTheme.typography.bodyLarge,
                color = Color.Unspecified,
                onReadAloud = { readOffset = it },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }

        compose.onNodeWithText(TEXT).performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("朗读").performClick()
        compose.waitForIdle()

        assertTrue(
            "应把选中的非零段内字符偏移传给朗读入口，而不是从段落开头开始",
            readOffset in 1..TEXT.length,
        )
        compose.onNodeWithText("朗读").assertDoesNotExist()
    }

    @Test
    fun selectionMenu_canBeShownAgainAfterReadAloudAction() {
        compose.setContent {
            SelectableParagraphText(
                text = TEXT,
                style = MaterialTheme.typography.bodyLarge,
                color = Color.Unspecified,
                onReadAloud = {},
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }

        compose.onNodeWithText(TEXT).performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("朗读").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("朗读").assertDoesNotExist()

        compose.onNodeWithText(TEXT).performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("朗读").assertExists()
    }

    @Test
    fun tapParagraphText_stillTurnsPage() {
        var pageTaps = 0
        compose.setContent {
            Box(Modifier.readerPageTap { _, _ -> pageTaps++ }) {
                SelectableParagraphText(
                    text = TEXT,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.Unspecified,
                    onReadAloud = {},
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }

        compose.onNodeWithText(TEXT).performClick()
        compose.waitForIdle()

        assertEquals("短按正文仍应翻页", 1, pageTaps)
    }

    @Test
    fun selectionMenu_offsetIsAboveSelectedText() {
        val offset = selectionMenuOffset(
            selection = Rect(left = 40f, top = 300f, right = 260f, bottom = 330f),
            windowSize = IntSize(400, 800),
            popupSize = IntSize(180, 60),
            gapPx = 8,
        )

        assertEquals("菜单左端与选区对齐", 40, offset.x)
        assertEquals("菜单底边距选区顶部 8px", 300 - 8 - 60, offset.y)
    }

    @Test
    fun selectionMenu_offsetStaysInsideWindow() {
        val offset = selectionMenuOffset(
            selection = Rect(left = 0f, top = 10f, right = 100f, bottom = 40f),
            windowSize = IntSize(400, 800),
            popupSize = IntSize(180, 60),
            gapPx = 8,
        )

        assertEquals(0, offset.x)
        assertEquals("上方放不下时退到选区下方", 48, offset.y)

        val bottom = selectionMenuOffset(
            selection = Rect(left = 390f, top = 760f, right = 400f, bottom = 790f),
            windowSize = IntSize(400, 800),
            popupSize = IntSize(180, 60),
            gapPx = 8,
        )
        assertEquals("不超出窗口右边界", 220, bottom.x)
        assertEquals("仍在选区上方且不越界", 760 - 8 - 60, bottom.y)
    }

    private companion object {
        const val TEXT = "这是一段可以被长按选中的文字"
    }
}
