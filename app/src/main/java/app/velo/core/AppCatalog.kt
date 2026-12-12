package app.velo.core

/**
 * Каталог приложений: стартовый список исключений (российские банки, госуслуги,
 * маркетплейсы, такси и системные сервисы Google). Пользователь может изменить
 * его на экране «Приложения и правила». Часть имён пакетов может отсутствовать
 * на конкретном устройстве — это обрабатывается при построении TUN.
 */
object AppCatalog {

    val DEFAULT_EXCLUDED: Set<String> = setOf(
        // Банки и платёжные сервисы
        "ru.sberbankmobile",
        "com.idamob.tinkoff.android",
        "ru.alfabank.mobile.android",
        "ru.vtb24.mobile.android",
        "ru.gazprombank.android.mobilebank.app",
        "com.sovcombank.app",
        "com.raiffeisenbank.android",
        // Государственные сервисы
        "ru.gov.gosuslugi.client",
        "ru.gosuslugi",
        "ru.nalog",
        "ru.mos",
        // Маркетплейсы и объявления
        "ru.ozon.app.production",
        "ru.wildberries",
        "com.avito.android",
        // Яндекс и российские сервисы
        "ru.yandex.searchproxy",
        "ru.yandex.corporate.searchproxy",
        "ru.yandex.taxi",
        "ru.yandex.yandexnavi",
        "ru.yandex.mail",
        "ru.yandex.disk",
        "ru.yandex.music",
        "ru.yandex.weather",
        "ru.yandex.browser",
        "ru.mail.mailapp",
        "ru.ok.android",
        "com.vkontakte.android",
        "ru.rutube.app",
        "ru.deliveryclub",
        // Системные сервисы Google (push и аккаунты работают напрямую)
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending",
        "com.google.android.webview",
    )
}
