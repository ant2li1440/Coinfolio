#!/usr/bin/env python3
"""Writes app/src/main/assets/wallet_tokens.txt: the tokens the app knows by their contract on each network.

A public node cannot tell which tokens an address holds, so on an Ethereum-like network the app asks for the balance
of each token it knows; on the other networks a token found that is not known is not counted. A token is known when
CoinGecko prices it and gives its contract, and when the network itself, asked here, answers how many decimals that
contract has. The coins taken are CoinGecko's 2000 largest and, as those leave out the tokens that stand for another
coin, every wrapped, bridged or staked token traded for $5000 a day or more. A token that stands for a dollar coin,
ether or bitcoin and trades within 1% of it gets that coin's id, which more price providers know. A contract that is
the network's own coin under another name (it answers the very balance the coin has) is left out, or the coin would
be counted twice.

    python3 tools/wallet-tokens/build.py            # asks CoinGecko and the networks' public nodes, takes minutes
    python3 tools/wallet-tokens/build.py --cache D  # keeps CoinGecko's answers in D and uses them again

The text: a line `[NETWORK]` per network, then a line per token: contract, ticker, CoinGecko id, decimals, by tabs,
the largest coin first, then the tokens that stand for another, the most traded first. Only the standard library is used.
"""
import argparse
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request

COINGECKO = 'https://api.coingecko.com/api/v3/'
PAGES = 8

# CoinGecko's categories of tokens that stand for another coin, how many pages each has, and the least trade in a day.
STANDING = [('wrapped-tokens', 2), ('bridged-tokens', 2), ('liquid-staking-tokens', 1), ('binance-peg-tokens', 1)]
TRADED = 5000

# The coin a token of this ticker stands for, when it also trades at that coin's price.
STANDS_FOR = {
    'USDC': 'usd-coin', 'USDC.E': 'usd-coin', 'USDBC': 'usd-coin', 'USDT': 'tether', 'USDT.E': 'tether',
    'DAI': 'dai', 'DAI.E': 'dai', 'WETH': 'weth', 'WETH.E': 'weth', 'ETH': 'weth', 'WBTC': 'wrapped-bitcoin',
    'WBTC.E': 'wrapped-bitcoin', 'BTC.B': 'wrapped-bitcoin', 'WSTETH': 'wrapped-steth',
}
NEAR = 0.01
OUT = os.path.join(os.path.dirname(__file__), '..', '..', 'app', 'src', 'main', 'assets', 'wallet_tokens.txt')
MULTICALL = '0xcA11bde05977b3631167028862bE2a173976CA11'

# Whose balances tell a network's own coin from its tokens: the burn address, then an exchange's.
DEAD = '000000000000000000000000000000000000dead'
HOLDERS = [DEAD, '28c6c06298d514db089934071355e5743bf21d60']

# The app's network, CoinGecko's name of it, and the node asked.
EVM = [
    ('ETHEREUM', 'ethereum', 'https://ethereum-rpc.publicnode.com'),
    ('ARBITRUM', 'arbitrum-one', 'https://arb1.arbitrum.io/rpc'),
    ('BASE', 'base', 'https://mainnet.base.org'),
    ('BSC', 'binance-smart-chain', 'https://bsc-dataseed.bnbchain.org'),
    ('POLYGON', 'polygon-pos', 'https://polygon-bor-rpc.publicnode.com'),
    ('OPTIMISM', 'optimistic-ethereum', 'https://mainnet.optimism.io'),
    ('AVALANCHE', 'avalanche', 'https://api.avax.network/ext/bc/C/rpc'),
    ('LINEA', 'linea', 'https://rpc.linea.build'),
    ('ZKSYNC', 'zksync', 'https://mainnet.era.zksync.io'),
]
SOLANA = 'https://api.mainnet-beta.solana.com'
STARKNET = 'https://starknet-rpc.publicnode.com'
STARKNET_DECIMALS = '0x4c4fb1ab068f6039d5780c68dd0fa2f8742cceb3426d19667778ca7f3518a9'
TRON = 'https://api.trongrid.io/wallet/triggerconstantcontract'
TON = 'https://toncenter.com/api/v3/jetton/masters?limit=1&address='
SUI = 'https://graphql.mainnet.sui.io/graphql'
APTOS = 'https://api.mainnet.aptoslabs.com/v1/graphql'
CARDANO = 'https://api.koios.rest/api/v1/asset_info'


def ask(url, body=None):
    """The JSON at [url], asked again with growing waits when the server is busy."""
    data = None if body is None else json.dumps(body).encode()
    headers = {'accept': 'application/json', 'content-type': 'application/json', 'user-agent': 'curl/8'}
    for attempt in range(6):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, data, headers), timeout=40) as reply:
                return json.load(reply)
        except (urllib.error.URLError, TimeoutError) as failure:
            if attempt == 5:
                raise
            print(f'  {url.split("/")[2]}: {failure}; again', file=sys.stderr)
            time.sleep(3 * 2 ** attempt)


def coingecko(path, name, cache):
    kept = cache and os.path.join(cache, name)
    if kept and os.path.exists(kept):
        with open(kept, encoding='utf-8') as file:
            return json.load(file)
    answer = ask(COINGECKO + path)
    time.sleep(12)
    if kept:
        with open(kept, 'w', encoding='utf-8') as file:
            json.dump(answer, file)
    return answer


def priced_as(row, prices):
    """The id of the coin whose price [row]'s token is valued at: the coin it stands for, or its own."""
    coin = STANDS_FOR.get(row['symbol'].upper())
    price = prices.get(coin)
    return coin if price and abs(row['current_price'] / price - 1) < NEAR else row['id']


def largest(cache):
    """The coins taken as (id of its price, ticker, {network: contract}), the largest first."""
    contracts = {c['id']: c['platforms'] for c in coingecko('coins/list?include_platform=true', 'list.json', cache)}
    rows = []
    for page in range(1, PAGES + 1):
        path = f'coins/markets?vs_currency=usd&order=market_cap_desc&per_page=250&page={page}&sparkline=false'
        rows += coingecko(path, f'm{page}.json', cache)
    standing = []
    for category, pages in STANDING:
        for page in range(1, pages + 1):
            path = f'coins/markets?vs_currency=usd&order=volume_desc&per_page=250&page={page}&category={category}'
            standing += coingecko(path, f'cat-{category}-{page}.json', cache)
    traded = [row for row in standing if (row['total_volume'] or 0) >= TRADED]
    rows += sorted(traded, key=lambda row: -row['total_volume'])
    prices = {row['id']: row['current_price'] for row in rows}
    seen, coins = set(), []
    for row in rows:
        if row['id'] in seen or not row['current_price'] or row['id'] not in contracts:
            continue
        seen.add(row['id'])
        coins.append((priced_as(row, prices), row['symbol'].upper(), contracts[row['id']]))
    return coins


def word(number):
    return f'{number:064x}'


def aggregate(calls):
    """The data of Multicall3's aggregate3((address,bool,bytes)[]) for [calls], each (contract, data in hex)."""
    offsets, bodies, at = [], [], 32 * len(calls)
    for contract, data in calls:
        padded = data.ljust((len(data) + 63) // 64 * 64, '0')
        body = word(int(contract, 16)) + word(1) + word(96) + word(len(data) // 2) + padded
        offsets.append(word(at))
        bodies.append(body)
        at += len(body) // 2
    return '0x82ad56cb' + word(32) + word(len(calls)) + ''.join(offsets) + ''.join(bodies)


def answers(reply):
    """Each call's answer in hex out of aggregate3's (bool,bytes)[]; None for a call that failed."""
    data = bytes.fromhex(reply[2:])
    number = lambda at: int.from_bytes(data[at:at + 32], 'big')
    start = number(0) + 32
    found = []
    for index in range(number(start - 32)):
        at = start + number(start + 32 * index)
        body = at + number(at + 32)
        found.append(data[body + 32:body + 32 + number(body)].hex() if number(at) else None)
    return found


def evm(node, contracts):
    """The decimals of each of [contracts] by it, but of those that are the network's own coin."""
    holder, own = None, 0
    for holder in HOLDERS:
        call = {'jsonrpc': '2.0', 'id': 1, 'method': 'eth_getBalance', 'params': ['0x' + holder, 'latest']}
        own = int(ask(node, call)['result'], 16)
        if own:
            break
    else:
        raise SystemExit(f'{node}: nobody asked holds the own coin')
    known = {}
    for start in range(0, len(contracts), 100):
        part = contracts[start:start + 100]
        calls = [(c, '313ce567') for c in part] + [(c, '70a08231' + holder.rjust(64, '0')) for c in part]
        call = {'to': MULTICALL, 'data': aggregate(calls)}
        reply = ask(node, {'jsonrpc': '2.0', 'id': 1, 'method': 'eth_call', 'params': [call, 'latest']})
        if 'result' not in reply:
            raise SystemExit(f'{node}: {reply}')
        got = answers(reply['result'])
        for index, contract in enumerate(part):
            decimals, balance = got[index], got[index + len(part)]
            if decimals and balance and len(decimals) == len(balance) == 64 and int(decimals, 16) <= 36:
                if int(balance, 16) == own:
                    print(f'  {contract} is the own coin', file=sys.stderr)
                else:
                    known[contract] = int(decimals, 16)
        time.sleep(1)
    return known


def solana(contracts):
    known = {}
    for start in range(0, len(contracts), 100):
        part = contracts[start:start + 100]
        params = [part, {'encoding': 'jsonParsed'}]
        reply = ask(SOLANA, {'jsonrpc': '2.0', 'id': 1, 'method': 'getMultipleAccounts', 'params': params})
        for contract, account in zip(part, reply['result']['value']):
            parsed = account and isinstance(account['data'], dict) and account['data']['parsed']
            if parsed and parsed['type'] == 'mint':
                known[contract] = parsed['info']['decimals']
        time.sleep(2)
    return known


def each(contracts, wait, decimals):
    """The decimals of each of [contracts], asked one by one, [wait] seconds apart."""
    known = {}
    for contract in contracts:
        found = decimals(contract)
        if found is not None and 0 <= int(found) <= 36:
            known[contract] = int(found)
        time.sleep(wait)
    return known


def starknet(contract):
    call = {'contract_address': contract, 'entry_point_selector': STARKNET_DECIMALS, 'calldata': []}
    reply = ask(STARKNET, {'jsonrpc': '2.0', 'id': 1, 'method': 'starknet_call', 'params': [call, 'latest']})
    return int(reply['result'][0], 16) if 'result' in reply else None


def tron(contract):
    body = {'owner_address': contract, 'contract_address': contract, 'function_selector': 'decimals()', 'visible': True}
    found = ask(TRON, body).get('constant_result')
    return int(found[0], 16) if found and found[0] else None


def ton(contract):
    masters = ask(TON + contract).get('jetton_masters')
    return masters[0]['jetton_content'].get('decimals', 9) if masters else None


def sui(contract):
    query = 'query($t:String!){coinMetadata(coinType:$t){decimals}}'
    found = (ask(SUI, {'query': query, 'variables': {'t': contract}}).get('data') or {}).get('coinMetadata')
    return found and found['decimals']


def aptos(contract):
    query = 'query($t:String!){fungible_asset_metadata(where:{asset_type:{_eq:$t}}){decimals}}'
    found = ask(APTOS, {'query': query, 'variables': {'t': contract}})['data']['fungible_asset_metadata']
    return found[0]['decimals'] if found else None


def cardano(contract):
    found = ask(CARDANO, {'_asset_list': [[contract[:56], contract[56:]]]})
    metadata = found and found[0].get('token_registry_metadata')
    return metadata.get('decimals') if metadata else None


def xrp(contract):
    """The XRP Ledger writes amounts of tokens as decimal numbers: their contract must only be well written."""
    return 0 if re.fullmatch(r'([0-9A-F]{40}|[^.]{3})\.r[1-9A-HJ-NP-Za-km-z]{24,34}', contract) else None


OTHERS = [
    ('SOLANA', 'solana', solana),
    ('STARKNET', 'starknet', lambda contracts: each(contracts, 0.3, starknet)),
    ('TRON', 'tron', lambda contracts: each(contracts, 1.5, tron)),
    ('TON', 'the-open-network', lambda contracts: each(contracts, 1.3, ton)),
    ('SUI', 'sui', lambda contracts: each(contracts, 0.3, sui)),
    ('APTOS', 'aptos', lambda contracts: each(contracts, 0.3, aptos)),
    ('XRP', 'xrp', lambda contracts: each(contracts, 0, xrp)),
    ('CARDANO', 'cardano', lambda contracts: each(contracts, 0.3, cardano)),
]

# The network's own coin where CoinGecko lists it with a contract.
OWN = {'the-open-network': 'the-open-network', 'sui': 'sui', 'aptos': 'aptos', 'starknet': 'starknet'}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--cache')
    parser.add_argument('--only', nargs='*', help='these networks only, printed and not written')
    options = parser.parse_args()
    coins = largest(options.cache)
    networks = [(name, platform, lambda contracts, node=node: evm(node, contracts)) for name, platform, node in EVM]
    lines = []
    for name, platform, decimals_of in networks + OTHERS:
        if options.only and name not in options.only:
            continue
        listed = [(coin, ticker, places[platform].strip()) for coin, ticker, places in coins if places.get(platform)]
        listed = [entry for entry in listed if entry[0] != OWN.get(platform)]
        decimals = decimals_of([contract for _, _, contract in listed])
        lines.append(f'[{name}]')
        lines += [f'{contract}\t{ticker}\t{coin}\t{decimals[contract]}'
                  for coin, ticker, contract in listed if contract in decimals]
        missing = [f'{coin} {contract}' for coin, _, contract in listed if contract not in decimals]
        print(f'{name}: {len(listed) - len(missing)} of {len(listed)}; without: {missing}', file=sys.stderr)
    text = '\n'.join(lines) + '\n'
    if options.only:
        print(text, end='')
    else:
        with open(OUT, 'w', encoding='utf-8') as file:
            file.write(text)


if __name__ == '__main__':
    main()
