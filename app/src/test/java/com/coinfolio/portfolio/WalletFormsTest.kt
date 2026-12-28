package com.coinfolio.portfolio

import android.os.Looper
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.renameWallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Connecting a wallet and what is done with it: the page that connects one, the form that follows an address, what it
 * refuses, and the forms and questions that rename, move, forget an address and rename and disconnect a wallet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletFormsTest : WalletsTestBase() {
    /** The page that connects a wallet: its sign and name, the way to connect it, the steps, what is never asked. */
    @Test fun thePageThatConnectsAWalletSaysHowAndWhatIsNeverAsked() {
        val root = connection(Wallet.METAMASK)
        val shown = texts(root)
        assertEquals(listOf("MetaMask", "ТОЛЬКО ЧТЕНИЕ", "Добавить адрес вручную", "ЧТО СДЕЛАТЬ"), shown.take(4))
        val steps = shown.subList(shown.indexOf("ЧТО СДЕЛАТЬ") + 1, shown.indexOf("БЕЗОПАСНОСТЬ"))
        assertEquals(listOf("1", "2", "3"), steps.filterIndexed { index, _ -> index % 2 == 0 })
        assertEquals("Откройте приложение MetaMask и выберите нужный счёт.", steps[1])
        val safety = shown.drop(shown.indexOf("БЕЗОПАСНОСТЬ") + 1)
        assertTrue(safety[0].startsWith("Coinfolio никогда не просит секретную фразу и приватные ключи"))
        assertTrue(safety[1].startsWith("Подключаются только добавленные адреса, а не весь кошелёк"))
        assertFalse("None is connected", shown.contains("ПОДКЛЮЧЕНЫ"))

        val hardware = texts(connection(Wallet.LEDGER))
        assertTrue("The account's key is told of", hardware.any { it.contains("ключ счёта — xpub, ypub или zpub") })
        assertTrue(texts(connection()).contains("Откройте приложение своего кошелька и выберите нужный счёт."))
    }

    /** The button of the page that connects a wallet follows an address as a new wallet's, and opens its page. */
    @Test fun anAddressFollowedByHandConnectsAWalletAndOpensItsPage() {
        val form = followForm(Wallet.LEDGER)
        assertEquals("Добавить адрес Ledger", UiDialogs.title(form))
        val fields = UiFields.all(form.window!!.decorView)
        fields[0].type("  $GENESIS ")
        fields[1].type("Cold")
        press(UiDialogs.positive(form))

        assertFalse(form.isShowing)
        assertEquals(listOf(ConnectedWallet("1", Wallet.LEDGER)), repository.state.value.wallets)
        assertEquals(listOf("Cold"), repository.state.value.addresses.map { it.name })
        assertEquals(listOf("wallet/1"), host.opened)
        shown()
        answer()
        assertEquals("Its page reads it", listOf(GENESIS), read)
        assertTrue(shown().containsAll(listOf("Ledger", "Cold", Formats.money(0.5 * BTC_USD))))
    }

    /** With a wallet of the kind connected, the address is added to it or to another one, as its owner says. */
    @Test fun anAddressOfAKindConnectedAlreadyIsAddedWhereItsOwnerSays() {
        follow(GENESIS, "", Wallet.LEDGER)
        repository.change { it.renameWallet("1", "Сейф") }
        assertTrue(texts(connection(Wallet.LEDGER)).containsAll(listOf("ПОДКЛЮЧЕНЫ", "Сейф")))
        val ask = followForm(Wallet.LEDGER)
        assertEquals("Куда добавить адрес?", UiDialogs.title(ask))
        assertEquals(listOf("Сейф", "Новый кошелёк"), UiDialogs.items(ask))
        assertTrue(UiDialogs.choose(ask, 0))
        val same = question()
        UiFields.all(same.window!!.decorView)[0].type(SOLANA)
        press(UiDialogs.positive(same))
        assertEquals(listOf("1", "1"), repository.state.value.addresses.map { it.owner })

        assertTrue(UiDialogs.choose(followForm(Wallet.LEDGER), 1))
        val other = question()
        UiFields.all(other.window!!.decorView)[0].type(EVM)
        press(UiDialogs.positive(other))
        assertEquals(listOf("1", "1", "2"), repository.state.value.addresses.map { it.owner })
        val titles = screen.homeRows().map { it.line.title }
        assertEquals("Two without a name are told apart", listOf("Сейф", "Ledger 2"), titles)
        assertEquals("Ledger 2", screen.pages.title("2"))
        assertNull(screen.pages.title("3"))
        assertNull(screen.page("3"))
    }

    /** «Добавить адрес» on a wallet's page adds one to that wallet. */
    @Test fun aWalletsOwnButtonAddsAnAddressToIt() {
        follow(GENESIS, "", Wallet.LEDGER)
        follow(EVM, "", Wallet.METAMASK)
        tap(page("2"), "Добавить адрес")
        val form = question()
        assertEquals("Добавить адрес MetaMask", UiDialogs.title(form))
        UiFields.all(form.window!!.decorView)[0].type(SOLANA)
        press(UiDialogs.positive(form))
        assertEquals(listOf("1", "2", "2"), repository.state.value.addresses.map { it.owner })
        assertEquals(listOf("wallet/2"), host.opened)
    }

    /**
     * «Перенести в другой кошелёк» asks which wallet the address is of: another connected one, or a new one of a kind.
     * That wallet's page is opened. Its name and what it showed stay.
     */
    @Test fun anAddressIsMovedToAnotherWallet() {
        follow(EVM, "Hot", Wallet.METAMASK)
        follow(GENESIS, "Cold", Wallet.LEDGER)
        shown()
        answer()
        tap(page(), "Перенести «Hot» в другой кошелёк")
        val ask = question()
        assertEquals("Какой это кошелёк?", UiDialogs.title(ask))
        val titles = UiDialogs.items(ask)
        assertEquals(listOf("Ledger", "Новый: Ledger", "Новый: Trezor"), titles.take(3))
        assertEquals(1 + Wallet.entries.size, titles.size)
        press(UiDialogs.negative(ask))
        assertEquals("Nothing on «Отмена»", listOf("1", "2"), repository.state.value.addresses.map { it.owner })

        tap(page(), "Перенести «Hot» в другой кошелёк")
        assertTrue(UiDialogs.choose(question(), titles.indexOf("Новый: Trezor")))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("MetaMask has none left", listOf(Wallet.LEDGER, Wallet.TREZOR), wallets())
        assertEquals(listOf("wallet/3"), host.opened)
        assertTrue("What it showed stays", shown("3").containsAll(listOf("Hot", Formats.money(1.75 * ETH_USD))))

        tap(page("3"), "Перенести «Hot» в другой кошелёк")
        assertTrue(UiDialogs.choose(question(), 0))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("2", "2"), repository.state.value.addresses.map { it.owner })
        assertEquals("Not read again for it", 2, read.size)
    }

    @Test fun anAddressOfAnAccountClosedIsNotMoved() {
        follow(EVM, "Hot")
        tap(page(), "Перенести «Hot» в другой кошелёк")
        val ask = question()
        session.next()
        assertTrue(UiDialogs.choose(ask, 0))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(Wallet.OTHER), wallets())
        assertEquals(emptyList<String>(), host.opened)
    }

    @Test fun aWalletIsRenamedAndDisconnectedOnlyOnYes() {
        follow(GENESIS, "Cold", Wallet.LEDGER)
        follow(EVM, "Deep", Wallet.LEDGER)
        follow(SOLANA, "Hot", Wallet.PHANTOM)
        tap(page(), "Переименовать «Ledger»")
        val rename = question()
        assertEquals("Название кошелька", UiDialogs.title(rename))
        assertEquals("Ledger", DialogForms.texts(rename).first())
        UiFields.all(rename.window!!.decorView)[0].type("Сейф")
        press(UiDialogs.positive(rename))
        assertEquals("Сейф", screen.pages.title("1"))
        assertTrue("Its kind is still told", shown().contains("Ledger"))

        tap(page(), "Отключить Сейф")
        val ask = question()
        assertEquals("Отключить Сейф?", UiDialogs.title(ask))
        assertTrue(texts(ask).toString(), texts(ask).any { it.startsWith("2 адреса кошелька и их последние балансы") })
        press(UiDialogs.negative(ask))
        assertEquals(3, repository.state.value.addresses.size)
        assertEquals(emptyList<String>(), host.opened)

        tap(page(), "Отключить Сейф")
        press(UiDialogs.positive(question()))
        assertEquals(listOf(Wallet.PHANTOM), wallets())
        assertEquals(listOf("Hot"), repository.state.value.addresses.map { it.name })
        assertEquals("Its page is left", listOf("back"), host.opened)
    }

    /** A question or a form left open while another account opened changes nothing of the wallets. */
    @Test fun aQuestionLeftOpenWhileAnotherAccountOpenedChangesNothing() {
        follow(GENESIS, "Cold", Wallet.LEDGER)
        follow(EVM, "Hot", Wallet.LEDGER)
        val kept = repository.state.value
        val buttons = mapOf(
            "Отключить Ledger" to null,
            "Не следить за «Cold»" to null,
            "Переименовать «Ledger»" to "Сейф",
            "Переименовать «Cold»" to "Сейф",
        )
        for ((button, typed) in buttons) {
            tap(page(), button)
            val open = question()
            typed?.let { UiFields.all(open.window!!.decorView)[0].type(it) }
            session.next()
            press(UiDialogs.positive(open))
            assertFalse(button, open.isShowing)
            val now = repository.state.value
            assertEquals(button, kept.wallets to kept.addresses, now.wallets to now.addresses)
        }
        assertEquals("Its page is not left", emptyList<String>(), host.opened)
    }

    private fun wallets(): List<Wallet> = repository.state.value.wallets.map { it.wallet }

    @Test fun recoveryWordsAreRefusedAndWipedFromTheField() {
        val form = followForm()
        assertEquals("Добавить адрес", UiDialogs.title(form))
        UiFields.all(form.window!!.decorView)[0].type(WORDS)
        press(UiDialogs.positive(form))
        assertTrue("The form stays open", form.isShowing)
        assertTrue(texts(form).any { it.startsWith("Это секретная фраза, а не адрес") })
        assertEquals("", UiFields.all(form.window!!.decorView)[0].text)
        assertEquals(emptyList<FollowedAddress>(), repository.state.value.addresses)
    }

    /** The key of a whole account shows only its ends, and how many of its addresses were ever paid to. */
    @Test fun anAccountIsShownByTheEndsOfItsKeyAndTheNumberOfItsAddresses() {
        follow(ACCOUNT, wallet = Wallet.TREZOR)
        accountAddresses = listOf("bc1qannfxke2tfd4l7vhepehpvt05y83v3qsf6nfkk", GENESIS)
        val before = shown()
        assertTrue(before.toString(), before.containsAll(listOf("zpub6r…GagT", "BITCOIN · СЧЁТ", "zpub6rsz…GagT")))
        answer()
        val after = shown()
        assertTrue(after.toString(), after.contains("BITCOIN · СЧЁТ, 2 АДРЕСА"))
        assertTrue(after.toString(), (before + after).none { ACCOUNT in it })

        tap(page(), "Переименовать «zpub6r…GagT»")
        assertEquals("zpub6rsz…GagT", DialogForms.texts(question()).first())
    }

    /** A text that is an address on Sui, Aptos or Starknet, or a private key, is followed only as its owner says. */
    @Test fun anAddressThatMayBeAKeyIsFollowedOnTheNetworkChosen() {
        val form = followForm()
        UiFields.all(form.window!!.decorView)[0].type(LONG_HEX)
        press(UiDialogs.positive(form))
        val network = question()
        assertEquals("Какой сети этот адрес?", UiDialogs.title(network))
        assertTrue(DialogForms.texts(network).toString(), DialogForms.texts(network).first().contains("приватный ключ"))
        assertEquals(listOf("Sui", "Aptos", "Starknet"), DialogForms.texts(network).drop(1))
        assertEquals(emptyList<FollowedAddress>(), repository.state.value.addresses)

        assertTrue(UiNodes.find(network.window!!.decorView, "Aptos")!!.click())
        question()
        assertFalse(network.isShowing)
        assertFalse(form.isShowing)
        val followed = repository.state.value.addresses.single()
        assertEquals(AddressKind.APTOS to LONG_HEX, followed.kind to followed.address)
    }

    /** It may have been a key: when no network is chosen the field is wiped, as after a private key. */
    @Test fun anAddressOfNoNetworkChosenIsWiped() {
        val form = followForm()
        UiFields.all(form.window!!.decorView)[0].type(LONG_HEX)
        press(UiDialogs.positive(form))
        val network = question()
        press(UiDialogs.negative(network))
        assertFalse(network.isShowing)
        assertTrue("The form stays open", form.isShowing)
        assertEquals("", UiFields.all(form.window!!.decorView)[0].text)
        assertEquals(emptyList<FollowedAddress>(), repository.state.value.addresses)
    }

    @Test fun aFormLeftOpenWhileAnotherAccountOpenedFollowsNothing() {
        val form = followForm()
        UiFields.all(form.window!!.decorView)[0].type(GENESIS)
        session.next()
        press(UiDialogs.positive(form))
        assertFalse(form.isShowing)
        assertEquals(emptyList<FollowedAddress>(), repository.state.value.addresses)
    }

    @Test fun aTwentyFirstAddressIsSaidToBeOneTooMany() {
        repeat(WalletBook.MAX_ADDRESSES) { follow("0x" + "%040x".format(it + 1)) }
        val form = followForm(Wallet.TREZOR)
        UiFields.all(form.window!!.decorView)[0].type(GENESIS)
        press(UiDialogs.positive(form))
        assertTrue(form.isShowing)
        assertTrue(texts(form).toString(), texts(form).contains("Можно следить не больше чем за 20 адресами."))
        assertEquals(WalletBook.MAX_ADDRESSES, repository.state.value.addresses.size)
    }

    @Test fun aNameTooLongIsSaidAndTheOldOneKept() {
        follow(EVM, "Ledger")
        tap(page(), "Переименовать «Ledger»")
        val rename = question()
        UiFields.all(rename.window!!.decorView)[0].type("x".repeat(WalletBook.MAX_NAME + 1))
        press(UiDialogs.positive(rename))
        assertTrue(rename.isShowing)
        assertTrue(texts(rename).contains("Название — не длиннее 40 знаков."))
        assertEquals(listOf("Ledger"), repository.state.value.addresses.map { it.name })
    }

    @Test fun anAddressFollowedAlreadyIsSaidSoWithItsWallet() {
        follow(GENESIS, "", Wallet.TREZOR)
        val form = followForm()
        UiFields.all(form.window!!.decorView)[0].type(GENESIS)
        press(UiDialogs.positive(form))
        assertTrue(form.isShowing)
        assertTrue(texts(form).toString(), texts(form).contains("Этот адрес уже добавлен: кошелёк «Trezor»."))
        assertEquals(1, repository.state.value.addresses.size)
    }

    @Test fun anAddressIsRenamedAndForgottenOnlyOnYes() {
        follow(EVM, "Ledger")
        follow(GENESIS, "Cold")
        tap(page(), "Переименовать «Ledger»")
        val rename = question()
        assertEquals("Название адреса", UiDialogs.title(rename))
        UiFields.all(rename.window!!.decorView)[0].type("Trezor")
        press(UiDialogs.positive(rename))
        assertEquals(listOf("Trezor", "Cold"), repository.state.value.addresses.map { it.name })

        tap(page(), "Не следить за «Trezor»")
        val ask = question()
        assertEquals("Не следить за «Trezor»?", UiDialogs.title(ask))
        press(UiDialogs.negative(ask))
        assertEquals(2, repository.state.value.addresses.size)

        tap(page(), "Не следить за «Trezor»")
        press(UiDialogs.positive(question()))
        assertEquals(listOf("Cold"), repository.state.value.addresses.map { it.name })
        assertEquals("The wallet has another address: its page stays", emptyList<String>(), host.opened)

        tap(page(), "Не следить за «Cold»")
        press(UiDialogs.positive(question()))
        assertEquals("The last address takes the wallet with it", emptyList<Wallet>(), wallets())
        assertEquals(listOf("back"), host.opened)
    }

    private companion object {
        const val LONG_HEX = "0x2f7fe60029c6cea307f1b1ef07a42b6a41055b46c95379d5636143f7451b584e"
        const val ACCOUNT = "zpub6rszzdAK6RuafeRwyN8z1cgWcXCuKbLmjjfnrW4fWKtcoXQ8787214pNJjnBG5UATyghuNzjn6L" +
            "fp5k5xymrLFJnCy46bMYJPyZsbpFGagT"
        const val WORDS = "abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon about"
    }
}
