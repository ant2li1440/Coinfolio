package com.coinfolio.portfolio.data.wallets.moves

import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.ScriptedNode
import com.coinfolio.portfolio.data.wallets.WalletSamples
import com.coinfolio.portfolio.data.wallets.WalletTransport
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The last transfers of an address, as each network's public service tells them. The recorded answers are the services'
 * own, of 2026-12-28, about addresses anyone can look up, with only some of the transactions and of their fields left;
 * what they must come to was worked out from them by a script of its own.
 */
class MoveReaderTest {
    private fun address(kind: AddressKind, address: String) = FollowedAddress("a1", "", address, kind, "w1")

    private fun read(node: WalletTransport, kind: AddressKind, address: String): List<String> =
        MoveReader(node, WalletSamples.catalogue).read(address(kind, address)).map {
            val time = java.time.Instant.ofEpochMilli(it.time)
            "$time ${it.quantity.stripTrailingZeros().toPlainString()} ${it.coin.ticker} ${it.id?.take(ID)}"
        }

    private fun samples(vararg names: String) =
        ScriptedNode(*names.map { WalletSamples.text("moves-$it.json") }.toTypedArray())

    /** A transaction that spends coins of the address and of others changes it by its own coins alone. */
    @Test fun bitcoin() {
        val node = samples("btc")
        assertEquals(
            listOf("2026-12-27T08:07:35Z 0.00001 BTC 05c305b7", "2026-12-18T06:26:24Z -0.00000546 BTC 4cfc90f2"),
            read(node, AddressKind.BITCOIN, SEGWIT),
        )
        assertEquals(listOf("GET https://mempool.space/api/address/$SEGWIT/txs"), node.asked)
    }

    @Test fun litecoin() {
        val node = samples("ltc")
        assertEquals(
            listOf("2021-08-31T07:44:20Z 1.02828998 LTC 0bb6a6fd", "2021-08-31T05:59:20Z 0.00727151 LTC 4dd01c7d"),
            read(node, AddressKind.LITECOIN, LITECOIN),
        )
        assertEquals(listOf("GET https://litecoinspace.org/api/address/$LITECOIN/txs"), node.asked)
    }

    /** The other explorer is asked when the first does not answer; what waits for a block has no time to be told by. */
    @Test fun bitcoinWithoutTheFirstExplorerAndWithATransactionStillWaiting() {
        val asked = mutableListOf<String>()
        val waiting = """[{"txid":"ab","vin":[],"vout":[{"scriptpubkey_address":"$SEGWIT","value":5}],""" +
            """"status":{"confirmed":false}}]"""
        val node = object : WalletTransport {
            override fun get(url: String): String {
                asked += url
                if ("mempool" in url) throw IOException("HTTP 503")
                return waiting
            }

            override fun post(url: String, json: String): String = error("not asked")
        }
        assertEquals(emptyList<String>(), read(node, AddressKind.BITCOIN, SEGWIT))
        assertEquals("https://blockstream.info/api/address/$SEGWIT/txs", asked.last())
    }

    /** BlockCypher tells a transaction part by part: the six parts of the second are one. */
    @Test fun dogecoin() {
        val node = samples("doge")
        assertEquals(
            listOf("2026-12-25T09:11:26Z 0.001 DOGE 47ba81f2", "2026-12-13T17:48:16Z 0.006 DOGE 9c4d219e"),
            read(node, AddressKind.DOGECOIN, PARTY),
        )
        assertEquals(listOf("GET https://api.blockcypher.com/v1/doge/main/addrs/$PARTY?limit=50"), node.asked)
    }

    /** A part that is an input of the transaction is a coin that was spent; what came back as change is not gone. */
    @Test fun dogecoinSpent() {
        fun part(input: Int, output: Int, value: String) = """{"tx_hash":"ab","tx_input_n":$input,""" +
            """"tx_output_n":$output,"value":$value,"confirmed":"2026-01-02T03:04:05Z"}"""
        val parts = listOf(part(0, -1, "500000000"), part(-1, 1, "120000000")).joinToString(",")
        val node = ScriptedNode("""{"address":"$PARTY","txrefs":[$parts]}""")
        assertEquals(listOf("2026-01-02T03:04:05Z -3.8 DOGE ab"), read(node, AddressKind.DOGECOIN, PARTY))
    }

    /**
     * XRP and tokens, seen from either side of a line of trust: SOLO's holder is the higher of the two, RLUSD's the
     * lower. What only cost the fee is no move: the change of a line, a refused transaction, and a token's payment.
     */
    @Test fun xrpLedger() {
        val node = samples("xrp")
        assertEquals(
            listOf(
                "2026-08-13T16:18:22Z 0.000010201 RLUSD 027BF488",
                "2026-01-21T22:47:00Z 0.000001 XRP 581697AE",
                "2024-12-24T19:15:40Z -1.000012 XRP B2B3C48C",
                "2024-12-24T13:13:21Z -60.000012 XRP 6204F732",
                "2024-12-20T08:46:22Z -10 SOLO 520678D5",
            ),
            read(node, AddressKind.XRP, XRP),
        )
        assertEquals(
            listOf(
                """POST https://xrplcluster.com/ {"method":"account_tx","params":[{"account":"$XRP",""" +
                    """"ledger_index_min":-1,"ledger_index_max":-1,"limit":40}]}""",
            ),
            node.asked,
        )
    }

    /** The payment that makes an account, and the first token of a line, have no balance before them. */
    @Test fun xrpLedgerFromNothing() {
        val account = """{"CreatedNode":{"LedgerEntryType":"AccountRoot","NewFields":""" +
            """{"Account":"$XRP","Balance":"25000000"}}}"""
        val line = """{"CreatedNode":{"LedgerEntryType":"RippleState","NewFields":{"Balance":""" +
            """{"currency":"524C555344000000000000000000000000000000","issuer":"rrrrrrrrrrrrrrrrrrrrBZbvji",""" +
            """"value":"-7.5"},"HighLimit":{"issuer":"$XRP"},"LowLimit":{"issuer":"$RLUSD_ISSUER"}}}}"""
        val node = ScriptedNode(xrp("""{"meta":{"AffectedNodes":[$account,$line]},"validated":true,"tx":$PAID}"""))
        assertEquals(
            listOf("2000-01-01T00:01:40Z 25 XRP AB", "2000-01-01T00:01:40Z 7.5 RLUSD AB"),
            read(node, AddressKind.XRP, XRP),
        )
    }

    /**
     * Less than a transaction costs is a move when it came, and when another's transaction took it; an account that
     * changed otherwise, and one's own that cost the fee alone, moved nothing.
     */
    @Test fun xrpLedgerSmallChanges() {
        fun told(id: String, from: String, before: String, now: String) =
            """{"meta":{"AffectedNodes":[{"ModifiedNode":{"LedgerEntryType":"AccountRoot","FinalFields":""" +
                """{"Account":"$XRP","Balance":"$now"},"PreviousFields":{$before}}}]},"validated":true,""" +
                """"tx":{"hash":"$id","date":100,"Account":"$from","Fee":"12"}}"""
        val node = ScriptedNode(
            xrp(
                listOf(
                    told("CAME", XRP, """"Balance":"1000"""", "1005"),
                    told("TAKEN", "rOther", """"Balance":"1005"""", "1000"),
                    told("OWNERS", "rOther", """"OwnerCount":1""", "1000"),
                    told("FEE", XRP, """"Balance":"1000"""", "988"),
                ).joinToString(","),
            ),
        )
        assertEquals(
            listOf("2000-01-01T00:01:40Z 0.000005 XRP CAME", "2000-01-01T00:01:40Z -0.000005 XRP TAKEN"),
            read(node, AddressKind.XRP, XRP),
        )
    }

    @Test fun anXrpAddressNobodyPaidHasNoTransfers() {
        val node = ScriptedNode("""{"result":{"error":"actNotFound","status":"error"}}""")
        assertEquals(emptyList<String>(), read(node, AddressKind.XRP, XRP))
        val busy = """{"error":"tooBusy","status":"error","account":"$XRP","transactions":[]}"""
        val refused = ScriptedNode("""{"result":$busy}""")
        assertThrows(IOException::class.java) { read(refused, AddressKind.XRP, XRP) }
        val other = ScriptedNode("""{"result":{"account":"rOther","status":"success","transactions":[]}}""")
        assertThrows(IOException::class.java) { read(other, AddressKind.XRP, XRP) }
        val open = ScriptedNode(xrp("""{"validated":false}"""))
        assertEquals("Not in a closed ledger yet", emptyList<String>(), read(open, AddressKind.XRP, XRP))
    }

    /** Transfers of TRX and of known tokens; the old kind of token, a contract's work and an unknown token are not. */
    @Test fun tron() {
        val node = samples("trx", "trc20")
        assertEquals(
            listOf(
                "2026-10-23T13:26:24Z 0.000003 TRX 63b74ede",
                "2026-10-23T13:26:00Z -1135.345485 TRX aae1be4b",
                "2026-10-23T13:24:09Z -11159.47606 USDT 206ac44c",
                "2026-07-24T14:25:39Z 8.292437 USDT ddd3fb69",
                "2026-02-24T14:00:42Z -100 TRX 6ea99665",
            ),
            read(node, AddressKind.TRON, TRON),
        )
        val asked = "GET https://api.trongrid.io/v1/accounts/$TRON/transactions"
        val query = "?limit=50&only_confirmed=true"
        assertEquals(listOf(asked + query, "$asked/trc20$query"), node.asked)
    }

    /** What failed moved nothing, and an approval is no transfer. */
    @Test fun tronFailedTransfersAndApprovals() {
        val trx = WalletSamples.text("moves-trx.json").replace("SUCCESS", "OUT_OF_ENERGY")
        val approvals = WalletSamples.text("moves-trc20.json").replace("\"Transfer\"", "\"Approval\"")
        assertEquals(emptyList<String>(), read(ScriptedNode(trx, approvals), AddressKind.TRON, TRON))
        val refusal = ScriptedNode("""{"success":false,"error":"no","data":[]}""")
        assertThrows(IOException::class.java) { read(refusal, AddressKind.TRON, TRON) }
    }

    /**
     * What is done on TON is a chain of transactions: a swap's TON and USDT are told together, and the TON that went
     * along with a jetton to pay for its way is no move.
     */
    @Test fun ton() {
        val node = samples("ton", "jettons")
        assertEquals(
            listOf(
                "2024-08-18T18:44:16Z 2608 NOT +yev2ycR",
                "2024-08-18T18:41:52Z 8.7241748 TON OkrTmpIv",
                "2024-08-18T18:41:52Z -58.370502 USDT OkrTmpIv",
                "2024-08-18T18:38:34Z 58.370502 USDT l6Od/e2D",
            ),
            read(node, AddressKind.TON, TON),
        )
        val raw = "0:01493685D00F95ABE7CB136C28A014AEAEED92BF213D183ABEEE8DC5822D6C8B&limit=50&sort=desc"
        val center = "GET https://toncenter.com/api/v3"
        assertEquals(
            listOf("$center/transactions?account=$raw", "$center/jetton/transfers?owner_address=$raw"),
            node.asked,
        )
    }

    /** A jetton whose transfer was undone did not move; TON sent alone is a move however little of it there is. */
    @Test fun tonUndoneAndSmall() {
        val undone = WalletSamples.text("moves-jettons.json").replace("\"transaction_aborted\":false", ABORTED)
        assertTrue("The sample says whether each was undone", ABORTED in undone)
        val transactions = WalletSamples.text("moves-ton.json")
        assertEquals(
            listOf("2024-08-18T18:41:52Z 8.7241748 TON OkrTmpIv", "2024-08-18T18:38:34Z -0.049477815 TON l6Od/e2D"),
            read(ScriptedNode(transactions, undone), AddressKind.TON, TON),
        )
    }

    /** What a transaction cost in gas is no move: neither of the one that sent USDC nor of another's. */
    @Test fun sui() {
        val node = samples("sui")
        assertEquals(
            listOf(
                "2026-05-29T11:02:09.605Z -10.009611628 SUI GMpwCyEZ",
                "2026-05-28T06:41:09.732Z 5.462908058 SUI 668o1ht5",
                "2026-05-28T06:41:09.732Z -5 USDC 668o1ht5",
                "2026-04-15T17:29:44.774Z -5 USDC 8hQMSsqP",
            ),
            read(node, AddressKind.SUI, SUI),
        )
        val asked = node.asked.single()
        assertTrue(asked, asked.startsWith("POST https://graphql.mainnet.sui.io/graphql "))
        assertTrue(asked, "affectedAddress" in asked && SUI in asked)
    }

    /** The gas is what the work and the room cost, less what was given back for room no more in use. */
    @Test fun suiGasAlone() {
        val node = ScriptedNode(
            """{"data":{"transactions":{"nodes":[{"digest":"ab","sender":{"address":"$SUI"},"effects":{""" +
                """"timestamp":"2026-01-01T00:00:00Z","gasEffects":{"gasSummary":{"computationCost":1000000,""" +
                """"storageCost":2000000,"storageRebate":500000}},"balanceChanges":{"nodes":[{"owner":""" +
                """{"address":"$SUI"},"amount":"-2500000","coinType":{"repr":"0x2::sui::SUI"}}]}}}]}}}""",
        )
        assertEquals(emptyList<String>(), read(node, AddressKind.SUI, SUI))
    }

    /** The account's own fee is no move; the ADA that has to go with a token is. */
    @Test fun cardano() {
        val node = samples("ada-list", "ada")
        assertEquals(
            listOf("2026-12-28T09:08:29Z -2.705771 ADA 9383ad4e"),
            read(node, AddressKind.CARDANO, ACCOUNT),
        )
        val (list, told) = node.asked
        val newest = "order=block_height.desc&limit=25"
        assertEquals("GET https://api.koios.rest/api/v1/account_txs?_stake_address=$ACCOUNT&$newest", list)
        assertTrue(told, told.startsWith("POST https://api.koios.rest/api/v1/tx_info?select="))
        for (id in listOf("6a200592", "9383ad4e")) assertTrue(told, "\"$id" in told)
    }

    /** An address without an account is asked for by itself, and only what is its own is counted. */
    @Test fun cardanoAddressAlone() {
        fun part(address: String, value: String, tokens: String = "") =
            """{"value":"$value","stake_addr":null,"payment_addr":{"bech32":"$address"},"asset_list":[$tokens]}"""
        val snek = """{"policy_id":"279c909f348e533da5808898f87f9a14bb2c3dfbbacccd631d927a3f",""" +
            """"asset_name":"534e454b","quantity":"40"}"""
        val told = """[{"tx_hash":"ab","tx_timestamp":100,"fee":"170000","inputs":[${part("other", "9000000")}],""" +
            """"outputs":[${part(ALONE, "3000000", snek)},${part("other", "5830000")}]}]"""
        val node = ScriptedNode("""[{"tx_hash":"ab"}]""", told)
        assertEquals(
            listOf("1970-01-01T00:01:40Z 3 ADA ab", "1970-01-01T00:01:40Z 40 SNEK ab"),
            read(node, AddressKind.CARDANO, ALONE),
        )
        val list = "POST https://api.koios.rest/api/v1/address_txs?order=block_height.desc&limit=25"
        assertEquals("""$list {"_addresses":["$ALONE"]}""", node.asked.first())
        val nothing = ScriptedNode("[]")
        assertEquals(emptyList<String>(), read(nothing, AddressKind.CARDANO, ALONE))
        assertEquals("Nothing more is asked", 1, nothing.asked.size)
    }

    /** Each transaction that did not fail is asked for on its own; one of an unknown token only is no move. */
    @Test fun solana() {
        val node = samples("sol-list", "sol-1", "sol-2")
        assertEquals(listOf("2026-12-27T18:50:28Z 0.001 SOL U7JewdEW"), read(node, AddressKind.SOLANA, SOLANA))
        assertEquals(3, node.asked.size)
        assertTrue(node.asked.first(), """"getSignaturesForAddress","params":["$SOLANA"""" in node.asked.first())
        assertTrue(node.asked[2], """"getTransaction","params":["5Txk6P93""" in node.asked[2])
    }

    /** The first of a transaction's accounts pays its fee; another that is short of as much sent it. */
    @Test fun solanaFeeAlone() {
        fun told(accounts: String) = """{"result":{"blockTime":100,"transaction":{"message":{"accountKeys":""" +
            """[$accounts]}},"meta":{"fee":5000,"preBalances":[9000000,9000000],"postBalances":[8995000,8995000]}}}"""
        val list = """{"result":[{"signature":"a","err":null},{"signature":"b","err":null}]}"""
        val (own, other) = """{"pubkey":"$SOLANA"}""" to """{"pubkey":"other"}"""
        val node = ScriptedNode(list, told("$own,$other"), told("$other,$own"))
        assertEquals(listOf("1970-01-01T00:01:40Z -0.000005 SOL b"), read(node, AddressKind.SOLANA, SOLANA))
    }

    /** A token that is known, with the SOL its place cost at the other end. */
    @Test fun solanaToken() {
        fun usdc(owner: String, amount: String) = """{"mint":"EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",""" +
            """"owner":"$owner","uiTokenAmount":{"amount":"$amount"}}"""
        val told = """{"result":{"blockTime":100,"transaction":{"message":{"accountKeys":[{"pubkey":"$SOLANA"}]}},""" +
            """"meta":{"fee":5000,"preBalances":[9000000],"postBalances":[6955720],""" +
            """"preTokenBalances":[${usdc(SOLANA, "7000000")}],""" +
            """"postTokenBalances":[${usdc(SOLANA, "2000000")},${usdc("other", "5000000")}]}}}"""
        val node = ScriptedNode("""{"result":[{"signature":"ab","err":null}]}""", told)
        assertEquals(listOf("1970-01-01T00:01:40Z -5 USDC ab"), read(node, AddressKind.SOLANA, SOLANA))
    }

    /** The node tells only so many in a while: the newest it told are shown, and nothing is told as nothing. */
    @Test fun solanaWithANodeThatHasHadEnough() {
        val list = """{"result":[{"signature":"a","err":null},{"signature":"b","err":null}]}"""
        val refusal = """{"error":{"code":429,"message":"Too many requests"}}"""
        val some = ScriptedNode(list, WalletSamples.text("moves-sol-1.json"), refusal)
        assertEquals(listOf("2026-12-27T18:50:28Z 0.001 SOL a"), read(some, AddressKind.SOLANA, SOLANA))
        assertThrows(IOException::class.java) { read(ScriptedNode(list, refusal), AddressKind.SOLANA, SOLANA) }
        assertThrows(IOException::class.java) { read(ScriptedNode(refusal), AddressKind.SOLANA, SOLANA) }
        val gone = ScriptedNode(list, """{"result":null}""", """{"result":null}""")
        assertEquals("Not kept any more", emptyList<String>(), read(gone, AddressKind.SOLANA, SOLANA))
    }

    /** Where no service tells transactions without a key, and for an account's key, nothing is asked. */
    @Test fun whatIsNotRead() {
        val reader = MoveReader(ScriptedNode(), WalletSamples.catalogue)
        val account = "[73c5da0a/84'/0'/0']" + ZPUB
        val none = listOf(
            address(AddressKind.EVM, "0x000000000000000000000000000000000000dEaD"),
            address(AddressKind.APTOS, "0x1"),
            address(AddressKind.STARKNET, "0x1"),
            address(AddressKind.BITCOIN, ZPUB),
            address(AddressKind.BITCOIN, account),
        )
        for (one in none) {
            assertFalse(one.address, reader.reads(one))
            assertEquals(one.address, emptyList<WalletMove>(), reader.read(one))
        }
        val told = listOf(
            AddressKind.BITCOIN to SEGWIT, AddressKind.LITECOIN to LITECOIN, AddressKind.DOGECOIN to PARTY,
            AddressKind.SOLANA to SOLANA, AddressKind.TRON to TRON, AddressKind.XRP to XRP, AddressKind.TON to TON,
            AddressKind.CARDANO to ACCOUNT, AddressKind.SUI to SUI,
        )
        for ((kind, text) in told) assertTrue("$kind", reader.reads(address(kind, text)))
    }

    /** An answer of another shape is a failure to read, never an empty list. */
    @Test fun answersWithoutSense() {
        val kinds = listOf(
            AddressKind.DOGECOIN to PARTY, AddressKind.XRP to XRP, AddressKind.TRON to TRON, AddressKind.TON to TON,
            AddressKind.CARDANO to ACCOUNT, AddressKind.SUI to SUI, AddressKind.SOLANA to SOLANA,
        )
        for ((kind, text) in kinds) {
            assertThrows("$kind", IOException::class.java) { read(ScriptedNode("{}"), kind, text) }
        }
        val bitcoin = ScriptedNode("{}", "{}")
        assertThrows(IOException::class.java) { read(bitcoin, AddressKind.BITCOIN, SEGWIT) }
        val time = WalletSamples.text("moves-doge.json").replace("2026-12-25T09:11:26Z", "yesterday")
        assertThrows(IOException::class.java) { read(ScriptedNode(time), AddressKind.DOGECOIN, PARTY) }
        val other = WalletSamples.text("moves-doge.json").replace(PARTY, "Dother")
        assertThrows(IOException::class.java) { read(ScriptedNode(other), AddressKind.DOGECOIN, PARTY) }
        val ton = WalletSamples.text("moves-ton.json").replace("0:01493685", "0:11493685")
        val jettons = WalletSamples.text("moves-jettons.json")
        assertThrows(IOException::class.java) { read(ScriptedNode(ton, jettons), AddressKind.TON, TON) }
    }

    private fun xrp(transaction: String) =
        """{"result":{"account":"$XRP","status":"success","transactions":[$transaction]}}"""

    private companion object {
        const val ID = 8
        const val SEGWIT = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        const val LITECOIN = "ltc1qg42tkwuuxefutzxezdkdel39gfstuap288mfea"
        const val PARTY = "DDogepartyxxxxxxxxxxxxxxxxxxw1dfzr"
        const val XRP = "rG9YkYunZjMMrdosoFCCcpZceTfjugvB9q"
        const val RLUSD_ISSUER = "rMxCKbEDwqr76QuheSUMdEGf4B9xJ8m5De"
        const val PAID = """{"hash":"AB","date":100,"Account":"rOther","Fee":"12"}"""
        const val TRON = "TP8yGP1XKq8ncXRooVrmn3M7E1gwtRMBFm"
        const val TON = "UQABSTaF0A-Vq-fLE2wooBSuru2SvyE9GDq-7o3Fgi1six6U"
        const val ABORTED = "\"transaction_aborted\":true"
        const val SUI = "0x2f7fe60029c6cea307f1b1ef07a42b6a41055b46c95379d5636143f7451b584e"
        const val ACCOUNT = "stake1u88m78vj7slcj06ehaux88exyaw3ysvqdeh66dwjc7e69xcy4y6ev"
        const val ALONE = "addr1vxzmfg2fqqfu3p24k0lj9ztfs9naqt9esqw9v54wvw5m5vgq420k9"
        const val SOLANA = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"

        /** The key of the first account of the mnemonic BIP 84 gives as its example. */
        const val ZPUB = "zpub6rFR7y4Q2AijBEqTUquhVz398htDFrtymD9xYYfG1m4wAcvPhXNfE3EfH1r1ADqtfSdVCToUG868RvUUkgDKf" +
            "31mGDtKsAYz2oz2AGutZYs"
    }
}
