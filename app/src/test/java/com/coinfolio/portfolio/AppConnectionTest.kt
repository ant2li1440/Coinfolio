package com.coinfolio.portfolio

import android.app.Dialog
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Looper
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletTransport
import com.coinfolio.portfolio.data.wallets.connect.TonBridge
import com.coinfolio.portfolio.data.wallets.connect.TonConnect
import com.coinfolio.portfolio.data.wallets.connect.WalletApp
import com.coinfolio.portfolio.data.wallets.connect.WalletServers
import com.coinfolio.portfolio.data.wallets.connect.WalletSide
import java.io.IOException
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * A wallet connected through its own app: the app opened with the question or not installed, the answer that comes with
 * a link back or over the wallet's bridge, the code for a wallet on another phone; the address told is followed once,
 * as one of the wallet its owner chose, and that wallet's page opens. A refusal and a failure are said.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppConnectionTest : WalletsTestBase() {
    private val connection get() = screen.connection
    private val connector get() = AppContainer.of(activity).walletConnector

    /** The bridge answers when the test lets it, with what [streams] give in turn. */
    private val bridges = StandardTestDispatcher()
    private val streams = ArrayDeque<String>()

    @Before fun fakeServers() = AppContainer.of(activity).replaceWalletServers(
        bridges,
        WalletServers(relay = null) { url ->
            val transport = object : WalletTransport {
                override fun get(url: String) = error("not asked")
                override fun post(url: String, json: String) = "{}"
            }
            TonBridge(url, transport) {
                (streams.removeFirstOrNull() ?: throw IOException("no answer")).reader().buffered()
            }
        },
    )

    /** The bridge answers what was asked so far, and the screen hears it. */
    private fun bridgeAnswers() = repeat(ROUNDS) {
        bridges.scheduler.runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The intent of the app opened last; null when none was. */
    private fun started(): Intent? = shadowOf(activity).nextStartedActivity

    /** The wallet's app leads back with [parameters]. */
    private fun back(wallet: String, parameters: Map<String, String>) {
        val link = Uri.parse("coinfolio://wallet/$wallet").buildUpon()
        parameters.forEach { (name, value) -> link.appendQueryParameter(name, value) }
        connection.back(Intent(Intent.ACTION_VIEW, link.build()))
        connection.resumed()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun message(dialog: Dialog) = UiDialogs.message(dialog)

    @Test fun phantomIsConnectedByItsMainButton() {
        val root = connection(Wallet.PHANTOM)
        val shown = texts(root)
        assertEquals(
            listOf("Подключить Phantom", "Добавить адрес вручную"),
            UiNodes.all(root, whole = true).map { it.description },
        )
        assertTrue(shown.contains("Нажмите «Подключить Phantom»: откроется приложение кошелька."))
        assertTrue(shown.any { it.startsWith("Приложение Phantom передаёт только адрес сети Solana. Адреса других") })
        assertFalse("The steps by hand are not needed", shown.any { it.startsWith("Вернитесь сюда, нажмите") })

        tap(root, "Подключить Phantom")
        val asked = started()!!
        assertEquals(Intent.ACTION_VIEW, asked.action)
        assertEquals("app.phantom", asked.`package`)
        val link = asked.dataString!!
        assertTrue(link, link.startsWith("https://phantom.app/ul/v1/connect?"))
        assertEquals("https://ant2li1440.github.io/Coinfolio/", WalletSide.parameters(link)["app_url"])
        assertNull("Its answer comes with a link, there is nothing to wait for", connection.waiting)

        back("phantom", WalletSide.phantom(link, SOLANA))
        val address = repository.state.value.addresses.single()
        assertEquals(listOf(SOLANA, AddressKind.SOLANA), listOf(address.address, address.kind))
        assertEquals(Wallet.PHANTOM, repository.state.value.wallets.single().wallet)
        assertEquals(listOf("wallet/1"), host.opened)
        connection.resumed()
        assertEquals("The link is taken once", listOf("wallet/1"), host.opened)
    }

    /** The phone closed this app meanwhile: the link starts it, and waits until the account is open. */
    @Test fun aLinkThatStartsTheAppIsTakenOnceTheAccountIsOpen() {
        connection.open(WALLET_APP, null)
        val link = started()!!.dataString!!
        val again = WalletsScreen(activity, host) { now }.connection
        val back = Uri.parse("coinfolio://wallet/phantom").buildUpon()
        WalletSide.phantom(link, SOLANA).forEach { (name, value) -> back.appendQueryParameter(name, value) }
        again.back(Intent(Intent.ACTION_VIEW, back.build()))
        assertTrue("Not before the account is open", repository.state.value.addresses.isEmpty())
        again.resumed()
        assertEquals(SOLANA, repository.state.value.addresses.single().address)

        again.back(Intent(Intent.ACTION_MAIN))
        again.back(null)
        again.back(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/wallet/phantom?errorCode=4001")))
        again.resumed()
        assertEquals("Nothing else is an answer", listOf("wallet/1"), host.opened)
    }

    /** Several intents can come before the account is open, and the page is in front many times after it. */
    @Test fun onlyTheLinkBackIsTakenAndOnlyOnce() {
        connection.open(WALLET_APP, null)
        val back = Uri.parse("coinfolio://wallet/phantom").buildUpon()
        WalletSide.phantom(started()!!.dataString!!, SOLANA).forEach { (name, value) ->
            back.appendQueryParameter(name, value)
        }
        connection.back(Intent(Intent.ACTION_MAIN, back.build()))
        connection.resumed()
        assertTrue("No link was opened", repository.state.value.addresses.isEmpty())

        connection.back(Intent(Intent.ACTION_VIEW, back.build()))
        connection.back(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/sign-in")))
        connection.resumed()
        assertEquals("Another link does not take its place", SOLANA, repository.state.value.addresses.single().address)

        connection.open(WALLET_APP, repository.state.value.wallets.single().id)
        connection.resumed()
        assertNotNull("The link of the last time is no answer to a new question", connector.pending)
        assertNull("Nothing is said", ShadowDialog.getLatestDialog())
    }

    @Test fun aRefusalAndAFailureAreSaid() {
        connection.open(WALLET_APP, null)
        back("phantom", mapOf("errorCode" to "4001"))
        val refused = question()
        assertEquals("Phantom", UiDialogs.title(refused))
        assertEquals("Подключение отклонено в приложении Phantom. Адрес не передан.", message(refused))
        press(UiDialogs.positive(refused))

        connection.open(WALLET_APP, null)
        back("phantom", mapOf("errorCode" to "-32603"))
        val failed = "Не удалось получить адрес от Phantom. Попробуйте ещё раз или добавьте адрес вручную."
        assertEquals(failed, message(question()))

        connection.open(WALLET_APP, null)
        back("phantom", WalletSide.phantom(started(3), "not an address"))
        assertEquals(failed, message(question()))
        assertTrue(repository.state.value.addresses.isEmpty())
        assertTrue(host.opened.isEmpty())
    }

    /** The link of the app opened as the [nth]. */
    private fun started(nth: Int): String = (1..nth).map { started()!! }.last().dataString!!

    /** The same address told twice makes no second wallet. */
    @Test fun anAddressConnectedAlreadyOpensItsWallet() {
        follow(SOLANA, "", Wallet.PHANTOM)
        tap(connection(Wallet.PHANTOM), "Подключить Phantom")
        val whose = question()
        assertEquals("Куда добавить адрес?", UiDialogs.title(whose))
        assertEquals(listOf("Phantom", "Новый кошелёк"), UiDialogs.items(whose))
        assertNull("Nothing is asked before that is known", started())
        choose(whose, 1)
        back("phantom", WalletSide.phantom(started()!!.dataString!!, SOLANA))
        assertEquals(1, repository.state.value.wallets.size)
        assertEquals(listOf("wallet/1"), host.opened)
        assertEquals("Этот адрес уже добавлен: кошелёк «Phantom».", message(question()))
    }

    /** One more address of a connected wallet, through its app or by hand, from the wallet's own page. */
    @Test fun anAddressMoreIsAddedToTheWalletThroughItsApp() {
        follow(SOLANA, "", Wallet.PHANTOM)
        tap(page(), "Добавить адрес")
        val how = question()
        assertEquals("Как добавить адрес?", UiDialogs.title(how))
        assertEquals(listOf("Через приложение Phantom", "Добавить адрес вручную"), UiDialogs.items(how))
        choose(how, 0)
        back("phantom", WalletSide.phantom(started()!!.dataString!!, SOLANA_TOO))
        assertEquals(listOf("1", "1"), repository.state.value.addresses.map { it.owner })

        tap(page(), "Добавить адрес")
        choose(question(), 1)
        assertEquals("Добавить адрес Phantom", UiDialogs.title(question()))
        assertNull(started())
    }

    /** Disconnected while its app was open, the wallet comes back as a new one. */
    @Test fun anAddressForAWalletConnectedNoMoreIsOfANewOne() {
        val gone = follow(SOLANA, "", Wallet.PHANTOM)
        connection.open(WALLET_APP, gone.owner)
        repository.change { it.disconnect(gone.owner) }
        back("phantom", WalletSide.phantom(started()!!.dataString!!, SOLANA_TOO))
        val wallet = repository.state.value.wallets.single()
        assertEquals("Of the same kind", Wallet.PHANTOM, wallet.wallet)
        assertEquals(wallet.id, repository.state.value.addresses.single().owner)
        assertEquals(listOf("wallet/${wallet.id}"), host.opened)
    }

    @Test fun anAppThatIsNotOnThePhoneIsOfferedToInstall() {
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true)
        connection.open(WALLET_APP, null)
        val missing = question()
        assertEquals("Нет приложения Phantom", UiDialogs.title(missing))
        val said = "На этом телефоне нет приложения Phantom. Установите его или добавьте адрес вручную."
        assertEquals(said, message(missing))
        assertNull("Nothing is waited for", connector.pending)
        opens("market")
        opens("https")
        press(UiDialogs.positive(missing))
        assertEquals("market://details?id=app.phantom", started()?.dataString)
        assertNull("Not in a browser as well", started())

        connection.open(WalletApp.TONKEEPER, null)
        assertTrue(message(question())!!.endsWith("Если кошелёк на другом телефоне, покажите ему QR-код."))
        assertNull(connection.waiting)
    }

    /** Without the store's app its page opens in a browser; an app that takes no such link is opened by the link. */
    @Test fun withoutTheStoresAppABrowserOpens() {
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true)
        opens("https")
        connection.open(WALLET_APP, null)
        press(UiDialogs.positive(question()))
        assertEquals("https://play.google.com/store/apps/details?id=app.phantom", started()?.dataString)

        shadowOf(activity.packageManager).installPackage(PackageInfo().apply { packageName = "app.phantom" })
        connection.open(WALLET_APP, null)
        val opened = started()!!
        assertNull(opened.`package`)
        assertTrue(opened.dataString!!.startsWith("https://phantom.app/ul/v1/connect?"))
        assertNotNull(connector.pending)
    }

    /** Some app of the phone opens links of [scheme]. */
    private fun opens(scheme: String) {
        val some = ComponentName("some.app", "some.app.Page")
        val packages = shadowOf(activity.packageManager)
        packages.addActivityIfNotPresent(some)
        packages.addIntentFilterForActivity(
            some,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme(scheme)
            },
        )
    }

    @Test fun aTonWalletIsWaitedForAtItsBridge() {
        val root = connection(Wallet.TONKEEPER)
        assertEquals(
            listOf("Подключить Tonkeeper", "Показать QR-код", "Добавить адрес вручную"),
            UiNodes.all(root, whole = true).map { it.description },
        )
        val waiting = "Ждём ответа Tonkeeper…"
        assertFalse(texts(root).contains(waiting))
        tap(root, "Подключить Tonkeeper")
        val asked = started()!!
        assertEquals("com.ton_keeper", asked.`package`)
        assertTrue(texts(connection(Wallet.TONKEEPER)).contains(waiting))
        assertFalse("Another wallet is not waited for", texts(connection(Wallet.OKX)).any { it.startsWith("Ждём") })
        streams += WalletSide.ton(asked.dataString!!, TON)
        val drawn = redraws
        bridgeAnswers()

        val address = repository.state.value.addresses.single()
        assertEquals(listOf(TON_SHOWN, AddressKind.TON), listOf(address.address, address.kind))
        assertEquals(listOf("wallet/1"), host.opened)
        assertNull(connection.waiting)
        assertTrue("The page is drawn without the line", redraws > drawn)
        assertFalse(texts(connection(Wallet.TONKEEPER)).contains(waiting))
    }

    /** The bridge could not be heard while this app was behind the wallet's: it is listened to again in front. */
    @Test fun inFrontAgainTheBridgeIsListenedToAtOnce() {
        connection.open(TON_APP, null)
        val asked = started()!!.dataString!!
        bridgeAnswers()
        assertTrue(repository.state.value.addresses.isEmpty())
        streams += WalletSide.tonRefusal(asked)
        back("tonkeeper", emptyMap())
        bridgeAnswers()
        assertEquals("Подключение отклонено в приложении Tonkeeper. Адрес не передан.", message(question()))
        assertNull(connector.pending)
    }

    /** Wallets that keep most of what they hold elsewhere are connected by hand first. */
    @Test fun aWalletWhoseAppTellsLittleOffersTheAddressByHandFirst() {
        val root = connection(Wallet.SAFEPAL)
        assertEquals(
            listOf("Добавить адрес вручную", "Подключить адрес TON", "Показать QR-код"),
            UiNodes.all(root, whole = true).map { it.description },
        )
        assertTrue(texts(root).contains("Откройте приложение SafePal и выберите нужный счёт."))
        assertTrue(texts(root).any { it.startsWith("Приложение SafePal передаёт только адрес сети TON.") })
        val ledger = connection(Wallet.LEDGER)
        assertEquals(listOf("Добавить адрес вручную"), UiNodes.all(ledger, whole = true).map { it.description })
        assertFalse(texts(ledger).any { it.contains("передаёт только") })
    }

    @Test fun aWalletOnAnotherPhoneIsShownACode() {
        tap(connection(Wallet.TONKEEPER), "Показать QR-код")
        val dialog = question()
        assertEquals("Подключить Tonkeeper", UiDialogs.title(dialog))
        assertFalse("Only a code of WalletConnect is a link to paste", texts(dialog).contains("Скопировать ссылку"))
        assertTrue(texts(dialog).contains("Откройте Tonkeeper на другом телефоне и отсканируйте этот код."))
        val said = UiNodes.descriptions(dialog.window!!.decorView)
        assertTrue(said.toString(), said.contains("QR-код для Tonkeeper"))
        assertNull("Nothing opens on this phone", started())
        val pending = connector.pending!!
        val id = TonConnect(pending.keys).box
        streams += WalletSide.ton("https://any.test/?id=$id", TON)
        bridgeAnswers()
        assertFalse("The code is closed", dialog.isShowing)
        assertEquals(listOf("wallet/1"), host.opened)
        assertEquals(TON_SHOWN, repository.state.value.addresses.single().address)
    }

    @Test fun aCodeClosedIsWaitedForNoMore() {
        connection.showCode(TON_APP, null)
        val dialog = question()
        assertNotNull(connection.waiting)
        press(UiDialogs.negative(dialog))
        assertFalse(dialog.isShowing)
        assertNull(connector.pending)
        assertNull(connection.waiting)
        connection.resumed()
        assertNull(connection.waiting)
    }

    @Test fun anotherAccountIsToldNothing() {
        connection.open(TON_APP, null)
        streams += WalletSide.ton(started()!!.dataString!!, TON)
        session.next()
        bridgeAnswers()
        assertTrue(repository.state.value.addresses.isEmpty())
        assertNull(connection.waiting)
    }

    @Test fun inEnglishAllOfItIsInEnglish() {
        AppLanguage.use(true)
        for (wallet in listOf(Wallet.PHANTOM, Wallet.TONKEEPER, Wallet.OKX)) {
            val root = connection(wallet)
            for (text in texts(root) + UiNodes.all(root, whole = true).map { it.description }) {
                assertTrue(text, text.none { it in 'а'..'я' })
            }
        }
    }

    private companion object {
        val WALLET_APP = WalletApp.PHANTOM
        val TON_APP = WalletApp.TONKEEPER
        const val SOLANA_TOO = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"
        const val TON = "0:83dfd552e63729b472fcbcc8c45ebcc6691702558b68ec7527e1ba403a0f31a8"
        const val TON_SHOWN = "UQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqEBI"
    }
}
