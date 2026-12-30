package com.coinfolio.portfolio

import android.content.pm.PackageInfo
import android.view.View
import com.coinfolio.portfolio.data.wallets.Wallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * On a phone with a camera a wallet is connected by the code of its address: that is the main way when the wallet's app
 * is not on this phone, and is offered beside the app when it is. The address read is followed at once, and its
 * wallet's page opens; what cannot be is said in the form with the address in it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ScanWaysTest : WalletsTestBase() {
    private val connection get() = screen.connection
    private val scan get() = AppContainer.of(activity).addressScan

    @Before fun camera() {
        withCamera()
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(false)
    }

    private fun buttons(root: View) = UiNodes.all(root, whole = true).map { it.description }

    private fun installed(id: String) =
        shadowOf(activity.packageManager).installPackage(PackageInfo().apply { packageName = id })

    /** The screen of the camera was opened: it reads [address], or its owner chose to type it (null). */
    private fun reads(address: String?) {
        assertEquals(ScanActivity::class.java.name, shadowOf(activity).nextStartedActivity.component!!.className)
        scan.done(address)
        connection.resumed()
    }

    @Test fun withoutTheAppTheCameraIsTheMainWay() {
        val root = connection(Wallet.TREZOR)
        assertEquals(listOf(SCAN, HAND, "Подключить Trezor"), buttons(root))
        val shown = texts(root)
        assertTrue(shown.contains("Откройте Trezor на компьютере или другом телефоне и выберите нужный счёт."))
        assertTrue(shown.any { it.startsWith("Для Bitcoin и Litecoin лучше открыть QR-код ключа счёта (xpub)") })
        assertTrue(shown.contains(POINT))
        assertFalse("Said once", shown.contains(ELSEWHERE))
        val tonkeeper = buttons(connection(Wallet.TONKEEPER))
        assertEquals(listOf(SCAN, HAND, "Показать QR-код", "Подключить Tonkeeper"), tonkeeper)
        assertEquals(listOf(SCAN, HAND), buttons(connection(Wallet.LEDGER)))
        assertEquals(
            listOf(SCAN, HAND, "Подключить адрес TON", "Показать QR-код"),
            buttons(connection(Wallet.SAFEPAL)),
        )
        val any = "Откройте свой кошелёк на компьютере или другом телефоне и выберите нужный счёт."
        assertTrue(texts(connection()).contains(any))
    }

    @Test fun withTheAppTheCameraIsForAWalletElsewhere() {
        installed("io.trezor.suite")
        val root = connection(Wallet.TREZOR)
        assertEquals(listOf("Подключить Trezor", SCAN, HAND), buttons(root))
        val shown = texts(root)
        assertTrue(shown.contains("Нажмите «Подключить Trezor»: откроется приложение кошелька."))
        assertTrue(shown.indexOf(ELSEWHERE) in 0 until shown.indexOf(POINT))
    }

    @Test fun anAddressReadIsFollowedAtOnce() {
        tap(connection(Wallet.LEDGER), SCAN)
        assertEquals(Wallet.LEDGER, scan.asked!!.kind)
        connection.resumed()
        assertTrue("Nothing is read yet", host.opened.isEmpty())
        reads(EVM)
        assertEquals(EVM, repository.state.value.addresses.single().address)
        assertEquals(Wallet.LEDGER, repository.state.value.wallets.single().wallet)
        assertEquals(listOf("wallet/1"), host.opened)
        connection.resumed()
        assertEquals("Once", listOf("wallet/1"), host.opened)

        tap(page(), "Добавить адрес")
        val how = question()
        assertEquals(listOf(SCAN, HAND), UiDialogs.items(how))
        choose(how, 0)
        reads(GENESIS)
        assertEquals("One more of the same wallet", listOf("1", "1"), repository.state.value.addresses.map { it.owner })
    }

    @Test fun anAddressFollowedAlreadyIsSaidInTheForm() {
        follow(EVM, "", Wallet.LEDGER)
        connection.scan(Wallet.TREZOR, null)
        reads(EVM)
        val form = question()
        assertEquals("Добавить адрес Trezor", UiDialogs.title(form))
        assertTrue(texts(form).toString(), texts(form).any { it.startsWith("Этот адрес уже добавлен: кошелёк") })
        assertEquals(1, repository.state.value.addresses.size)
        assertTrue(host.opened.isEmpty())
    }

    @Test fun ofAnAddressOfSeveralNetworksItsOwnerIsAsked() {
        connection.scan(Wallet.OTHER, null)
        reads("0x2F7fe60029c6cea307f1b1ef07a42b6a41055b46c95379d5636143f7451b584e")
        val network = question()
        assertEquals("Какой сети этот адрес?", UiDialogs.title(network))
        assertTrue(UiNodes.find(network.window!!.decorView, "Sui")!!.click())
        assertEquals(1, repository.state.value.addresses.size)
        assertEquals(listOf("wallet/1"), host.opened)
    }

    @Test fun typedInsteadTheFormOpens() {
        connection.scan(Wallet.LEDGER, null)
        reads(null)
        assertEquals("Добавить адрес Ledger", UiDialogs.title(question()))
        assertTrue(host.opened.isEmpty())
    }

    @Test fun anAppThatIsNotHereIsNotNeeded() {
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true)
        tap(connection(Wallet.TREZOR), "Подключить Trezor")
        val missing = question()
        assertEquals(
            "На этом телефоне нет приложения Trezor, но устанавливать его не обязательно. Откройте Trezor на " +
                "компьютере или другом телефоне и отсканируйте QR-код адреса.",
            UiDialogs.message(missing),
        )
        assertNull(shadowOf(activity).nextStartedActivity)
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(false)
        press(UiDialogs.positive(missing))
        assertEquals(Wallet.TREZOR, scan.asked!!.kind)
        reads(EVM)
        assertEquals(listOf("wallet/1"), host.opened)
    }

    private companion object {
        const val SCAN = "Сканировать адрес камерой"
        const val HAND = "Добавить адрес вручную"
        const val POINT = "Нажмите здесь «$SCAN» и наведите телефон на код. Монеты появятся сами."
        const val ELSEWHERE = "ЕСЛИ КОШЕЛЁК НА КОМПЬЮТЕРЕ"
    }
}
