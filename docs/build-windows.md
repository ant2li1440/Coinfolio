# Сборка на Windows

Нужно: JDK 17+ (например, из Android Studio) и Android SDK (platform 35, build-tools 34).

1. Скопируйте `google-services.json` своего проекта Firebase в папку `app\` проекта.
2. Укажите SDK в `local.properties`, например:
   `sdk.dir=C\:\\Users\\<имя>\\AppData\\Local\\Android\\Sdk`
3. В PowerShell или cmd в папке проекта:

```bat
gradlew.bat assembleDebug
gradlew.bat testDebugUnitTest
```

APK появится в `app\build\outputs\apk\debug\app-debug.apk`.

Прежний скрипт `build-windows.ps1` (собственная загрузка Gradle в `.tools\`) больше не нужен:
стандартный `gradlew.bat` сам скачивает Gradle 8.10.2 и проверяет его контрольную сумму
(`distributionSha256Sum` в `gradle/wrapper/gradle-wrapper.properties`).
Старые инструкции с путём `C:\Coinfolio\coinfolio-android` относились к ручному обновлению
исходников скриптами и больше не применяются: проект собирается из клона репозитория.
