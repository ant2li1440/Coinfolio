package com.coinfolio.portfolio

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Looper
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.connect.TrezorSide
import com.coinfolio.portfolio.data.wallets.connect.WalletApp
import com.coinfolio.portfolio.data.wallets.connect.WalletSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * A Trezor connected through Trezor Suite: its accounts are followed as one wallet, those followed already stay where
 * they are, and nothing is asked for while another app on the phone could read the answer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TrezorConnectionTest : WalletsTestBase() {
    private val connection get() = screen.connection
    private val state get() = repository.state.value

    /** The link Suite was opened with; null when it was not. */
    private fun asked(): String? = shadowOf(activity).nextStartedActivity?.let {
        assertEquals("io.trezor.suite", it.`package`)
        it.dataString
    }

    /** Suite opens the link back of [asked] with [response]. */
    private fun answers(asked: String, response: String) {
        val callback = Uri.parse(WalletSide.parameters(asked).getValue("callback"))
        val back = callback.buildUpon().appendQueryParameter("response", response).build()
        connection.back(Intent(Intent.ACTION_VIEW, back))
        connection.resumed()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** What the last question says; null when there is none. */
    private fun said(): String? = UiDialogs.message(question())

    @Test fun itsAccountsAreFollowedAsOneWallet() {
        val root = connection(Wallet.TREZOR)
        assertEquals(
            listOf("Подключить Trezor", "Добавить адрес вручную"),
            UiNodes.all(root, whole = true).map { it.description },
        )
        val shown = texts(root)
        assertTrue(shown.contains("Нажмите «Подключить Trezor»: откроется приложение кошелька."))
        assertTrue(shown.any { it.startsWith("Подключите Trezor к телефону и разрешите в Trezor Suite передать") })
        assertTrue(shown.contains("Вернитесь сюда: Coinfolio сам найдёт монеты на этих счетах и покажет их."))
        assertTrue(shown.any { it.startsWith("Trezor Suite передаёт первые счета Bitcoin, Litecoin и Ethereum") })
        assertFalse(shown.any { it.contains("передаёт только адрес") })

        tap(root, "Подключить Trezor")
        answers(asked()!!, TrezorSide.agreed())
        assertEquals(Wallet.TREZOR, state.wallets.single().wallet)
        assertEquals(List(5) { "1" }, state.addresses.map { it.owner })
        val names = listOf("Bitcoin", "Bitcoin Taproot", "Bitcoin Legacy SegWit", "Litecoin", "Ethereum")
        assertEquals(names, state.addresses.map { it.name })
        assertEquals(AddressKind.EVM, state.addresses.last().kind)
        assertEquals(TrezorSide.ADDRESS, state.addresses.last().address)
        assertEquals(listOf("wallet/1"), host.opened)
    }

    /** One of them was added by hand to another wallet: it stays there, and its owner is told where. */
    @Test fun anAccountFollowedAlreadyStaysWhereItIs() {
        val before = follow(TrezorSide.ADDRESS, "", Wallet.METAMASK)
        connection.open(WalletApp.TREZOR, null)
        answers(asked()!!, TrezorSide.agreed())
        assertEquals(listOf(Wallet.METAMASK, Wallet.TREZOR), state.wallets.map { it.wallet })
        val trezor = state.wallets.last().id
        assertEquals(listOf(before.owner) + List(4) { trezor }, state.addresses.map { it.owner })
        assertEquals(listOf("wallet/$trezor"), host.opened)
        assertEquals("Этот адрес уже добавлен: кошелёк «MetaMask».", said())
    }

    @Test fun theSameTrezorAgainAddsNothing() {
        connection.open(WalletApp.TREZOR, null)
        answers(asked()!!, TrezorSide.agreed())
        connection.open(WalletApp.TREZOR, null)
        answers(asked()!!, TrezorSide.agreed())
        assertEquals(1, state.wallets.size)
        assertEquals(5, state.addresses.size)
        assertEquals(listOf("wallet/1", "wallet/1"), host.opened)
        assertEquals("Этот адрес уже добавлен: кошелёк «Trezor».", said())
    }

    /** One account was removed: asked again for the same wallet, Suite brings it back, and there is nothing to say. */
    @Test fun anAccountMissingInTheWalletIsAddedToIt() {
        connection.open(WalletApp.TREZOR, null)
        answers(asked()!!, TrezorSide.agreed())
        val trezor = state.wallets.single().id
        AppContainer.of(activity).walletRepository.change { it.forget(state.addresses[1].id) }
        assertEquals(4, state.addresses.size)
        connection.open(WalletApp.TREZOR, trezor)
        answers(asked()!!, TrezorSide.agreed())
        assertEquals(List(5) { trezor }, state.addresses.map { it.owner })
        assertEquals("Bitcoin Taproot", state.addresses.last().name)
        assertNull("Nothing is said", ShadowDialog.getLatestDialog())
    }

    @Test fun moreAccountsThanCanBeFollowedAreSaid() {
        repeat(WalletBook.MAX_ADDRESSES - 3) { follow("0x" + "%040x".format(it + 1), "", Wallet.METAMASK) }
        connection.open(WalletApp.TREZOR, null)
        answers(asked()!!, TrezorSide.agreed())
        assertEquals(50, state.addresses.size)
        assertEquals("Можно следить не больше чем за 50 адресами.", said())
        assertEquals("What was added is shown", listOf("wallet/2"), host.opened)
    }

    @Test fun aRefusalAndAFailureAreSaid() {
        connection.open(WalletApp.TREZOR, null)
        answers(asked()!!, """{"success":false,"error":{"code":"Method_Cancel","message":"Canceled"}}""")
        assertEquals("Подключение отклонено в приложении Trezor. Адрес не передан.", said())
        connection.open(WalletApp.TREZOR, null)
        answers(asked()!!, "none")
        val failed = "Не удалось получить адрес от Trezor. Попробуйте ещё раз или добавьте адрес вручную."
        assertEquals(failed, said())
        assertTrue(state.addresses.isEmpty())
    }

    /** The answer is not sealed: an app that opens the same links would see which coins the accounts hold. */
    @Test fun nothingIsAskedWhileAnotherAppOpensTheLinkBack() {
        val some = ComponentName("some.app", "some.app.Page")
        val packages = shadowOf(activity.packageManager)
        packages.addActivityIfNotPresent(some)
        packages.addIntentFilterForActivity(
            some,
            IntentFilter(Intent.ACTION_VIEW).apply { addDataScheme("coinfolio") },
        )
        connection.open(WalletApp.TREZOR, null)
        assertNull(asked())
        assertNull(AppContainer.of(activity).walletConnector.pending)
        assertTrue(said(), said()!!.startsWith("Ссылки Coinfolio открывает ещё одно приложение на этом телефоне"))
        assertEquals("Trezor", UiDialogs.title(question()))

        connection.open(WalletApp.PHANTOM, null)
        assertNotNull("An answer sealed for this app is asked for still", shadowOf(activity).nextStartedActivity)
    }
}
