# Inspecto · android

Android-приложение информационной системы Inspecto — основной клиент для проведения осмотра на объекте: объекты и помещения, чек-листы, дефекты с фотографиями, черновики без сети.

Архитектура, контракты API и стандарты — в репозитории [`platform`](https://github.com/inspecto-system/platform): правила качества — `docs/CODE_QUALITY.md`, план задач — `docs/TASKS.md`.

## Технологии

Kotlin 2.4, Jetpack Compose (Material 3), Navigation Compose, Hilt, Retrofit + OkHttp + kotlinx.serialization; `minSdk` 26, `targetSdk` 37. Клиент API генерируется openapi-generator из копии контракта в `api/` (тег указан в `api/README.md`).

## Сборка и запуск

Нужны Android Studio (или Android SDK с платформой 37) и JDK 21 — Gradle запускается на Java 21 (`gradle/gradle-daemon-jvm.properties`).

```bash
./gradlew assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug    # установка на запущенный эмулятор
```

По умолчанию debug-сборка обращается к core-service по `http://10.0.2.2:8081/api/v1/` с эмулятора. Release-сборка рассчитана на HTTPS. Адреса сервисов задаются параметрами `inspecto.apiBaseUrl`, `inspecto.mediaBaseUrl` и `inspecto.reportBaseUrl`.

Для работы с сервером нужен запущенный core-service (см. README в `core-service`). На Android 17+ приложение при первом запуске запрашивает разрешение на доступ к локальной сети (`ACCESS_LOCAL_NETWORK`): сервер работает на компьютере владельца в локальной сети.

### Установка на телефон по USB

Поднимите стек [`platform/deploy`](https://github.com/inspecto-system/platform/tree/main/deploy) с профилем `apps`. Совместимый телефон работает на Android 8.0 или новее. Включите отладку по USB, подключите телефон кабелем передачи данных, разблокируйте экран и подтвердите подключение.

Из папки `android` на Windows соберите APK, установите его и настройте соединение с сервисами на ПК. Команды `adb` берутся из каталога `platform-tools` в Android SDK.

```powershell
.\gradlew.bat assembleDebug '-Pinspecto.usb=true'
adb -d install -r app/build/outputs/apk/debug/app-debug.apk
adb -d reverse tcp:8081 tcp:8081
adb -d reverse tcp:8082 tcp:8082
adb -d reverse tcp:8083 tcp:8083
```

У USB-сборки пакет `dev.inspecto.android.usb` и отдельные данные приложения на телефоне. core, media и report доступны ей через `127.0.0.1` с переадресацией по USB. Для работы должны оставаться включены ПК и локальный стек. После переподключения кабеля выполните три команды `adb reverse` снова.

### Установка на телефон по Wi-Fi

Запустите [локальный HTTPS-вход](https://github.com/inspecto-system/platform/tree/main/deploy#android-по-wi-fi) и подготовьте каталог `android-res`. На Windows из папки `android` соберите APK с адресом ПК и открытым сертификатом этого входа. Пример:

```powershell
$lanIp = '192.168.1.65'
$lanResources = (Resolve-Path "../platform/deploy/lan-local/$lanIp/android-res").Path
.\gradlew.bat assembleLan "-Pinspecto.lanApi=https://${lanIp}:9443/api/v1/" "-Pinspecto.lanResources=$lanResources"
adb -d install -r app/build/outputs/apk/lan/app-lan.apk
```

У сборки `lan` отдельный пакет `dev.inspecto.android.lan` и название **Inspecto Wi-Fi** на телефоне. После установки телефон обращается к ПК по Wi-Fi. Для работы оставьте ПК и стенд включёнными и держите оба устройства в одной локальной сети. При смене IP компьютера соберите APK для нового адреса. Команда установки через `adb` требует отладки по USB.

## Проверки качества

```bash
# форматирование
./gradlew ktlintFormat
# то же, что CI
./gradlew ktlintCheck detekt lintDebug testDebugUnitTest koverVerify assembleDebug
# Android Keystore и файловое хранилище — на запущенном эмуляторе или телефоне
./gradlew connectedDebugAndroidTest
```

CI: `.github/workflows/ci.yml` → общий workflow `platform/.github/workflows/android.yml`, плюс Gitleaks, Dependency Review и CodeQL. Отчёты: `app/build/reports/`.

### Сквозная проверка осмотра на эмуляторе (T-701)

Подними стенд `platform/deploy/compose.dev.yaml` с профилем `apps`. Запусти эмулятор API 37 и выйди из Inspecto, если на нём открыта другая сессия. Тест регистрирует отдельный аккаунт, создаёт объект и два осмотра, отправляет фото, скачивает PDF и проверяет, что дефект отображается как устранённый. Фото создаётся тестом, а приложение получает его через обычный результат камеры. Открытие внешней PDF-программы заменено проверкой скачанного файла.

```bash
./gradlew assembleDebug assembleDebugAndroidTest
adb -e install -r app/build/outputs/apk/debug/app-debug.apk
adb -e install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -e shell am instrument -w \
  -e class dev.inspecto.android.feature.inspection.LiveInspectionTest \
  -e inspectoLive true dev.inspecto.android.test/androidx.test.runner.AndroidJUnitRunner
```

Ожидаемый результат — `OK (1 test)`. Параметр `inspectoLive` включает обращение к реальным сервисам. После прогона тест удаляет созданный аккаунт.

## Структура

```text
api/                 копия контракта OpenAPI и исключения генератора
config/detekt/       дополнения к правилам detekt
app/src/main/kotlin  код (dev.inspecto.android): core, feature, ui
app/src/test/kotlin  unit-тесты (JUnit 5) и UI-тесты Compose на JVM (Robolectric)
```
