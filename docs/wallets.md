# Подключение кошельков

Coinfolio только смотрит: узнаёт у приложения кошелька **публичные адреса или публичные ключи счетов** и читает остатки
у узлов сетей. Подписей, разрешений на операции, seed-фраз и приватных ключей приложение не просит.

## Как подключается каждый кошелёк

| Кошелёк | Способ | Что передаёт приложение кошелька |
|---|---|---|
| MetaMask, Trust Wallet, Ledger, Tangem | WalletConnect: ссылка или QR-код | адреса сетей EVM, а если такие счета есть и кошелёк их показывает — Solana и Tron |
| Rabby | WalletConnect: QR-код или скопированная ссылка | адреса сетей EVM |
| BitBox | WalletConnect: QR-код или скопированная ссылка | адреса сетей EVM; Bitcoin добавляется вручную |
| Phantom | официальная ссылка «connect» | адрес Solana |
| Tonkeeper | TON Connect: ссылка или QR-код | адрес TON |
| SafePal, OKX Wallet | TON Connect: ссылка или QR-код | адрес TON; остальные сети — вручную |
| Trezor | ссылка Trezor Connect в Trezor Suite | публичные ключи первых счетов Bitcoin и Litecoin, адрес Ethereum |
| Exodus, Coinbase Wallet, Keystone и другие | вручную | — |

Вручную добавляется публичный адрес любой поддержанной сети, а для Bitcoin и Litecoin — ещё и ключ счёта (xpub, ypub,
zpub, дескриптор).

## Что нужно для WalletConnect

Сервер WalletConnect пускает только приложения с собственным номером проекта (Project ID).

1. Создайте проект на <https://dashboard.walletconnect.com> (бесплатный тариф ограничен 500 подключившимися
   пользователями в месяц).
2. Разрешите в настройках проекта Android-приложение `com.coinfolio.portfolio`.
3. Запишите Project ID (32 знака) в переменную репозитория `WALLETCONNECT_PROJECT_ID` (Settings → Secrets and variables →
   Actions → Variables). CI передаёт его сборке; локально — переменная окружения `WALLETCONNECT_PROJECT_ID` или свойство
   Gradle `coinfolio.walletConnectProject`.

Project ID — не секрет: он виден в каждом приложении с WalletConnect. Сборка без него работает как раньше: эти кошельки
добавляются по адресу, а кнопок WalletConnect нет.

## Чьи серверы видят подключение

- WalletConnect: `relay.walletconnect.org`. Сообщения зашифрованы между Coinfolio и кошельком.
- TON Connect: сервер самого кошелька (`bridge.tonapi.io`, `ton-bridge.safepal.com`, `web3.okx.com`). Сообщения тоже
  зашифрованы.
- Phantom и Trezor Suite отвечают ссылкой внутри телефона. Ответ Trezor Suite не зашифрован, поэтому Coinfolio не
  спрашивает его, если ссылки `coinfolio://` открывает ещё какое-то приложение.

Подключение закрывается сразу после получения адресов.

## Откуда берутся последние операции

Страница кошелька спрашивает последние операции у тех же публичных сервисов, что и остатки, без ключей и только пока она
открыта. Сервисы отдают их для Bitcoin, Litecoin, Dogecoin, Solana, Tron, XRP Ledger, TON, Cardano и Sui.

Для сетей EVM, Aptos и Starknet бесплатного источника без ключа нет, а ключ счёта потребовал бы отдельного вопроса о
каждом его адресе. Там показаны изменения остатка, которые заметило приложение (`WalletHistories`).
