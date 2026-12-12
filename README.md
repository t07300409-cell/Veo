# Velo

**Velo** — нативное Android-приложение (Kotlin + Jetpack Compose, Material You) для
автоматического **бессерверного** доступа к YouTube и зарубежным нейросетям
(ChatGPT, Claude, Gemini и их API) без классического VPN-сервера и без аренды VPS.

## Как это работает

```
┌─────────────────────────── Телефон (ядро sing-box / libbox) ───────────────────────────┐
│                                                                                       │
│  TUN (VpnService, локально)                                                           │
│    │                                                                                  │
│    ├─ YouTube / видеосервисы ──► direct + tls_fragment (фрагментация ClientHello)     │
│    │      ► идёт напрямую через оператора, DPI не видит SNI целиком,                  │
│    │        QUIC намеренно отбрасывается (Google откатывается на TCP)                 │
│    │                                                                                  │
│    ├─ Нейросети, соцсети ──────► VLESS over WebSocket (uTLS + ECH)                    │
│    │      ► ваш собственный бесплатный Cloudflare Worker                              │
│    │        (Serverless Edge Proxy, 100 000 запросов/день на free-тарифе)             │
│    │                                                                                  │
│    ├─ Российские домены ──────► direct (DNS через локальный сервер)                   │
│    └─ Исключённые приложения ─► вообще не попадают в TUN (Per-App Split Tunneling)    │
│           банки, госуслуги, маркетплейсы, такси — по умолчанию уже в списке           │
└───────────────────────────────────────────────────────────────────────────────────────┘
```

Ключевые свойства:

- **Никакого внешнего VPN-сервера.** `VpnService` используется только локально:
  ядро [sing-box](https://github.com/SagerNet/sing-box) (libbox, gomobile-биндинги)
  целиком работает на телефоне.
- **Локальный DPI-обход для YouTube** — фрагментация TLS ClientHello
  (route-options `tls_fragment`) плюс блокировка QUIC, чтобы видео не замедляли.
- **Облачный мост для нейросетей** — VLESS over WebSocket на вашем собственном
  бесплатном Cloudflare Worker (скрипт `cloudflare/velo-bridge-worker.js`).
  uTLS имитирует отпечаток Chrome, опционально включается ECH (шифрование SNI).
- **Zero-config.** Пользователь не редактирует JSON: приложение генерирует конфиг
  само, ежедневно обновляет базы доменов (v2fly/domain-list-community) и умеет
  **разворачивать Worker на аккаунте Cloudflare в один клик** по API-токену.
- **Русский интерфейс Material You** (Compose M3, светлая/тёмная тема,
  динамические цвета), плитка быстрых настроек, уведомление со скоростью.

## Структура проекта

```
velo/
├── app/src/main/java/app/velo/
│   ├── VeloApp.kt                    # Application: каналы уведомлений, воркер обновлений
│   ├── MainActivity.kt               # Compose-навигация + диалог разрешения VPN
│   ├── core/
│   │   ├── ConfigBuilder.kt          # генератор JSON-конфига sing-box (правила, ECH, fragment)
│   │   ├── RulesRepository.kt        # ежедневная загрузка баз доменов (GitHub/CDN)
│   │   ├── DomainLists.kt            # встроенные офлайн-списки доменов
│   │   ├── BridgeProvisioner.kt      # мастер развёртывания Worker через Cloudflare API
│   │   ├── SettingsStore.kt          # DataStore-настройки
│   │   ├── PingTester.kt             # измерение задержки (TCP ping)
│   │   ├── SpeedFormat.kt            # форматирование скорости
│   │   └── AppCatalog.kt             # дефолтный список исключений
│   ├── bg/
│   │   ├── VeloVpnService.kt         # VpnService + CommandServer libbox + уведомление-статистика
│   │   ├── VeloPlatformInterface.kt  # openTun/protect/монитор сети для libbox 1.14.x
│   │   ├── DefaultNetworkMonitor.kt  # физическая сеть по умолчанию (без зацикливания)
│   │   ├── VpnController.kt          # состояние start/stop/reload для UI и плитки
│   │   └── VeloTileService.kt        # Quick Settings Tile
│   ├── work/RulesUpdateWorker.kt     # WorkManager: обновление баз раз в сутки
│   ├── ui/                           # Theme, Components, 4 экрана (весь текст на русском)
│   └── assets/velo-bridge-worker.js  # скрипт Worker для авто-развёртывания
├── cloudflare/velo-bridge-worker.js  # тот же скрипт для ручного развёртывания
├── .github/workflows/build-apk.yml   # CI: подписанный release-APK одним пушем
├── .github/workflows/build-libbox.yml# CI (резерв): сборка libbox.aar из исходников
└── gradle/…                          # Gradle 9.7, AGP 9.3.1, Kotlin 2.4.10
```

## Сборка APK

### Вариант 1 — GitHub Actions (без локальных инструментов)

1. Загрузите содержимое папки `velo` в новый репозиторий GitHub.
2. Workflow **«Сборка APK Velo»** запустится автоматически при пуше в `main`
   (можно запустить и вручную: вкладка **Actions → Run workflow**).
3. Через ~10–15 минут готовый подписанный `Velo-release.apk` появится в разделе
   **Releases** репозитория (плюс артефакт во вкладке Actions).
4. (Опционально) Для стабильной подписи задайте секреты `VELO_KEYSTORE_BASE64`,
   `VELO_KEYSTORE_PASSWORD`, `VELO_KEY_ALIAS`, `VELO_KEY_PASSWORD`. Если их нет,
   workflow сгенерирует keystore сам и выложит его артефактом — сохраните его.

### Вариант 2 — Android Studio

1. `File → Open` папку `velo` (нужны Android Studio Ladybug+ и JDK 17/21).
2. Дождитесь синхронизации Gradle — ядро libbox подтянется с JitPack
   (`com.github.singbox-android:libbox:1.14.7`).
3. `Build → Build Bundle(s)/APK(s) → Build APK(s)`.

### Вариант 3 — терминал

Нужны локально установленные Gradle 9.7+ (или любая свежая версия — версия
проекта зафиксирована в `gradle/wrapper/gradle-wrapper.properties`) и Android SDK:

```bash
gradle :app:assembleRelease         # подпись: см. app/build.gradle.kts (env VELO_KEYSTORE*)
gradle :app:assembleDebug           # debug-подпись, ставится сразу
```

### Резервная сборка ядра

Если JitPack недоступен, запустите workflow **«Сборка ядра libbox.aar»** —
он соберёт AAR из официальных исходников sing-box (Go + NDK) и выложит
артефакт `libbox.aar`. Положите файл в `app/libs/libbox.aar` и пересоберите.

## Настройка облачного моста (2 минуты)

1. Откройте **dash.cloudflare.com** → войдите/зарегистрируйтесь (бесплатно, только e-mail).
2. Значок профиля → **My Profile → API Tokens → Create Token**.
3. Выберите шаблон **Edit Cloudflare Workers** → **Create Token** → скопируйте строку.
4. В приложении Velo: экран **«Мост»** → вставьте токен → **«Настроить автоматически»**.

Приложение само проверит токен, развернёт `velo-bridge` Worker, включит домен
`*.workers.dev` и проверит связь. Мост будет виден как
`velo-bridge.<ваш-поддомен>.workers.dev`.

Ручной путь (если хочется без токена в приложении): создать Worker на
dash.cloudflare.com → Workers & Pages → вставить
`cloudflare/velo-bridge-worker.js`, задать переменную `VELO_UUID` (тип Text —
значение UUID сгенерируйте любое), затем в приложении на экране «Мост»
раскрыть «У меня уже есть готовый Worker…» и указать адрес + UUID.

> **Если `*.workers.dev` блокируется вашим оператором** — привяжите к Worker
> собственный домен в Cloudflare (бесплатно) и укажите его в «Готовая ссылка».

## Первые шаги в приложении

1. Нажмите большую круглую кнопку — Android спросит разрешение на VPN (один раз).
2. Индикаторы «YouTube (локальный DPI-обход)» и «Нейросети (облачный мост)»
   покажут задержку; скорость — живыми цифрами и в уведомлении шторки.
3. Плитка **Velo** в шторке быстрых настроек включает/выключает защиту без
   открытия приложения.
4. На экране **«Приложения»** можно исключить любое приложение из туннеля
   (банки и госуслуги уже исключены по умолчанию).

## Ограничения и честные замечания

- Фрагментация TLS эффективна против «нарезки» по SNI, но **не** против полной
  блокировки IP-адресов — поведение зависит от конкретного оператора.
- Мост (Cloudflare Workers) поддерживает только TCP — этого достаточно для
  HTTPS/API нейросетей; QUIC/UDP к мосту не маршрутизируется намеренно.
- На бесплатном тарифе Cloudflare — лимит 100 000 запросов/сутки (хватает с запасом).
- Проект — инструмент личного доступа к информации; код распространяется по
  GPL-3.0 (наследование от libbox/sing-box). Убедитесь, что использование
  соответствует законодательству вашей страны.

## Технические версии

| Компонент | Версия |
|---|---|
| Kotlin / Compose-плагин | 2.4.10 |
| AGP / Gradle | 9.3.1 / 9.7.0 |
| compileSdk / targetSdk / minSdk | 36 / 36 / 26 |
| Compose BOM | 2026.11.01 |
| libbox (sing-box) | 1.14.7 (JitPack `com.github.singbox-android:libbox`) |
| OkHttp / DataStore / WorkManager | 4.12.0 / 1.1.7 / 2.10.5 |
