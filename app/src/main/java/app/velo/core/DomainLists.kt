package app.velo.core

/**
 * Встроенные (офлайн-резерв) списки доменов. Приложение ежедневно обновляет их
 * из открытых баз v2fly/domain-list-community (см. RulesRepository) и объединяет
 * со встроенными, поэтому Velo работает даже без сети при первом запуске.
 */
object DomainLists {

    /** YouTube и видеосервисы Google — идут напрямую с локальной фрагментацией TLS. */
    val BAKED_YOUTUBE = listOf(
        "youtube.com", "youtu.be", "youtube-nocookie.com", "ytimg.com", "ggpht.com",
        "googlevideo.com", "youtubei.googleapis.com", "youtubeembeddedplayer.googleapis.com",
        "gvt1.com", "gvt2.com", "withyoutube.com", "yt.be", "youtubeeducation.com",
    )

    /** Нейросети и их API — через облачный мост (Serverless Edge Proxy). */
    val BAKED_AI = listOf(
        "openai.com", "chatgpt.com", "oaistatic.com", "oaiusercontent.com", "auth0.com",
        "anthropic.com", "claude.ai", "claudeusercontent.com",
        "gemini.google.com", "generativelanguage.googleapis.com", "aistudio.google.com",
        "makersuite.google.com", "deepmind.com", "deepmind.google",
        "x.ai", "grok.com", "groq.com", "perplexity.ai", "pplx.ai", "poe.com",
        "mistral.ai", "together.ai", "api.together.xyz", "deepseek.com",
        "huggingface.co", "hf.co", "stability.ai", "replicate.com", "openrouter.ai",
        "githubcopilot.com", "cursor.com", "cursor.sh",
    )

    /** Соцсети — через облачный мост (категорию можно отключить). */
    val BAKED_SOCIAL = listOf(
        "instagram.com", "cdninstagram.com", "instagr.am",
        "facebook.com", "fb.com", "fbcdn.net", "fbsbx.com", "threads.net",
        "twitter.com", "x.com", "twimg.com", "t.co",
        "tiktok.com", "tiktokcdn.com", "tiktokv.com", "ttwstatic.com",
        "discord.com", "discord.gg", "discordapp.com", "discordapp.net", "discord.media",
        "reddit.com", "redditstatic.com", "redd.it", "redditmedia.com",
    )

    /** Российские домены — DNS отдаётся системным/локальным сервером (быстро и без искажений). */
    val BAKED_RU_DNS = listOf(
        "yandex.ru", "ya.ru", "yandex.net", "yandex.com", "mail.ru", "list.ru", "bk.ru",
        "inbox.ru", "vk.com", "vk.ru", "vkontakte.ru", "ok.ru", "odnoklassniki.ru",
        "sberbank.ru", "tinkoff.ru", "tbank.ru", "alfabank.ru", "vtb.ru",
        "gazprombank.ru", "sovcombank.ru", "gosuslugi.ru", "nalog.gov.ru", "mos.ru",
        "ozon.ru", "wildberries.ru", "wb.ru", "avito.ru", "rutube.ru", "dzen.ru",
        "lenta.ru", "rambler.ru", "gismeteo.ru", "kinopoisk.ru",
    )
}

data class DomainRules(
    val youtube: List<String>,
    val ai: List<String>,
    val social: List<String>,
    val ruDns: List<String>,
    val updatedAt: Long,
)
