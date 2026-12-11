package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.Portfolio
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The questions a coin's records ask before one is deleted, as the app asks them: «Удалить покупку?» (from a
 * purchase's «Удалить покупку»), «Удалить операцию?» (from an operation's «Удалить операцию») and «Обмен» (what a
 * swap's record opens, with «Удалить обмен»). Each says what will happen and offers to go back; only the answer that
 * deletes deletes, and only that record. In English they say so too. They are drawn by Compose (KitDialog), and
 * read here as a person sees them (UiDialogs), so these tests held for the platform's dialogs before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class CoinQuestionsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val coin = CoinForms(activity)

    @Before fun russian() = AppLanguage.use(false)

    @After fun close() {
        coin.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Lets what was asked show, Compose's part of it included. */
    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    /** Picks the row [index] of the list of what can be done with a record, and returns the question it asks. */
    private fun choose(index: Int): Dialog {
        settle()
        assertTrue(UiDialogs.choose(ShadowDialog.getLatestDialog(), index))
        settle()
        return ShadowDialog.getLatestDialog()
    }

    /** What [dialog] says: its title, its message and its buttons from the one that goes back. */
    private fun said(dialog: Dialog) = listOf(
        UiDialogs.title(dialog),
        UiDialogs.message(dialog),
        UiDialogs.negative(dialog).text,
        UiDialogs.positive(dialog).text,
    )

    private fun press(button: UiDialogs.Button) {
        button.press()
        settle()
    }

    @Test fun deletingAPurchaseAsksFirstAndDeletesOnlyThatPurchase() {
        coin.purchaseActions(CoinForms.PURCHASE)
        val question = choose(1) // «Удалить покупку»

        assertEquals(
            listOf(
                "Удалить покупку?",
                "Покупка будет удалена с телефона и из облака. Восстановление — из JSON-копии.",
                "Отмена",
                "Удалить",
            ),
            said(question),
        )
        press(UiDialogs.negative(question))
        assertFalse(question.isShowing)
        assertEquals("«Отмена» deletes nothing", emptyList<String>(), coin.deleted)

        coin.purchaseActions(CoinForms.PURCHASE)
        press(UiDialogs.positive(choose(1)))
        assertEquals(listOf("purchase buy1"), coin.deleted)
    }

    @Test fun deletingAnOperationSaysWhatIsUndoneAndDeletesOnlyThatOperation() {
        coin.operationActions(CoinForms.FEE)
        val question = choose(1) // «Удалить операцию»

        assertEquals(
            listOf(
                "Удалить операцию?",
                "Изменение −0,001 BTC будет отменено. История покупок и вложенная сумма сохранятся.",
                "Отмена",
                "Удалить",
            ),
            said(question),
        )
        press(UiDialogs.negative(question))
        assertEquals(emptyList<String>(), coin.deleted)

        coin.operationActions(CoinForms.FEE)
        press(UiDialogs.positive(choose(1)))
        assertEquals(listOf("operation fee1"), coin.deleted)
    }

    @Test fun aSwapsRecordSaysHowASwapIsKeptAndDeletesTheWholeSwap() {
        coin.purchaseActions(SWAP_PURCHASE)
        settle()
        val swap = ShadowDialog.getLatestDialog()

        assertEquals(
            listOf(
                "Обмен",
                "Обмен хранится как продажа одной монеты и покупка другой на ту же сумму. " +
                    "Чтобы изменить его, удалите и запишите заново.",
                "Закрыть",
                "Удалить обмен",
            ),
            said(swap),
        )
        press(UiDialogs.negative(swap))
        assertEquals(emptyList<String>(), coin.deleted)

        coin.operationActions(SWAP_SALE)
        settle()
        press(UiDialogs.positive(ShadowDialog.getLatestDialog()))
        assertEquals(listOf("swap swap_1"), coin.deleted)
    }

    @Test fun theQuestionsAreDrawnByCompose() {
        coin.purchaseActions(CoinForms.PURCHASE)
        val purchase = choose(1)
        coin.dismissAll()
        coin.operationActions(CoinForms.FEE)
        val operation = choose(1)
        coin.dismissAll()
        coin.purchaseActions(SWAP_PURCHASE)
        settle()

        val kinds = listOf(purchase, operation, ShadowDialog.getLatestDialog()).map { it.javaClass.simpleName }
        assertEquals(listOf("KitDialog", "KitDialog", "KitDialog"), kinds)
    }

    @Test fun theQuestionsAreAskedInEnglish() {
        AppLanguage.use(true)

        coin.purchaseActions(CoinForms.PURCHASE)
        val purchase = said(choose(1))
        coin.dismissAll()
        coin.operationActions(CoinForms.FEE)
        val operation = said(choose(1))
        coin.dismissAll()
        coin.purchaseActions(SWAP_PURCHASE)
        settle()
        val swap = said(ShadowDialog.getLatestDialog())

        assertEquals(listOf("Delete purchase?", shownText(PURCHASE_TEXT), "Cancel", "Delete"), purchase)
        assertEquals(
            listOf("Delete operation?", "The change −0.001 BTC" + OPERATION_TAIL_EN, "Cancel", "Delete"),
            operation,
        )
        assertEquals(listOf("Swap", shownText(SWAP_TEXT), "Close", shownText("Удалить обмен")), swap)
    }

    private companion object {
        const val PURCHASE_TEXT = "Покупка будет удалена с телефона и из облака. Восстановление — из JSON-копии."
        const val OPERATION_TAIL = " будет отменено. История покупок и вложенная сумма сохранятся."
        const val OPERATION_TAIL_EN = " will be undone. Purchase history and the invested amount will be kept."
        const val SWAP_TEXT = "Обмен хранится как продажа одной монеты и покупка другой на ту же сумму. " +
            "Чтобы изменить его, удалите и запишите заново."

        /** The purchase of Bitcoin a swap wrote and the sale of Ethereum it wrote, under one id. */
        val SWAP_PURCHASE = Portfolio.Purchase("swap_1", CoinForms.COIN, 0.1, 50_000.0, "2026-03-15", 5_000.0)
        val SWAP_SALE =
            Portfolio.BalanceOperation.sale("swap_1", "ethereum", 2.0, 2_500.0, 5_000.0, "2026-03-15", "")
    }
}
