package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.math.BigDecimal
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The addresses followed on this phone: only what [WalletAddresses] takes for a public address is ever written, and
 * the book comes back from its text as it was written. The addresses are those of [WalletAddressesTest].
 */
class WalletBookTest {
    /** A store kept in memory, counting its writes. */
    private class Memory(var text: String? = null) : WalletBook.Store {
        var writes = 0

        override fun read(): String? = text

        override fun write(text: String) {
            this.text = text
            writes++
        }
    }

    private fun followed(id: String, name: String, address: String, kind: AddressKind) =
        WalletBook.Follow.Followed(FollowedAddress(id, name, address, kind, id))

    /** Follows [typed] as the only address of a new wallet of no kind, whose id is then the address's own. */
    private fun WalletBook.follow(typed: String, name: String) =
        follow(typed, name, WalletChoice.New(Wallet.OTHER))

    private fun holding(ticker: String, priceId: String, decimals: Int, amount: String, contract: String? = null) =
        Holding(Coin(ticker, priceId, decimals), BigDecimal(amount), contract)

    @Test fun anAddressIsFollowedAsItsCheckWritesItUnderATrimmedName() {
        val book = WalletBook(Memory())

        val results = listOf(
            book.follow(" $EVM_LOWER \n", "  Ledger  "),
            book.follow(SEGWIT_UPPER, ""),
            book.follow(SOLANA, "Phantom"),
        )

        assertEquals(
            listOf(
                followed("1", "Ledger", EVM, AddressKind.EVM),
                followed("2", "", SEGWIT, AddressKind.BITCOIN),
                followed("3", "Phantom", SOLANA, AddressKind.SOLANA),
            ),
            results,
        )
        assertEquals(results.map { (it as WalletBook.Follow.Followed).address }, book.addresses)
    }

    /** Recovery words, a private key, an xpub, nothing: refused before anything is written. */
    @Test fun whatIsNotAPublicAddressIsNeverWritten() {
        val store = Memory()
        val book = WalletBook(store)

        val results = listOf(
            book.follow((List(11) { "abandon" } + "about").joinToString(" "), "Seed"),
            book.follow(PRIVATE_KEY, "Key"),
            book.follow(DOGECOIN_ACCOUNT, ""),
            book.follow("  ", ""),
            book.follow("vitalik.eth", ""),
        )

        assertEquals(
            listOf(Refusal.SECRET_WORDS, Refusal.PRIVATE_KEY, Refusal.EXTENDED_KEY, Refusal.EMPTY, Refusal.UNKNOWN)
                .map { WalletBook.Follow.NotAnAddress(it) },
            results,
        )
        assertEquals(0, store.writes)
        assertNull(store.text)
        assertEquals(emptyList<FollowedAddress>(), book.addresses)
    }

    /** The same address typed in another letter case is the same address. */
    @Test fun anAddressIsNotFollowedTwice() {
        val store = Memory()
        val book = WalletBook(store)
        val evm = (book.follow(EVM_LOWER, "One") as WalletBook.Follow.Followed).address
        val segwit = (book.follow(SEGWIT_UPPER, "Two") as WalletBook.Follow.Followed).address

        assertEquals(
            listOf(
                WalletBook.Follow.AlreadyFollowed(evm),
                WalletBook.Follow.AlreadyFollowed(evm),
                WalletBook.Follow.AlreadyFollowed(segwit),
            ),
            listOf(book.follow(EVM_UPPER, "Again"), book.follow(EVM, ""), book.follow(SEGWIT, "Again")),
        )
        assertEquals(listOf(evm, segwit), book.addresses)
        assertEquals(2, store.writes)
    }

    /** An account's key written otherwise is the same account, and its addresses are counted with it. */
    @Test fun anAccountAndItsAddressesAreNotFollowedTwice() {
        val book = WalletBook(Memory())
        val account = (book.follow(XPUB, "Trezor") as WalletBook.Follow.Followed).address
        assertTrue(account.isAccount)
        val used = "1JAd7XCBzGudGpJQSDSfpmJhiygtLQWaGL"
        val read = NetworkReading.Read(
            Network.BITCOIN,
            listOf(holding("BTC", "bitcoin", BTC_DECIMALS, "0.5")),
            used = listOf(used, SEGWIT),
        )
        book.keep(account, AddressReading(AT, listOf(read)))
        val already = WalletBook.Follow.AlreadyFollowed(account)
        assertEquals(List(3) { already }, listOf("wpkh($XPUB)", used, SEGWIT_UPPER).map { book.follow(it, "") })

        // Its explorer failed since: the addresses known before are still its own.
        book.keep(account, AddressReading(AT + MINUTE, listOf(NetworkReading.Failed(Network.BITCOIN, "HTTP 429"))))
        assertEquals(already, book.follow(used, ""))
        assertTrue(book.follow("16hgR6bjr99X6NhrsWuDR6NLpCLEacUNk", "") is WalletBook.Follow.Followed)
    }

    @Test fun aNameIsAtMostFortyCharacters() {
        val store = Memory()
        val book = WalletBook(store)
        val forty = "n".repeat(NAME_LIMIT)

        assertEquals(WalletBook.Follow.NameTooLong, book.follow(EVM, forty + "n"))
        assertEquals(0, store.writes)
        assertEquals(followed("1", forty, EVM, AddressKind.EVM), book.follow(EVM, " $forty "))
        assertFalse(book.rename("1", forty + "n"))
        assertFalse(book.rename("2", "Other"))
        assertEquals(listOf(forty), book.addresses.map { it.name })
        assertEquals(1, store.writes)
        assertTrue(book.rename("1", "  Cold  "))
        assertTrue(book.rename("1", forty))
        assertTrue(book.rename("1", " "))
        assertEquals(listOf(FollowedAddress("1", "", EVM, AddressKind.EVM, "1")), book.addresses)
    }

    @Test fun atMostFiftyAddressesAreFollowed() {
        val book = WalletBook(Memory())
        val fifty = (1..ADDRESS_LIMIT).map { book.follow(evm(it), "") }

        assertTrue(fifty.all { it is WalletBook.Follow.Followed })
        assertEquals(WalletBook.Follow.TooMany, book.follow(SOLANA, ""))
        book.forget("5")
        assertEquals(followed("51", "", SOLANA, AddressKind.SOLANA), book.follow(SOLANA, ""))
        assertEquals(WalletBook.Follow.TooMany, book.follow(SEGWIT, ""))
        assertEquals(ADDRESS_LIMIT, book.addresses.size)
    }

    /**
     * A reading is kept for the address it was read for. Forgotten with it, it is not given to another address
     * followed later under the same id, even when the reading of the old one arrives after.
     */
    @Test fun aReadingIsKeptOnlyForTheAddressItWasReadFor() {
        val store = Memory()
        val book = WalletBook(store)
        book.follow(EVM, "")
        val old = (book.follow(SOLANA, "") as WalletBook.Follow.Followed).address
        val first = AddressReading(AT, listOf(NetworkReading.Failed(Network.SOLANA, "Too many requests")))

        book.keep(old, first)
        assertEquals(first, book.reading("2"))
        assertNull(book.reading("1"))
        book.forget("2")
        assertNull(book.reading("2"))
        val newer = (book.follow(SEGWIT, "") as WalletBook.Follow.Followed).address
        assertEquals("2", newer.id)
        val writes = store.writes
        book.keep(old, first)
        assertNull(book.reading("2"))
        assertEquals(writes, store.writes)
        val second = AddressReading(AT + 1, listOf(NetworkReading.Read(Network.BITCOIN, emptyList())))
        book.keep(newer.copy(name = "Renamed since"), second)
        assertEquals(second, book.reading("2"))
    }

    /** Of an address of the Ethereum kind, of one on Solana and of an account: all that a reading may tell. */
    private fun readings(): List<AddressReading> {
        val evmReading = AddressReading(
            AT,
            listOf(
                NetworkReading.Read(
                    Network.ETHEREUM,
                    listOf(
                        holding("ETH", "ethereum", ETH_DECIMALS, LARGEST_ETH),
                        holding("USDC", "usd-coin", USDC_DECIMALS, "0.000000", USDC),
                        holding("USDC", "", ETH_DECIMALS, "7.000000000000000000", NAMESAKE),
                    ),
                ),
                NetworkReading.Failed(
                    Network.ARBITRUM,
                    "HTTP 503",
                    LastRead(AT - MINUTE, listOf(holding("ETH", "ethereum", ETH_DECIMALS, "0.250000000000000000"))),
                ),
                NetworkReading.Failed(Network.BASE, "The node refused a call: \"quoted\"\nand a line"),
                NetworkReading.Read(Network.BSC, listOf(holding("BNB", "binancecoin", ETH_DECIMALS, "0E-18"))),
            ),
        )
        val solanaReading = AddressReading(
            AT,
            listOf(
                NetworkReading.Read(
                    Network.SOLANA,
                    listOf(holding("SOL", "solana", SOL_DECIMALS, "0.000000000")),
                    stakes = StakeReading(
                        listOf(
                            StakedPart(BigDecimal("1.500000000"), EarnKind.STAKING, "validator"),
                            StakedPart(BigDecimal("0E-9"), EarnKind.ENDING, null, AT, BigDecimal("0.10")),
                        ),
                        over = true,
                        failure = "HTTP 429",
                        at = AT - MINUTE,
                    ),
                ),
            ),
        )
        val bitcoin = listOf(holding("BTC", "bitcoin", BTC_DECIMALS, "0.5"))
        val staked = StakeReading(listOf(StakedPart(BigDecimal("0.1"), EarnKind.RETURNED)), over = false)
        val accountReading = AddressReading(
            AT,
            listOf(
                NetworkReading.Read(Network.BITCOIN, bitcoin, used = listOf(SEGWIT)),
                NetworkReading.Failed(
                    Network.LITECOIN, "HTTP 429", LastRead(AT, bitcoin, listOf(SEGWIT, SOLANA), staked),
                ),
            ),
        )
        return listOf(evmReading, solanaReading, accountReading)
    }

    /** Amounts come back to the last digit and with their decimals, as the node gave them. */
    @Test fun theBookComesBackFromItsText() {
        val store = Memory()
        val book = WalletBook(store)
        val account = (book.follow(XPUB, "", WalletChoice.New(Wallet.TREZOR)) as WalletBook.Follow.Followed).address
        val evm = (book.follow(EVM, "Ledger", WalletChoice.New(Wallet.LEDGER)) as WalletBook.Follow.Followed).address
        val solana = (book.follow(SOLANA, "", WalletChoice.New(Wallet.PHANTOM)) as WalletBook.Follow.Followed).address
        book.follow(SEGWIT, "Never read")
        assertTrue(book.renameWallet("2", " Cold "))
        val (evmReading, solanaReading, accountReading) = readings()
        book.keep(evm, evmReading)
        book.keep(solana, solanaReading)
        book.keep(account, accountReading)

        val again = WalletBook(Memory(store.text))

        assertEquals(book.addresses, again.addresses)
        val wallets = listOf(
            ConnectedWallet("1", Wallet.TREZOR),
            ConnectedWallet("2", Wallet.LEDGER, "Cold"),
            ConnectedWallet("3", Wallet.PHANTOM),
            ConnectedWallet("4", Wallet.OTHER),
        )
        assertEquals(wallets, again.wallets)
        assertEquals(evmReading, again.reading(evm.id))
        assertEquals(solanaReading, again.reading(solana.id))
        assertEquals(accountReading, again.reading(account.id))
        assertNull(again.reading("4"))
        val bnb = (again.reading(evm.id)?.networks?.get(3) as NetworkReading.Read).holdings.single().amount
        assertEquals("0.000000000000000000", bnb.toPlainString())
    }

    /** A text written by this version is read by every later one: the same addresses and readings come back. */
    @Test fun aBookOfVersionOneIsRead() {
        val book = WalletBook(Memory(VERSION_ONE))

        assertEquals(
            listOf(
                FollowedAddress("1", "Ledger", SEGWIT, AddressKind.BITCOIN, "1"),
                FollowedAddress("3", "", EVM, AddressKind.EVM, "1"),
            ),
            book.addresses,
        )
        assertEquals(listOf(ConnectedWallet("1", Wallet.OTHER)), book.wallets)
        assertEquals(
            AddressReading(
                AT,
                listOf(
                    NetworkReading.Read(Network.BITCOIN, listOf(holding("BTC", "bitcoin", BTC_DECIMALS, "0.00000001"))),
                ),
            ),
            book.reading("1"),
        )
        assertEquals(
            AddressReading(
                AT + MINUTE,
                listOf(
                    NetworkReading.Read(
                        Network.ETHEREUM,
                        listOf(
                            holding("ETH", "ethereum", ETH_DECIMALS, "1.500000000000000000"),
                            holding("USDC", "usd-coin", USDC_DECIMALS, "10.000000", USDC),
                        ),
                    ),
                    NetworkReading.Failed(Network.BSC, "The node did not answer"),
                ),
            ),
            book.reading("3"),
        )
        val next = WalletBook.Follow.Followed(FollowedAddress("4", "", SOLANA, AddressKind.SOLANA, "2"))
        assertEquals(next, book.follow(SOLANA, ""))
    }

    /**
     * The migration from version 1: its text, read and written again, is the same text in version 4, the addresses
     * those of one wallet of no kind, the token with its contract, amounts included (one satoshi as `0.00000001`, not
     * `1E-8`); read once more, it gives the same addresses and readings, worth the same to the cent.
     */
    @Test fun aBookOfVersionOneIsWrittenAsVersionFourWithNothingLost() {
        val old = WalletBookText.decode(VERSION_ONE)

        val text = WalletBookText.encode(old)

        val expected = VERSION_ONE
            .replace("\"version\": 1", """"version": 4, "wallets": [{"id": "1", "kind": "other", "name": ""}]""")
            .replace("\"kind\": \"BITCOIN\"", "\"kind\": \"BITCOIN\", \"owner\": \"1\"")
            .replace("\"kind\": \"EVM\"", "\"kind\": \"EVM\", \"owner\": \"1\"")
            .replace("\"amount\": \"10.000000\"", "\"amount\": \"10.000000\", \"contract\": \"$USDC\"")
        assertTrue(text, JSONObject(expected).similar(JSONObject(text)))
        val migrated = WalletBookText.decode(text)
        assertEquals(old, migrated)
        assertEquals(listOf(ONE_SATOSHI * BTC_USD, ETH_USD * 1.5 + 10.0), worths(old, PRICES))
        assertEquals(worths(old, PRICES), worths(migrated, PRICES))
    }

    /**
     * The migration from versions 2 and 3, as the released versions wrote them: every name, address and amount stays,
     * each address one of the wallet of its kind, and each token of version 2 gets the contract it was read by.
     */
    @Test fun aBookOfVersionTwoOrThreeIsWrittenAsVersionFourWithNothingLost() {
        val versionTwo = VERSION_ONE.replace("\"version\": 1", "\"version\": 2")
            .replace("\"kind\": \"BITCOIN\"", "\"kind\": \"BITCOIN\", \"wallet\": \"trezor\"")
            .replace("\"kind\": \"EVM\"", "\"kind\": \"EVM\", \"wallet\": \"metamask\"")
        val versionThree = versionTwo.replace("\"version\": 2", "\"version\": 3")
            .replace("\"amount\": \"10.000000\"", "\"amount\": \"10.000000\", \"contract\": \"$USDC\"")
        val wallets = """[{"id": "1", "kind": "trezor", "name": ""}, {"id": "2", "kind": "metamask", "name": ""}]"""
        val versionFour = versionThree.replace("\"version\": 3", "\"version\": 4, \"wallets\": $wallets")
            .replace("\"wallet\": \"trezor\"", "\"owner\": \"1\"")
            .replace("\"wallet\": \"metamask\"", "\"owner\": \"2\"")

        for (before in listOf(versionTwo, versionThree, versionFour)) {
            val old = WalletBookText.decode(before)
            val text = WalletBookText.encode(old)

            assertTrue(text, JSONObject(versionFour).similar(JSONObject(text)))
            assertEquals(old, WalletBookText.decode(text))
            assertEquals(listOf(Wallet.TREZOR, Wallet.METAMASK), old.wallets.map { it.wallet })
            assertEquals(listOf("1", "2"), old.addresses.map { it.owner })
            assertEquals(listOf(ONE_SATOSHI * BTC_USD, ETH_USD * 1.5 + 10.0), worths(old, PRICES))
        }
    }

    /** Before version 4 the addresses marked with one kind were shown together: they are one wallet's from then on. */
    @Test fun addressesOfOneKindBecomeThoseOfOneWallet() {
        val both = VERSION_ONE.replace("\"version\": 1", "\"version\": 3")
            .replace("\"kind\": \"BITCOIN\"", "\"kind\": \"BITCOIN\", \"wallet\": \"ledger\"")
            .replace("\"kind\": \"EVM\"", "\"kind\": \"EVM\", \"wallet\": \"ledger\"")

        val book = WalletBook(Memory(both))

        assertEquals(listOf(ConnectedWallet("1", Wallet.LEDGER)), book.wallets)
        assertEquals(listOf("1", "1"), book.addresses.map { it.owner })

        // A wallet of another kind after them is the second.
        val json = JSONObject(both)
        val solana = JSONObject().put("id", "9").put("name", "").put("address", SOLANA).put("kind", "SOLANA")
        json.getJSONArray("addresses").put(solana.put("wallet", "phantom"))
        val more = WalletBook(Memory(json.toString()))
        val wallets = listOf(ConnectedWallet("1", Wallet.LEDGER), ConnectedWallet("2", Wallet.PHANTOM))
        assertEquals(wallets, more.wallets)
        assertEquals(listOf("1", "1", "2"), more.addresses.map { it.owner })
    }

    /** Every token the versions before 3 read gets its own contract by its ticker, and a network's coin none. */
    @Test fun everyListedTokenIsKnownByItsTickerOnItsNetwork() {
        for (token in Tokens.ALL) {
            assertEquals(token.contract, Tokens.contract(token.network, token.coin.ticker))
        }
        for (network in Network.entries) assertNull(Tokens.contract(network, network.coin.ticker))
        assertNull(Tokens.contract(Network.BITCOIN, "USDC"))
    }

    /**
     * A node that fails says nothing of the coins: what it gave last stays, with when, however many times it fails
     * after; and the first answer after that takes its place. A network never read has nothing to keep.
     */
    @Test fun aNetworkThatFailsKeepsWhatItShowedLast() {
        val store = Memory()
        val book = WalletBook(store)
        val address = (book.follow(EVM, "") as WalletBook.Follow.Followed).address
        val held = listOf(holding("ETH", "ethereum", ETH_DECIMALS, "2.000000000000000000"))
        fun failed(network: Network, last: LastRead? = null) = NetworkReading.Failed(network, "HTTP 503", last)
        val before = listOf(NetworkReading.Read(Network.ETHEREUM, held), failed(Network.BASE))
        book.keep(address, AddressReading(AT, before))

        val down = AddressReading(AT + MINUTE, listOf(failed(Network.ETHEREUM), failed(Network.BASE)))
        repeat(2) { book.keep(address, down) }

        val kept = AddressReading(
            AT + MINUTE,
            listOf(failed(Network.ETHEREUM, LastRead(AT, held)), failed(Network.BASE)),
        )
        assertEquals(kept, book.reading("1"))
        assertEquals(kept, WalletBook(Memory(store.text)).reading("1"))
        val prices = WalletPrices(AT, mapOf("ethereum" to ETH_USD))
        assertEquals("Never nothing for a failure", 2 * ETH_USD, prices.worth(kept).usd, 0.0)
        val spent = AddressReading(AT + 2 * MINUTE, listOf(NetworkReading.Read(Network.ETHEREUM, emptyList())))
        book.keep(address, spent)
        assertEquals(spent, book.reading("1"))
    }

    /** Coins staked are not taken for gone when only they could not be read; and what is unstaked is told so. */
    @Test fun stakesThatCannotBeReadStayAsTheyWere() {
        val store = Memory()
        val book = WalletBook(store)
        val address = (book.follow(SOLANA, "") as WalletBook.Follow.Followed).address
        val coin = holding("SOL", "solana", SOL_DECIMALS, "1.000000000")
        fun read(minutes: Int, stakes: StakeReading?): NetworkReading {
            val network = NetworkReading.Read(Network.SOLANA, listOf(coin), stakes = stakes)
            book.keep(address, AddressReading(AT + minutes * MINUTE, listOf(network)))
            return requireNotNull(WalletBook(Memory(store.text)).reading("1")).networks.single()
        }
        val failed = StakeReading(emptyList(), over = true, failure = "HTTP 429")
        val part = StakedPart(BigDecimal("4.000000000"), EarnKind.STAKING, "validator")

        assertEquals("Not known yet", failed, read(0, failed).stakes?.copy(at = 0))
        assertEquals(BigDecimal("5.000000000"), read(1, StakeReading(listOf(part), over = true)).held.single().amount)
        repeat(2) {
            val kept = read(2 + it, failed)
            assertEquals(failed.copy(parts = listOf(part), at = AT + MINUTE), kept.stakes)
            assertEquals(BigDecimal("5.000000000"), kept.held.single().amount)
        }
        val down = NetworkReading.Failed(Network.SOLANA, "HTTP 503")
        book.keep(address, AddressReading(AT + 4 * MINUTE, listOf(down)))
        assertEquals(BigDecimal("5.000000000"), book.reading("1")?.networks?.single()?.held?.single()?.amount)
        assertEquals("Kept through both", AT + MINUTE, read(5, failed).stakes?.at)
        assertEquals(BigDecimal("1.000000000"), read(6, null).held.single().amount)
    }

    /** The first change of a book of version 1 writes it in version 4: what it had before is all there after. */
    @Test fun aBookOfVersionOneKeepsEverythingWhenItIsChanged() {
        val store = Memory(VERSION_ONE)
        val book = WalletBook(store)
        val before = listOf(book.reading("1"), book.reading("3"))

        assertEquals("2", book.move("1", WalletChoice.New(Wallet.LEDGER)))

        assertEquals(4, JSONObject(store.text.orEmpty()).getInt("version"))
        val again = WalletBook(Memory(store.text))
        assertEquals(
            listOf(
                FollowedAddress("1", "Ledger", SEGWIT, AddressKind.BITCOIN, "2"),
                FollowedAddress("3", "", EVM, AddressKind.EVM, "1"),
            ),
            again.addresses,
        )
        assertEquals(listOf(ConnectedWallet("1", Wallet.OTHER), ConnectedWallet("2", Wallet.LEDGER)), again.wallets)
        assertEquals(before, listOf(again.reading("1"), again.reading("3")))
    }

    /** An address is one of the wallet it was followed for, or moved to since: its name and reading stay. */
    @Test fun anAddressIsOfTheWalletItWasFollowedForOrMovedTo() {
        val store = Memory()
        val book = WalletBook(store)
        val trezor = (book.follow(SEGWIT, "Savings", WalletChoice.New(Wallet.TREZOR)) as WalletBook.Follow.Followed)
            .address
        book.follow(EVM, "", WalletChoice.Connected(trezor.owner))
        val reading = AddressReading(AT, listOf(NetworkReading.Read(Network.BITCOIN, emptyList())))
        book.keep(trezor, reading)

        assertEquals(listOf(ConnectedWallet("1", Wallet.TREZOR)), book.wallets)
        assertEquals(listOf("1", "1"), book.addresses.map { it.owner })
        assertEquals("2", book.move("2", WalletChoice.New(Wallet.METAMASK)))
        assertEquals("3", book.move("1", WalletChoice.New(Wallet.OTHER_DEVICE)))
        val writes = store.writes
        assertNull("No such address", book.move("9", WalletChoice.New(Wallet.LEDGER)))

        assertEquals(writes, store.writes)
        assertEquals("At once, not when read again", listOf("2", "3"), book.wallets.map { it.id })
        val again = WalletBook(Memory(store.text))
        assertEquals(
            listOf(
                FollowedAddress("1", "Savings", SEGWIT, AddressKind.BITCOIN, "3"),
                FollowedAddress("2", "", EVM, AddressKind.EVM, "2"),
            ),
            again.addresses,
        )
        // The Trezor has no address any more: it is connected no more.
        val left = listOf(ConnectedWallet("2", Wallet.METAMASK), ConnectedWallet("3", Wallet.OTHER_DEVICE))
        assertEquals(left, again.wallets)
        assertEquals(reading, again.reading("1"))
        // The same address is not followed again as another wallet's.
        val ledger = WalletChoice.New(Wallet.LEDGER)
        assertEquals(WalletBook.Follow.AlreadyFollowed(again.addresses[0]), again.follow(SEGWIT, "", ledger))
        assertEquals(left, again.wallets)
    }

    /** Several wallets of one kind are connected at once, each with its name; one is disconnected with all it had. */
    @Test fun aWalletIsRenamedAndDisconnectedOnItsOwn() {
        val store = Memory()
        val book = WalletBook(store)
        val ledger = WalletChoice.New(Wallet.LEDGER)
        val first = (book.follow(SEGWIT, "", ledger) as WalletBook.Follow.Followed).address
        book.follow(EVM, "", ledger)
        book.follow(SOLANA, "", WalletChoice.Connected("1"))
        val reading = AddressReading(AT, listOf(NetworkReading.Read(Network.BITCOIN, emptyList())))
        book.keep(first, reading)

        assertTrue(book.renameWallet("1", "  Savings "))
        val writes = store.writes
        assertFalse(book.renameWallet("1", "n".repeat(NAME_LIMIT + 1)))
        assertFalse("No such wallet", book.renameWallet("7", "Other"))
        assertEquals(writes, store.writes)
        val both = listOf(ConnectedWallet("1", Wallet.LEDGER, "Savings"), ConnectedWallet("2", Wallet.LEDGER))
        assertEquals(both, WalletBook(Memory(store.text)).wallets)

        book.disconnect("1")

        assertEquals("At once, not when read again", both.drop(1), book.wallets)
        val again = WalletBook(Memory(store.text))
        assertEquals(both.drop(1), again.wallets)
        assertEquals(listOf(EVM), again.addresses.map { it.address })
        assertNull(again.reading(first.id))
        // Its last address forgotten, the wallet goes too, and an address for it is a new wallet's.
        again.forget("2")
        assertEquals(emptyList<ConnectedWallet>(), again.wallets)
        val gone = again.follow(EVM, "", WalletChoice.Connected("2")) as WalletBook.Follow.Followed
        assertEquals(listOf(ConnectedWallet(gone.address.owner, Wallet.OTHER)), again.wallets)
    }

    /** Every wallet has an id of its own, the text's; the two groups have a wallet for «another one» each. */
    @Test fun everyWalletIsKeptByItsOwnId() {
        assertEquals(Wallet.entries.size, Wallet.entries.map { it.id }.toSet().size)
        for (wallet in Wallet.entries) assertEquals(wallet, Wallet.of(wallet.id))
        assertEquals(Wallet.OTHER, Wallet.of(null))
        assertEquals(Wallet.OTHER, Wallet.of(""))
        assertEquals(listOf(Wallet.OTHER_DEVICE), Wallet.of(WalletGroup.HARDWARE).filter { it.title == null })
        assertEquals(listOf(Wallet.OTHER), Wallet.of(WalletGroup.APP).filter { it.title == null })
        assertEquals(Wallet.entries.toSet(), WalletGroup.entries.flatMap { Wallet.of(it) }.toSet())
    }

    /** Only public addresses are lost with a damaged text; the user can follow them again, and the book is used. */
    @Test fun aDamagedBookIsReadAsEmpty() {
        val damaged = listOf(
            null,
            "",
            "nonsense",
            "[]",
            VERSION_ONE.replace("\"version\": 1", "\"version\": 5"),
            VERSION_ONE.replace("\"version\": 1", "\"version\": 4, \"wallets\": []")
                .replace("\"kind\": \"EVM\"", "\"kind\": \"EVM\", \"owner\": \"1\""),
            VERSION_ONE.replace("\"version\": 1", "\"version\": 0"),
            VERSION_ONE.replace("\"version\": 1,", ""),
            VERSION_ONE.replace("\"0.00000001\"", "\"0,00000001\""),
            VERSION_ONE.replace("\"name\": \"Ledger\", ", ""),
            """{"version": 1, "addresses": []}""",
        )

        for (text in damaged) {
            val store = Memory(text)
            val book = WalletBook(store)
            assertEquals(text, emptyList<FollowedAddress>(), book.addresses)
            assertEquals(text, followed("1", "", EVM, AddressKind.EVM), book.follow(EVM, ""))
            assertEquals(text, book.addresses, WalletBook(Memory(store.text)).addresses)
        }
    }

    /**
     * An address of a kind, or a network, that a later version added is left out, with what it showed; a wallet of a
     * kind that a later version added stays, as another wallet.
     */
    @Test fun whatThisVersionDoesNotKnowIsLeftOut() {
        val later = VERSION_ONE.replace("\"version\": 1", "\"version\": 2")
            .replace("\"kind\": \"EVM\"", "\"kind\": \"EVM\", \"wallet\": \"coldcard\"")
            .replace("\"kind\": \"BITCOIN\"", "\"kind\": \"MONERO\"")
            .replace("\"network\": \"BSC\"", "\"network\": \"MONERO\"")
            .replace("\"readings\": {", "\"readings\": {\"7\": {\"at\": 0, \"networks\": []}, ")
        val book = WalletBook(Memory(later))

        assertEquals(listOf(ConnectedWallet("1", Wallet.OTHER)), book.wallets)
        assertEquals(listOf(FollowedAddress("3", "", EVM, AddressKind.EVM, "1")), book.addresses)
        assertNull(book.reading("1"))
        assertNull(book.reading("7"))
        assertEquals(listOf(Network.ETHEREUM), book.reading("3")?.networks?.map { it.network })
    }

    @Test fun forgetAllForgetsEveryAddressAndReading() {
        val store = Memory(VERSION_ONE)
        val book = WalletBook(store)

        book.forgetAll()

        assertEquals(emptyList<FollowedAddress>(), book.addresses)
        assertEquals(emptyList<ConnectedWallet>(), book.wallets)
        assertNull(book.reading("1"))
        val again = WalletBook(Memory(store.text))
        assertEquals(emptyList<FollowedAddress>(), again.addresses)
        assertNull(again.reading("3"))
    }

    private fun evm(n: Int) = "0x%040x".format(n)

    /** What each address of [book] was worth at [prices] when last read, in the order they were followed. */
    private fun worths(book: WalletBookText.Book, prices: WalletPrices): List<Double> =
        book.addresses.map { prices.worth(book.readings.getValue(it.id)).usd }

    private companion object {
        val PRICES get() = WalletPrices(AT, mapOf("bitcoin" to BTC_USD, "ethereum" to ETH_USD, "usd-coin" to 1.0))
        const val BTC_USD = 100_000.0
        const val ETH_USD = 4_000.0
        const val ONE_SATOSHI = 0.00000001
        const val NAME_LIMIT = 40
        const val ADDRESS_LIMIT = 50
        const val BTC_DECIMALS = 8
        const val SOL_DECIMALS = 9
        const val USDC_DECIMALS = 6
        const val ETH_DECIMALS = 18
        const val AT = 1_765_584_000_000L
        const val MINUTE = 60_000L

        const val EVM = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
        const val EVM_LOWER = "0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed"
        const val EVM_UPPER = "0X5AAEB6053F3E94C9B9A09F33669435E7EF1BEAED"
        const val SEGWIT = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        const val SEGWIT_UPPER = "BC1QW508D6QEJXTDG4Y5R3ZARVARY0C5XW7KV8F3T4"
        const val SOLANA = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        const val USDC = "0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48"

        /** A made-up token that calls itself USDC too. */
        const val NAMESAKE = "0x00000000000000000000000000000000000000AA"
        const val PRIVATE_KEY = "0c28fca386c7a227600b2fe50b7cae11ec86d3bf1fbe471be89827e19d72aa1d"
        const val XPUB = "xpub661MyMwAqRbcFtXgS5sYJABqqG9YLmC4Q1Rdap9gSE8NqtwybGhePY2gZ29ESFjqJoCu1Rupje8" +
            "YtGqsefD265TMg7usUDFdp6W1EGMcet8"
        const val DOGECOIN_ACCOUNT = "dgub8rEKTxrrgkmp92G8ap55poBueveh623asy6d6pA88j3HGAP68zpdXZFzv9n6DRZkd7v1GJQC" +
            "RjvVaDsBzXeoq7a8zj5SNnvFTPWzmbLLc2B"

        /** 2^256 − 1 wei: the most a node can answer. */
        const val LARGEST_ETH = "115792089237316195423570985008687907853269984665640564039457.584007913129639935"

        /** A book of version 1, written by hand from its description in [WalletBookText]. */
        val VERSION_ONE = """
            {
              "version": 1,
              "addresses": [
                {"id": "1", "name": "Ledger", "address": "$SEGWIT", "kind": "BITCOIN"},
                {"id": "3", "name": "", "address": "$EVM", "kind": "EVM"}
              ],
              "readings": {
                "1": {"at": $AT, "networks": [
                  {"network": "BITCOIN", "holdings": [
                    {"ticker": "BTC", "priceId": "bitcoin", "decimals": 8, "amount": "0.00000001"}
                  ]}
                ]},
                "3": {"at": ${AT + MINUTE}, "networks": [
                  {"network": "ETHEREUM", "holdings": [
                    {"ticker": "ETH", "priceId": "ethereum", "decimals": 18, "amount": "1.500000000000000000"},
                    {"ticker": "USDC", "priceId": "usd-coin", "decimals": 6, "amount": "10.000000"}
                  ]},
                  {"network": "BSC", "failure": "The node did not answer"}
                ]}
              }
            }
        """.trimIndent()
    }
}
