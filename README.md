# Coinfolio

**Честный учёт себестоимости для долгосрочного инвестора: реальные вложения с комиссиями,
приватно, без обязательного подключения кошельков.**

Android-приложение для личного учёта криптопортфеля: покупки с фактическими вложениями
(с комиссиями), продажи, обмены, начисления, честный расчёт прибыли и истории стоимости.
Всё можно вести вручную или импортом CSV; биржи и адреса кошельков подключаются по желанию
и только для просмотра. Данные хранятся в вашем аккаунте Firebase (Google-вход); ключи бирж —
только на телефоне.

Для кого: для того, кто покупает надолго и хочет знать, сколько на самом деле вложил и
заработал, — а не для трейдера, которому нужны сделки и графики в реальном времени.
Тексты для карточки в Google Play — в [docs/store-listing.md](docs/store-listing.md).

Текущая версия — **3.2.2** (versionCode 35), пакет `com.coinfolio.portfolio`.
История изменений — в [CHANGELOG.md](CHANGELOG.md).

## Скриншоты

| Главная (светлая) | Главная (тёмная) | Аналитика | Монета |
|---|---|---|---|
| ![](docs/screenshots/home-light.png) | ![](docs/screenshots/home-dark.png) | ![](docs/screenshots/analytics-light.png) | ![](docs/screenshots/coin-dark.png) |

Скриншоты сняты тестовым стендом (`ScreensVisualTest`) на тестовых данных, не на реальном портфеле.

## Возможности

- Покупки: количество, цена, дата и **фактически вложенная сумма** отдельно от цены × количества;
  в долларах или в валюте сделки (ещё 44 валюты) с курсом к доллару на дату.
- Операции с остатком: комиссии в монетах, корректировки, продажи (по средней цене), обмены,
  начисления (стейкинг, аирдропы).
- Расчёты: средняя цена покупки, безубыточность, реализованная и нереализованная прибыль,
  доходность вложенных денег и доходность портфеля без учёта докупок (TWR).
- Текущие цены: свой прокси (если его адрес задан при сборке; цены в нём хранятся минуту), без него или при его сбое —
  CoinGecko; монеты, оставшиеся без цены, — Coinbase, Binance, OKX. У цен виден источник и время;
  монета без цены не входит в стоимость.
- История стоимости и прибыли за 24 ч · 7 д · 1 м · 1 г · всё время по рыночным ценам
  (Binance, Coinbase, CoinGecko); пропуски цен показываются, а не придумываются.
- Несколько портфелей с архивом и общий итог всех портфелей, «Проданные монеты»,
  «Другие активы» (наличные, вклады).
- Аналитика: распределение, вклад монет в результат, шаблонный «Анализ портфеля».
- Реализованная прибыль за календарный год (FIFO, LIFO или по средней), выгрузка в CSV и Excel.
- Импорт сделок из CSV: перед импортом видно, что добавится и что пропущено; уже записанное не дублируется.
- Подключение Binance, OKX, Bybit, Coinbase и Kraken **только для чтения** (ключи зашифрованы
  Android Keystore).
- Кошельки **только для просмотра**: через приложение кошелька или по публичному адресу, с добавлением в портфель по
  желанию. Какие кошельки и как — в [docs/wallets.md](docs/wallets.md).
- Уведомления: цена монеты выше или ниже порога, движение за 24 ч, просадка портфеля от пика.
- Ежедневная сводка, виджет, валюта отображения (USD, BTC и 44 валюты; местная — сразу после USD и BTC),
  русский и английский языки.
- Резервные копии: JSON (импорт/экспорт), копия под паролем (Argon2id, AES-256-GCM), локальные версии, экспорт в Excel (.xlsx).

## Сборка

Нужно: JDK 17+, Android SDK (platform 36, build-tools 36). Gradle скачивается wrapper'ом.

1. Положите `google-services.json` своего проекта Firebase в `app/` (файл не хранится в git).
2. Укажите путь к SDK в `local.properties` (`sdk.dir=...`) или переменной `ANDROID_HOME`.
3. Соберите:

```sh
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # не отладочная сборка; без ключа CI получится неподписанной
```

На Windows — `gradlew.bat` с теми же задачами, подробнее в [docs/build-windows.md](docs/build-windows.md).
Безопасность: что и как защищено, чего защита не делает — [docs/security.md](docs/security.md).
Подпись сборок в GitHub Actions — [docs/ci-debug-signing.md](docs/ci-debug-signing.md).
Выпуск: ключ выпуска, номер сборки и выкладка в Google Play — [docs/release.md](docs/release.md).
Правила Firestore — [firebase/](firebase/).

## Тесты

```sh
./gradlew testDebugUnitTest            # unit-тесты (JUnit, Robolectric)
./gradlew connectedDebugAndroidTest    # тесты на устройстве или эмуляторе
./gradlew ktlintCheck detektCheck      # стиль и статический анализ Kotlin-кода
```

Замечания ktlint и detekt, которые уже были в коде на момент подключения, перечислены в
`app/config/ktlint-baseline.xml` и `app/config/detekt-baseline.xml`; любое новое замечание
останавливает сборку. Правила стиля — в `.editorconfig` и `app/config/detekt.yml`.

Тестам Robolectric при первом запуске нужен доступ к Maven Central (они скачивают Android-jar).
Без сети можно указать заранее скачанные jar через `ROBOLECTRIC_DEPS_DIR`.
CI (`.github/workflows/android-debug.yml`) запускает ktlint, detekt и unit-тесты, собирает подписанные APK и
прогоняет эмуляторные тесты, включая обновление поверх старой установленной версии.

## Архитектура

Сейчас это один модуль `app` и один пакет `com.coinfolio.portfolio`. Финансовые расчёты
вынесены в классы без Android-зависимостей и покрыты unit-тестами; интерфейс в основном
собирается из View в `MainActivity` (около 3700 строк), экран «Аналитика» — на Jetpack Compose.
Разделение на слои `ui / domain / data` запланировано.

```
com.coinfolio.portfolio
├─ расчёты (без Android)   Portfolio, PortfolioAnalytics, PerformanceSeries,
│                          HistoricalReconstruction, BalanceHistory, Insights, Formats
├─ данные                  CloudRepository (Firestore), CoinGeckoClient, BinanceHistoryClient,
│                          CoinbaseHistoricalPriceClient, HistoricalPriceClient, AutomaticHistory,
│                          HistoryQuoteStore, HistoricalQuoteCache, BalanceHistoryStore,
│                          LocalBackups, BackupJson, XlsxExport, Exchanges (Binance/OKX)
├─ интерфейс               MainActivity, AnalyticsScreen (Compose), PerformanceChartView,
│                          BottomBar (Compose), KitIconButton (Compose), AuroraMotion, LivingArt, NumberField
├─ оформление и язык       VogueTheme, AuroraTheme, AppLanguage, Texts (res/values, res/values-en)
└─ фоновые задачи          DailySummary (уведомление и виджет), CoinfolioApplication
```

## Лицензия

Лицензия пока не выбрана: файла LICENSE в репозитории нет, все права принадлежат автору.
