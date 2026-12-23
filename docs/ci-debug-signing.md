# Постоянная подпись debug APK Coinfolio

GitHub Actions использует один и тот же ключ из GitHub Secrets. Проверка в конце
сборки сравнивает SHA‑1 и SHA‑256 итогового APK с сертификатом ключа. Если ключ
отсутствует, его отпечаток изменился или подпись APK не совпала, артефакт не
публикуется. Локальная сборка Android Studio сохраняет свой прежний способ подписи.

## 1. Подготовьте ключ в Windows

Если у вас сохранился закрытый ключ с нужным отпечатком, используйте его. Из
старого APK можно получить только публичный сертификат. Ключ, созданный на
временной машине GitHub Actions, в опубликованном артефакте не хранится.

Для нового ключа откройте PowerShell. Нужен `keytool` из JDK.

```powershell
$dir = Join-Path $env:LOCALAPPDATA 'CoinfolioSigning'
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$key = Join-Path $dir 'coinfolio-debug.p12'
if (Test-Path -LiteralPath $key) { throw 'Ключ уже существует. Не перезаписывайте его.' }

keytool -genkeypair -keystore "$key" -storetype PKCS12 -alias androiddebugkey `
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Coinfolio CI Debug"
if ($LASTEXITCODE -ne 0) { throw 'Не удалось создать ключ.' }

keytool -list -v -keystore "$key" -storetype PKCS12 -alias androiddebugkey
```

При создании задайте длинный уникальный пароль. Храните резервную копию файла
ключа вне репозитория, а пароль — в менеджере паролей. Base64 переводит файл в
текст, поэтому такую копию нужно беречь так же, как файл ключа.

Если исходный ключ уже есть в JKS или использует другое имя записи, его можно
скопировать в PKCS#12 без изменения сертификата. Вместо создания нового ключа
укажите исходный файл и имя записи. Путь назначения должен быть свободен.

```powershell
$source = 'C:\путь\к\исходному.keystore'
$sourceAlias = 'androiddebugkey'
if (Test-Path -LiteralPath $key) { throw 'Файл назначения уже существует.' }
keytool -importkeystore -srckeystore "$source" -srcalias "$sourceAlias" `
  -destkeystore "$key" -deststoretype PKCS12 -destalias androiddebugkey
if ($LASTEXITCODE -ne 0) { throw 'Не удалось импортировать ключ.' }
keytool -list -v -keystore "$key" -storetype PKCS12 -alias androiddebugkey
```

Сверьте отпечатки после импорта с нужным сертификатом. Если они отличаются,
для установленного APK это другой ключ.

## 2. Добавьте отпечатки в Firebase

Откройте настройки вашего проекта Firebase. В разделе «Ваши приложения»
выберите Android-приложение `com.coinfolio.portfolio`. Через «Добавить
отпечаток» добавьте SHA‑1 и SHA‑256, которые показал `keytool`. Скачайте
свежий `google-services.json` именно для этого приложения.

## 3. Настройте GitHub Actions

Откройте в репозитории **Settings → Secrets and variables → Actions**.

| Вкладка | Имя | Что записать |
| --- | --- | --- |
| Secrets | `COINFOLIO_DEBUG_KEYSTORE_BASE64` | Файл `coinfolio-debug.p12` в Base64 |
| Secrets | `COINFOLIO_DEBUG_KEYSTORE_PASSWORD` | Пароль PKCS#12 |
| Secrets | `COINFOLIO_GOOGLE_SERVICES_JSON_BASE64` | Свежий `google-services.json` в Base64. Обновите существующий секрет |
| Variables | `COINFOLIO_DEBUG_CERT_SHA256` | Публичный SHA‑256 сертификата из `keytool`. Двоеточия допустимы |

Если установлен GitHub CLI, залогиньтесь в нём через `gh auth login`, затем
выполните команды в том же PowerShell. Исправьте путь к скачанному JSON при
необходимости.

```powershell
$repo = 'ant2li1440/Coinfolio'
$firebase = Join-Path $env:USERPROFILE 'Downloads\google-services.json'
$fingerprint = Read-Host 'SHA-256 сертификата из вывода keytool'

[Convert]::ToBase64String([IO.File]::ReadAllBytes($key)) |
  gh secret set COINFOLIO_DEBUG_KEYSTORE_BASE64 --repo $repo
if ($LASTEXITCODE -ne 0) { throw 'Не удалось записать файл ключа в GitHub Secrets.' }

$password = Read-Host 'Пароль PKCS#12' -AsSecureString
try {
  [Net.NetworkCredential]::new('', $password).Password |
    gh secret set COINFOLIO_DEBUG_KEYSTORE_PASSWORD --repo $repo
  if ($LASTEXITCODE -ne 0) { throw 'Не удалось записать пароль в GitHub Secrets.' }
} finally {
  $password.Dispose()
  Remove-Variable password
}

[Convert]::ToBase64String([IO.File]::ReadAllBytes($firebase)) |
  gh secret set COINFOLIO_GOOGLE_SERVICES_JSON_BASE64 --repo $repo
if ($LASTEXITCODE -ne 0) { throw 'Не удалось обновить конфигурацию Firebase в GitHub Secrets.' }

gh variable set COINFOLIO_DEBUG_CERT_SHA256 --repo $repo --body "$fingerprint"
if ($LASTEXITCODE -ne 0) { throw 'Не удалось записать публичный отпечаток в GitHub Variables.' }
```

Без GitHub CLI можно создать эти записи через интерфейс GitHub. Чтобы не
печатать Base64 в терминал, скопируйте нужный файл в буфер обмена как текст.
Вставьте значение в поле соответствующего секрета, затем очистите буфер.

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes($key)) | Set-Clipboard
# Вставьте в COINFOLIO_DEBUG_KEYSTORE_BASE64, затем:
Set-Clipboard -Value ''

$firebase = Join-Path $env:USERPROFILE 'Downloads\google-services.json'
[Convert]::ToBase64String([IO.File]::ReadAllBytes($firebase)) | Set-Clipboard
# Вставьте в COINFOLIO_GOOGLE_SERVICES_JSON_BASE64, затем:
Set-Clipboard -Value ''
```

## 4. Проверьте сборку ветки до слияния

В GitHub откройте **Actions → Android debug APK → Run workflow**. Выберите
ветку PR с исправлением подписи. После сборки в **Summary** появятся SHA‑1 и
SHA‑256 итогового APK. Сверьте их с Firebase. Установите ту же сборку на
тестовый телефон и проверьте вход через Google.

Android разрешает установку обновления поверх старого APK только с той же
подписью. Если пришлось создать новый ключ, используйте для первой проверки
другой телефон или эмулятор. Перед любой переустановкой на основном телефоне
сохраните экспорт портфеля и проверьте синхронизацию.

## 5. Что CI делает сам при новом ключе

Проверка на эмуляторе ставит версию 2.0.9, а поверх неё текущую сборку: так
проверяется, что данные старой версии читаются после обновления. Обе сборки
должны быть подписаны одним ключом, поэтому 2.0.9 собирается в том же запуске
из своего закреплённого коммита ключом из GitHub Secrets.

Собранная 2.0.9 хранится между запусками под именем, в которое входит
`COINFOLIO_DEBUG_CERT_SHA256`. После смены ключа первый запуск собирает её
заново и идёт на несколько минут дольше; менять в репозитории ничего не нужно.
Перед запуском эмулятора `.github/scripts/check-one-signer.sh` сверяет подпись
2.0.9, текущей сборки, её тестов и release-сборки с этим отпечатком и
останавливает проверку с понятным сообщением, если хоть одна подписана иначе.
