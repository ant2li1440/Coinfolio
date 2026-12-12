# Прокси цен

Cloudflare Worker, который приложение спрашивает о ценах раньше, чем CoinGecko. Сам Worker спрашивает
CoinGecko о монете не чаще раза в минуту, сколько бы телефонов ни спрашивали. Приложение спрашивает его,
только если сборке дан его адрес (см. «Как подключить приложение»); иначе — CoinGecko само, как раньше.

## Что отвечает

`GET /v1/markets?ids=bitcoin,ethereum` — то же, что `/coins/markets?vs_currency=usd` у CoinGecko:
список строк в порядке запроса, только поля, которые читает приложение (`id`, `current_price`,
`market_cap_rank`, `price_change_percentage_24h`, `last_updated`, `image`).

- Монеты, которой CoinGecko не знает, в ответе нет — цена не придумывается.
- Не больше 250 монет за запрос; id — как в приложении (`[a-z0-9][a-z0-9._-]{0,127}`). Иначе — 400.
- Если CoinGecko ответил ошибкой или чем-то непонятным — 502, а не часть списка: приложение тогда
  спросит CoinGecko само и свои запасные источники.
- Строка монеты хранится 60 секунд; монеты без хранимой строки спрашиваются у CoinGecko одним запросом.

## Кому отвечает

Только приложению Coinfolio: в заголовке `X-Firebase-AppCheck` должен быть токен Firebase App Check
проекта, номер которого задан Worker'у (`FIREBASE_PROJECT_NUMBER`). Токен проверяется так, как
описано в [документации Firebase](https://firebase.google.com/docs/app-check/custom-resource-backend):

- подпись RS256 одним из ключей, которые Firebase публикует по адресу
  `https://firebaseappcheck.googleapis.com/v1/jwks`;
- `iss` — `https://firebaseappcheck.googleapis.com/<номер проекта>`, в `aud` есть
  `projects/<номер проекта>`, `sub` (приложение) не пустой, срок (`exp`) не истёк.

Ключи Firebase хранятся в памяти экземпляра не дольше 6 часов (так просит Firebase) и
запрашиваются не чаще раза в минуту, что бы ни приходило.

| Ответ | Когда |
|---|---|
| 401 `app-check` | токена нет или он не годится — Worker больше ничего не делает и CoinGecko не спрашивает |
| 503 `app-check-keys` | ключи Firebase получить не удалось — токен нечем проверить |
| 503 `app-check-unset` | Worker'у не задан номер проекта — он не отвечает никому |

## Где хранятся цены

- В памяти экземпляра Worker — работает всегда, но общая только для запросов, которые попали
  в этот экземпляр.
- В Cache API площадки Cloudflare — общая для всех экземпляров площадки, но **только если Worker
  работает на своём домене или маршруте**. На адресе `*.workers.dev` Cache API ничего не хранит
  ([документация Cloudflare](https://developers.cloudflare.com/workers/runtime-apis/cache/)).

## Проверка

Нужен только Node 22, зависимостей нет:

```
cd proxy
node --test
```

Тесты подменяют CoinGecko, Cache API, список ключей Firebase и часы, а токены App Check
подписывают ключами, созданными в самих тестах; сеть не нужна. В CI это задание `price-proxy`.

## Как опубликовать

1. Аккаунт Cloudflare. На бесплатном плане — 100 000 запросов в день на все Worker аккаунта
   ([лимиты Cloudflare](https://developers.cloudflare.com/workers/platform/limits/)); если приложение
   обновляет цены раз в минуту, этого хватит примерно на 70 телефонов, открытых круглые сутки.
2. `cd proxy && npx wrangler login && npx wrangler deploy`.
3. Номер проекта Firebase: `npx wrangler secret put FIREBASE_PROJECT_NUMBER`. Он есть в консоли
   Firebase (Настройки проекта → Общие → «Номер проекта») и в `app/google-services.json`
   (`project_info.project_number`). Без него Worker не отвечает никому. Хранится в Cloudflare, как
   и ключ CoinGecko, в git не попадает.
4. По желанию — ключ CoinGecko Demo: `npx wrangler secret put COINGECKO_API_KEY`. Ключ хранится в
   Cloudflare и в git не попадает.
5. По желанию — свой домен на Cloudflare (строка `routes` в `wrangler.toml`), чтобы работал Cache API.

## Как подключить приложение

1. App Check в консоли Firebase (делает владелец проекта): App Check → приложение Android →
   Play Integrity, с SHA-256 ключа, которым подписываются APK (переменная `COINFOLIO_DEBUG_CERT_SHA256`).
   Приложение ставится не из Google Play, поэтому в дополнительных настройках Play Integrity нужно
   выбрать распространение вне Google Play — тогда проверяется целостность устройства, а не то, что
   приложение скачано из Play ([документация Firebase](https://firebase.google.com/docs/app-check/android/play-integrity-provider)).
   Принудительную проверку App Check для Firestore и Authentication включать не нужно.
2. Адрес Worker'а — переменная репозитория `PRICE_PROXY_URL` (Settings → Secrets and variables →
   Actions → Variables), например `https://coinfolio-price-proxy.<ваш-поддомен>.workers.dev`. CI
   передаёт её сборке; локально — переменная окружения `PRICE_PROXY_URL` или свойство Gradle
   `coinfolio.priceProxyUrl`. Сборка с адресом не `https://…` останавливается.

Сборка с адресом спрашивает цены сначала у Worker'а, с токеном App Check. Если токена нет или Worker
ответил ошибкой — приложение спрашивает CoinGecko само, затем Coinbase, Binance и OKX. Цены от
Worker'а — это ответ CoinGecko, поэтому в приложении их источник — CoinGecko, а время котировки —
`last_updated`.

Виджет и ежедневная сводка обновляются при закрытом приложении (WorkManager) и спрашивают те же
источники в том же порядке. Изменение цены за сутки они берут у того источника, который дал цену;
у цены с Binance или OKX изменения нет, и такая монета в изменение за сутки не входит.
Coinbase считает «сутки» целыми часами: изменение у него — от начала часа, начавшегося 23 часа назад,
то есть за 23–24 часа, а не ровно за 24.

## Чего ещё нет

- Защиты от повторного использования токена (одноразовых токенов): токен годится до конца своего
  срока, кто бы его ни прислал.
- Курсы валют (`/simple/price`) через Worker не идут.
