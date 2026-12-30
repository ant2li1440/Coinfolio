# Чужие материалы в приложении

## Логотипы бирж и кошельков

Файлы `app/src/main/res/drawable-nodpi/brand_exchange_*.png` и `brand_wallet_*.png` (14 штук, 144×144) нарисованы
из набора **@web3icons/core 4.1.1** (автор — 0xa3k5, <https://web3icons.io>), вариант «background» — логотип на
фирменном фоне. Лицензия набора — MIT (указана в `package.json` и README пакета; отдельного файла лицензии в
пакете npm нет).

| Файл | Чей логотип |
|---|---|
| `brand_exchange_binance.png` | Binance |
| `brand_exchange_okx.png`, `brand_wallet_okx.png` | OKX |
| `brand_exchange_bybit.png` | Bybit |
| `brand_exchange_coinbase.png` | Coinbase |
| `brand_exchange_kraken.png` | Kraken |
| `brand_wallet_ledger.png` | Ledger |
| `brand_wallet_trezor.png` | Trezor |
| `brand_wallet_bitbox.png` | BitBox |
| `brand_wallet_metamask.png` | MetaMask |
| `brand_wallet_trust.png` | Trust Wallet |
| `brand_wallet_phantom.png` | Phantom |
| `brand_wallet_exodus.png` | Exodus |
| `brand_wallet_rabby.png` | Rabby |

Лицензия MIT относится к файлам набора, а не к самим знакам: **каждый логотип — товарный знак своего владельца**.
Приложение показывает его только для того, чтобы было видно, о какой бирже или кошельке идёт речь, и не
заявляет о партнёрстве с ними. Перед публикацией в магазинах приложений стоит ещё раз сверить это с правилами
каждого бренда (у Binance, Coinbase, Ledger и MetaMask есть свои руководства по использованию знака).

Текст лицензии MIT:

> Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
> documentation files (the "Software"), to deal in the Software without restriction, including without limitation
> the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and
> to permit persons to whom the Software is furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all copies or substantial portions of
> the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO
> THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
> AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF
> CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
> IN THE SOFTWARE.

У кошельков Tangem, SafePal и Keystone логотипа в наборе нет — приложение рисует вместо него первую букву
названия.

## Библиотеки для подключения кошельков

| Библиотека | Зачем | Лицензия |
|---|---|---|
| Bouncy Castle `bcprov-jdk18on` | шифрование и подписи протоколов кошельков, проверка адресов | Bouncy Castle Licence (MIT) |
| ZXing `core` | рисует QR-код подключения, читает QR-код адреса | Apache License 2.0 |
| OkHttp | соединение с сервером WalletConnect | Apache License 2.0 |
| AndroidX CameraX | картинка камеры, в которой читается QR-код | Apache License 2.0 |

Подключение по WalletConnect написано в приложении по открытой спецификации протокола
(<https://github.com/WalletConnect/walletconnect-specs>), библиотека Reown в приложение не входит.
