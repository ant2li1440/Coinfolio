package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Firestore document format of users/{uid}/purchases, assets and balanceOperations, pinned
 * field by field: what a write stores, what a stored document reads back as, and which stored
 * documents are refused. Old documents must keep reading the same way. A refusal gives its reason in Russian, the
 * app's own language, from the app's resources (a test application starts in the language of Robolectric's en-US).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CloudDocumentsContractTest {
    @Before fun russian() = AppLanguage.use(false)

    private fun call(name: String, vararg args: Any?): Any? {
        val method = Documents.owner.declaredMethods.single { it.name == name }
        method.isAccessible = true
        return try {
            method.invoke(null, *args)
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw e.targetException
        }
    }

    private object Documents {
        val owner: Class<*> = CloudDocuments::class.java
    }

    @Suppress("UNCHECKED_CAST")
    private fun write(name: String, value: Any): Map<String, Any?> {
        val stored = call(name, value) as Map<String, Any?>
        assertEquals(FieldValue.serverTimestamp().javaClass, stored["updatedAt"]?.javaClass)
        return stored - "updatedAt"
    }

    private fun document(id: String, fields: Map<String, Any?>): DocumentSnapshot {
        val document = mock(DocumentSnapshot::class.java)
        `when`(document.id).thenReturn(id)
        `when`(document.get(org.mockito.ArgumentMatchers.anyString())).thenAnswer { fields[it.getArgument(0)] }
        `when`(document.contains(org.mockito.ArgumentMatchers.anyString()))
            .thenAnswer { fields.containsKey(it.getArgument<String>(0)) }
        return document
    }

    private fun refused(name: String, document: DocumentSnapshot): String {
        try {
            call(name, document)
        } catch (e: IllegalArgumentException) {
            return e.message!!
        }
        fail("accepted")
        return ""
    }

    @Test fun aPurchaseIsStoredWithTheseFields() {
        val purchase = Portfolio.Purchase("p1", "bitcoin", 0.5, 40000.0, "2024-01-10", 20100.0)
        assertEquals(
            mapOf("coin" to "bitcoin", "quantity" to 0.5, "price" to 40000.0, "date" to "2024-01-10",
                "invested" to 20100.0),
            write("fields", purchase),
        )
    }

    @Test fun aStoredPurchaseReadsBack() {
        val read = call("parse", document("p1", mapOf("coin" to "bitcoin", "quantity" to 0.5,
            "price" to 40000L, "date" to "2024-01-10", "invested" to 20100.0))) as Portfolio.Purchase
        assertEquals(listOf("p1", "bitcoin", "2024-01-10"), listOf(read.id, read.coin, read.date))
        assertEquals(0.5, read.quantity, 0.0)
        assertEquals(40000.0, read.price, 0.0)
        assertEquals(20100.0, read.invested, 0.0)
    }

    @Test fun aVersionOnePurchaseWithoutInvestedCostsQuantityTimesPrice() {
        val read = call("parse", document("old", mapOf("coin" to "bitcoin", "quantity" to 0.25,
            "price" to 30000.0, "date" to "2023-05-01"))) as Portfolio.Purchase
        assertEquals(7500.0, read.invested, 0.0)
    }

    @Test fun brokenPurchasesAreRefused() {
        val good = mapOf("coin" to "bitcoin", "quantity" to 0.5, "price" to 40000.0, "date" to "2024-01-10")
        assertEquals("Некорректная запись.", refused("parse", document("p", good - "price")))
        assertEquals("Некорректная запись.", refused("parse", document("p", good + ("quantity" to "0.5"))))
        assertEquals("Некорректная сумма покупки.", refused("parse", document("p", good + ("invested" to null))))
        assertEquals("Некорректный идентификатор покупки.", refused("parse", document("bad id", good)))
    }

    @Test fun aPurchaseInAnotherCurrencyIsStoredWithItsDealAndNoUsdPriceOrAmount() {
        val purchase = Portfolio.Purchase("p1", "bitcoin", 0.5, "2024-01-10", Deal("EUR", 32000.0, 16080.0, 1.25))
        assertEquals(
            mapOf("coin" to "bitcoin", "quantity" to 0.5, "date" to "2024-01-10", "currency" to "EUR",
                "dealPrice" to 32000.0, "dealAmount" to 16080.0, "usdRate" to 1.25),
            write("fields", purchase),
        )
    }

    @Test fun aStoredPurchaseInAnotherCurrencyReadsBackInUsdAtItsRate() {
        val read = call("parse", document("p1", IN_EUR)) as Portfolio.Purchase
        assertEquals(listOf("p1", "bitcoin", "2024-01-10"), listOf(read.id, read.coin, read.date))
        assertEquals(0.5, read.quantity, 0.0)
        // 32 000 EUR and 16 080 EUR at 1.25 USD for a euro, to the last bit.
        assertEquals(40000.0, read.price, 0.0)
        assertEquals(20100.0, read.invested, 0.0)
        val deal = read.deal!!
        assertEquals("EUR", deal.currency)
        assertEquals(listOf(32000.0, 16080.0, 1.25), listOf(deal.price, deal.amount, deal.usdRate))
    }

    @Test fun aStoredPurchaseInUsdHasNoDeal() {
        val read = call("parse", document("p1", mapOf("coin" to "bitcoin", "quantity" to 0.5,
            "price" to 40000.0, "date" to "2024-01-10", "invested" to 20100.0))) as Portfolio.Purchase
        assertNull(read.deal)
    }

    @Test fun brokenPurchasesInAnotherCurrencyAreRefused() {
        val broken = "Некорректная запись."
        assertEquals(broken, refused("parse", document("p", IN_EUR + ("price" to 40000.0))))
        assertEquals(broken, refused("parse", document("p", IN_EUR + ("invested" to 20100.0))))
        assertEquals(broken, refused("parse", document("p", IN_EUR - "usdRate")))
        assertEquals(broken, refused("parse", document("p", IN_EUR + ("dealAmount" to "16080"))))
        assertEquals(broken, refused("parse", document("p", IN_EUR + ("currency" to 978L))))
        val currency = "Валюта покупки — это трёхбуквенный код, кроме USD."
        assertEquals(currency, refused("parse", document("p", IN_EUR + ("currency" to "USD"))))
        assertEquals(currency, refused("parse", document("p", IN_EUR + ("currency" to "eur"))))
        val rate = "Курс валюты к USD должен быть больше нуля и не превышать 1 000 000."
        assertEquals(rate, refused("parse", document("p", IN_EUR + ("usdRate" to 0.0))))
        assertEquals(rate, refused("parse", document("p", IN_EUR + ("usdRate" to 2e6))))
        assertEquals("Цена в валюте покупки должна быть неотрицательной и не превышать 10¹⁵.",
            refused("parse", document("p", IN_EUR + ("dealPrice" to -1.0))))
        assertEquals("Сумма в валюте покупки должна быть неотрицательной и не превышать 10³⁰.",
            refused("parse", document("p", IN_EUR + ("dealAmount" to 2e30))))
    }

    @Test fun anAssetIsStoredWithItsNameAndSymbol() {
        assertEquals(mapOf("name" to "My Token", "symbol" to "MTK"),
            write("assetFields", Portfolio.Asset("my-token", "MTK", "My Token", "◈")))
        val read = call("parseAsset", document("my-token", mapOf("name" to "My Token", "symbol" to "MTK")))
            as Portfolio.Asset
        assertEquals(listOf("my-token", "MTK", "My Token", "◈"), listOf(read.id, read.symbol, read.name, read.glyph))
        assertEquals("Некорректное описание актива.", refused("parseAsset", document("x", mapOf("name" to "X"))))
    }

    @Test fun aFeeIsStoredWithoutPriceAndASaleWithIt() {
        val fee = Portfolio.BalanceOperation("f1", "bitcoin", Portfolio.FEE, -0.002, "2024-04-01", "x",
            Double.NaN, Double.NaN)
        assertEquals(mapOf("coin" to "bitcoin", "type" to "fee", "quantity" to -0.002, "date" to "2024-04-01",
            "note" to "x"), write("balanceOperationFields", fee))
        val sale = Portfolio.BalanceOperation("s1", "bitcoin", Portfolio.SALE, -0.1, "2024-06-01", "",
            50000.0, 5000.0)
        assertEquals(mapOf("coin" to "bitcoin", "type" to "sale", "quantity" to -0.1, "date" to "2024-06-01",
            "note" to "", "price" to 50000.0, "proceeds" to 5000.0), write("balanceOperationFields", sale))
    }

    @Test fun storedOperationsReadBack() {
        val fee = call("parseBalanceOperation", document("f1", mapOf("coin" to "bitcoin", "type" to "fee",
            "quantity" to -0.002, "date" to "2024-04-01", "note" to "x", "price" to 1.0)))
            as Portfolio.BalanceOperation
        assertEquals(listOf("f1", "bitcoin", "fee", "2024-04-01", "x"),
            listOf(fee.id, fee.coin, fee.type, fee.date, fee.note))
        assertTrue("a fee never takes a stored price", fee.price.isNaN() && fee.proceeds.isNaN())
        val income = call("parseBalanceOperation", document("i1", mapOf("coin" to "bitcoin", "type" to "income",
            "quantity" to 0.01, "date" to "2024-05-01", "note" to "", "price" to 60000L, "proceeds" to 600L)))
            as Portfolio.BalanceOperation
        assertEquals(60000.0, income.price, 0.0)
        assertEquals(600.0, income.proceeds, 0.0)
    }

    @Test fun brokenOperationsAreRefused() {
        val sale = mapOf("coin" to "bitcoin", "type" to "sale", "quantity" to -0.1, "date" to "2024-06-01",
            "note" to "", "price" to 50000.0, "proceeds" to 5000.0)
        assertEquals("Некорректная операция с балансом.",
            refused("parseBalanceOperation", document("s", sale - "note")))
        assertEquals("Некорректная продажа.", refused("parseBalanceOperation", document("s", sale - "proceeds")))
        assertEquals("Некорректный идентификатор операции с балансом.",
            refused("parseBalanceOperation", document("a/b", sale)))
    }

    private companion object {
        /** 0.5 BTC bought for euros: 32 000 EUR a coin, 16 080 EUR in all, at 1.25 USD for a euro that day. */
        val IN_EUR = mapOf("coin" to "bitcoin", "quantity" to 0.5, "date" to "2024-01-10", "currency" to "EUR",
            "dealPrice" to 32000L, "dealAmount" to 16080.0, "usdRate" to 1.25)
    }
}
