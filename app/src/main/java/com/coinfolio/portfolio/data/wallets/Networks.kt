package com.coinfolio.portfolio.data.wallets

/**
 * A coin or token as the app shows and values it: the [ticker] shown next to the amount, CoinGecko's id of the coin
 * whose price it is valued at, and the [decimals] of its smallest unit (a network keeps an amount as a whole number
 * of those units).
 */
data class Coin(val ticker: String, val priceId: String, val decimals: Int)

/** The networks whose public addresses the app follows, each with the [kind] of its addresses and its own [coin]. */
enum class Network(val title: String, val kind: AddressKind, val coin: Coin) {
    BITCOIN("Bitcoin", AddressKind.BITCOIN, Coin("BTC", "bitcoin", decimals = 8)),
    ETHEREUM("Ethereum", AddressKind.EVM, Coin("ETH", "ethereum", decimals = 18)),
    ARBITRUM("Arbitrum", AddressKind.EVM, Coin("ETH", "ethereum", decimals = 18)),
    BASE("Base", AddressKind.EVM, Coin("ETH", "ethereum", decimals = 18)),
    BSC("BNB Smart Chain", AddressKind.EVM, Coin("BNB", "binancecoin", decimals = 18)),
    POLYGON("Polygon", AddressKind.EVM, Coin("POL", "polygon-ecosystem-token", decimals = 18)),
    OPTIMISM("Optimism", AddressKind.EVM, Coin("ETH", "ethereum", decimals = 18)),
    AVALANCHE("Avalanche", AddressKind.EVM, Coin("AVAX", "avalanche-2", decimals = 18)),
    LINEA("Linea", AddressKind.EVM, Coin("ETH", "ethereum", decimals = 18)),
    ZKSYNC("zkSync", AddressKind.EVM, Coin("ETH", "ethereum", decimals = 18)),
    SOLANA("Solana", AddressKind.SOLANA, Coin("SOL", "solana", decimals = 9)),
    LITECOIN("Litecoin", AddressKind.LITECOIN, Coin("LTC", "litecoin", decimals = 8)),
    DOGECOIN("Dogecoin", AddressKind.DOGECOIN, Coin("DOGE", "dogecoin", decimals = 8)),
    TRON("Tron", AddressKind.TRON, Coin("TRX", "tron", decimals = 6)),
    XRP("XRP Ledger", AddressKind.XRP, Coin("XRP", "ripple", decimals = 6)),
    TON("TON", AddressKind.TON, Coin("TON", "the-open-network", decimals = 9)),
    CARDANO("Cardano", AddressKind.CARDANO, Coin("ADA", "cardano", decimals = 6)),
    SUI("Sui", AddressKind.SUI, Coin("SUI", "sui", decimals = 9)),
    APTOS("Aptos", AddressKind.APTOS, Coin("APT", "aptos", decimals = 8)),
    STARKNET("Starknet", AddressKind.STARKNET, Coin("STRK", "starknet", decimals = 18)),
    ;

    companion object {
        /** The networks an address of [kind] is looked up on: an Ethereum-like address is the same on all of theirs. */
        fun of(kind: AddressKind): List<Network> = entries.filter { it.kind == kind }
    }
}
