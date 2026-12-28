# Выпуск Coinfolio: ключ, GitHub Actions и Google Play

Для Google Play приложение собрано под Android 16 (API 36): с 31 августа 2026 года новые приложения с более старым
`targetSdk` не принимаются ([правило](https://developer.android.com/google/play/requirements/target-sdk)). Что нужно для
iPhone — [ios.md](ios.md), для сайта — [web.md](web.md).

Сборку выпуска делает workflow **Release** (`.github/workflows/release.yml`,
скрипт `.github/scripts/build-release.sh`). Он собирает AAB для Google Play и
APK для установки, подписывает оба ключом выпуска из GitHub Secrets, сверяет
подпись с отпечатком и номер сборки, а затем, если задан ключ Google Play,
отправляет AAB во внутреннее тестирование.

- **Когда запускается:** тег `v*` (например, `v3.3.0`) или вручную: **Actions →
  Release → Run workflow**, режим `publish`.
- **Номер сборки (versionCode):** `35 + номер запуска workflow`. Каждый новый
  запуск даёт номер больше прежнего; Google Play требует именно этого.
  Название версии (`versionName`) по-прежнему задаётся в `app/build.gradle`.
- **Проверка без секретов:** PR, который меняет сборку, запускает тот же
  workflow в режиме `check`. Он подписывает сборку одноразовым ключом,
  созданным на время запуска, ничего не отправляет и не сохраняет артефакты.

Workflow **Android debug APK** не меняется: пока ключа выпуска нет, его APK
подписан прежним ключом.

## 1. Создайте ключ выпуска

Ключ один для Google Play и для APK из GitHub. Потерянный ключ не
восстанавливается: обновления, подписанные другим ключом, Android не
установит поверх старых. Храните резервную копию файла вне репозитория, а
пароль — в менеджере паролей.

Откройте PowerShell (нужен `keytool` из JDK):

```powershell
$dir = Join-Path $env:LOCALAPPDATA 'CoinfolioSigning'
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$key = Join-Path $dir 'coinfolio-release.p12'
if (Test-Path -LiteralPath $key) { throw 'Ключ уже существует. Не перезаписывайте его.' }

keytool -genkeypair -keystore "$key" -storetype PKCS12 -alias coinfolio `
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Coinfolio"
if ($LASTEXITCODE -ne 0) { throw 'Не удалось создать ключ.' }

keytool -list -v -keystore "$key" -storetype PKCS12 -alias coinfolio
```

В PKCS#12 пароль файла и пароль ключа совпадают. Последняя команда покажет
отпечатки SHA‑1 и SHA‑256.

## 2. Добавьте отпечатки в Firebase

Без этого вход через Google в подписанной сборке не работает. В настройках
проекта Firebase выберите Android-приложение `com.coinfolio.portfolio` и через
«Добавить отпечаток» добавьте SHA‑1 и SHA‑256 нового ключа. Прежние отпечатки
не удаляйте, пока все не перешли на новую сборку. Скачайте свежий
`google-services.json` и обновите секрет `COINFOLIO_GOOGLE_SERVICES_JSON_BASE64`
(как в [ci-debug-signing.md](ci-debug-signing.md)).

## 3. Добавьте секреты и переменные GitHub

**Settings → Secrets and variables → Actions**:

| Вкладка | Имя | Что записать |
| --- | --- | --- |
| Secrets | `COINFOLIO_RELEASE_KEYSTORE_BASE64` | Файл `coinfolio-release.p12` в Base64 |
| Secrets | `COINFOLIO_RELEASE_KEYSTORE_PASSWORD` | Пароль PKCS#12 |
| Secrets | `COINFOLIO_RELEASE_KEY_ALIAS` | `coinfolio` |
| Secrets | `COINFOLIO_RELEASE_KEY_PASSWORD` | Тот же пароль |
| Variables | `COINFOLIO_RELEASE_CERT_SHA256` | SHA‑256 сертификата из `keytool`. Двоеточия допустимы |
| Secrets | `COINFOLIO_PLAY_SERVICE_ACCOUNT_JSON` | Позже, шаг 6: JSON-ключ сервисного аккаунта как есть, без Base64 |
| Variables | `COINFOLIO_PLAY_RELEASE_STATUS` | Позже, шаг 6: `draft`, пока приложение не прошло первую проверку Google Play |

С GitHub CLI (после `gh auth login`), в том же PowerShell:

```powershell
$repo = 'ant2li1440/Coinfolio'
$fingerprint = Read-Host 'SHA-256 сертификата из вывода keytool'

[Convert]::ToBase64String([IO.File]::ReadAllBytes($key)) |
  gh secret set COINFOLIO_RELEASE_KEYSTORE_BASE64 --repo $repo
if ($LASTEXITCODE -ne 0) { throw 'Не удалось записать файл ключа.' }

$password = Read-Host 'Пароль PKCS#12' -AsSecureString
try {
  $plain = [Net.NetworkCredential]::new('', $password).Password
  $plain | gh secret set COINFOLIO_RELEASE_KEYSTORE_PASSWORD --repo $repo
  if ($LASTEXITCODE -ne 0) { throw 'Не удалось записать пароль.' }
  $plain | gh secret set COINFOLIO_RELEASE_KEY_PASSWORD --repo $repo
  if ($LASTEXITCODE -ne 0) { throw 'Не удалось записать пароль ключа.' }
} finally {
  $password.Dispose()
  Remove-Variable password, plain -ErrorAction SilentlyContinue
}

'coinfolio' | gh secret set COINFOLIO_RELEASE_KEY_ALIAS --repo $repo
gh variable set COINFOLIO_RELEASE_CERT_SHA256 --repo $repo --body "$fingerprint"
```

## 4. Соберите первый выпуск

**Actions → Release → Run workflow**, ветка `main`, режим `publish`. Скрипт
остановится с понятной ошибкой, если секрета нет или отпечаток ключа не
совпадает. В **Summary** запуска будут номер сборки и SHA‑256 подписи. В
артефактах:

- `coinfolio-release-signed` — APK для установки;
- `coinfolio-play-bundle` — AAB для Google Play;
- `coinfolio-release-signed-mapping` — карта R8, чтобы читать отчёты о сбоях.

## 5. Один раз переустановите приложение

Новая подпись не ставится поверх старой: Android попросит удалить прежнюю
версию. Перед этим на каждом телефоне:

1. «Настройки» → экспорт портфеля в JSON. Сохраните файл вне телефона.
2. Убедитесь, что покупки синхронизированы с облаком (вход выполнен).
3. Удалите старую версию и установите APK из `coinfolio-release-signed`.
4. Войдите тем же аккаунтом: покупки из облака вернутся. Если чего-то нет —
   импортируйте сохранённый JSON (форматы v1, v2 и v3 читаются).

Вместе со старой версией удаляется то, что хранилось только на телефоне:
ключи бирж, адреса кошельков, настройки, локальные резервные копии и история
стоимости. Ключи бирж и адреса добавьте заново.

## 6. Google Play

1. Зарегистрируйте аккаунт разработчика в Play Console и создайте приложение
   `com.coinfolio.portfolio`. Тексты и картинки карточки —
   [store-listing.md](store-listing.md), ответы для форм о данных и финансах — [data-safety.md](data-safety.md),
   политика конфиденциальности — страница `site/privacy.html` на GitHub Pages.
2. **Подпись приложений Google Play.** Чтобы APK из GitHub и версия из Google
   Play имели одну подпись, при настройке подписи выберите вариант со своим
   ключом (экспорт из Java keystore) и загрузите ключ из шага 1 по инструкции
   Play Console (инструмент PEPK). Если оставить ключ, созданный Google,
   версии из Play и из GitHub не обновляют друг друга.
3. Первый AAB загрузите вручную: **Тестирование → Внутреннее тестирование →
   Создать выпуск**, файл из артефакта `coinfolio-play-bundle`. Через API
   Google Play принимает выпуски только после этого.
4. **Сервисный аккаунт.** В Google Cloud (тот же проект или новый) включите
   Google Play Android Developer API, создайте сервисный аккаунт и JSON-ключ к
   нему. В Play Console: **Пользователи и разрешения → Пригласить** адрес
   сервисного аккаунта, доступ к Coinfolio с правом выпускать в тестовые
   версии.
5. Запишите JSON в секрет `COINFOLIO_PLAY_SERVICE_ACCOUNT_JSON`, а переменную
   `COINFOLIO_PLAY_RELEASE_STATUS` — `draft`, пока приложение ни разу не
   публиковалось (Google Play не принимает другие выпуски для такого
   приложения). После первой проверки удалите переменную: выпуск станет
   доступен тестерам сразу.

Дальше каждый тег `v*` отправляет AAB во внутреннее тестирование.

## 7. Закрытое тестирование

Для новых личных аккаунтов разработчика Google Play открывает публикацию для всех только после закрытого теста: не
меньше 12 тестеров, непрерывно участвующих 14 дней ([правила
Google](https://support.google.com/googleplay/android-developer/answer/14151465)). Перенесите проверенный внутренний
выпуск в закрытый тест (**Тестирование → Закрытое тестирование**), добавьте список адресов тестеров и отправьте им
ссылку на подключение. Отзывы тестеры отправляют письмом из приложения: «Настройки» → «Отзыв и предложения».
