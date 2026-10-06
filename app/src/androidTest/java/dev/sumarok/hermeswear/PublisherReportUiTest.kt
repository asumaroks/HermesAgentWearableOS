package dev.sumarok.hermeswear

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import org.junit.Assert
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PublisherReportUiTest {
    @get:Rule val compose = createComposeRule()
    @Test fun restoresEditedReportAndReceipt() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            MaterialTheme { ReportPane("Исходный ответ", {}, configured = true) { text, reason ->
                Assert.assertEquals("Исправленный ответ", text)
                Assert.assertEquals("Причина", reason)
                "restored-receipt"
            } }
        }
        fun node(text: String): SemanticsNodeInteraction {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
            return compose.onNodeWithText(text)
        }
        node("Выбранный ответ").performTextReplacement("Исправленный ответ")
        node("Причина жалобы").performTextInput("Причина")
        restoration.emulateSavedInstanceStateRestore()
        node("Исправленный ответ").assertExists()
        node("Причина").assertExists()
        node("Отправить жалобу").performClick()
        compose.waitForIdle()
        node("Номер: restored-receipt").assertExists()
        restoration.emulateSavedInstanceStateRestore()
        node("Номер: restored-receipt").assertExists()
    }
    @Test fun requiresExplicitSubmitAndKeepsFailureVisible() {
        val calls = AtomicInteger()
        compose.setContent {
            MaterialTheme {
                ReportPane("Выбранный ответ", {}, configured = true) { text, reason ->
                    Assert.assertEquals("Выбранный ответ", text)
                    Assert.assertEquals("Неприемлемый ответ", reason)
                    if (calls.incrementAndGet() == 1) throw IllegalStateException("Отправка не удалась")
                    "receipt-123"
                }
            }
        }
        Assert.assertEquals(0, calls.get())
        fun node(text: String): SemanticsNodeInteraction {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
            return compose.onNodeWithText(text)
        }
        node("Причина жалобы").performTextInput("Неприемлемый ответ")
        Assert.assertEquals(0, calls.get())
        node("Отправить жалобу").performClick()
        compose.waitUntil(5000) { calls.get() == 1 }
        node("Отправка не удалась").assertExists()
        node("Отправить жалобу").performClick()
        compose.waitUntil(5000) { calls.get() == 2 }
        node("Жалоба получена издателем").assertExists()
    }
}
