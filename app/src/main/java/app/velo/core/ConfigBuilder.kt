package app.velo.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Генератор JSON-конфигурации для ядра sing-box (libbox 1.14.x).
 *
 * Логика маршрутизации:
 *  - YouTube/видеосервисы -> outbound `direct` + локальная фрагментация TLS ClientHello
 *    (tls_fragment в route-действии — поддерживается sing-box 1.12+) — DPI провайдера
 *    не видит SNI целиком;
 *  - нейросети и соцсети -> outbound `bridge` (VLESS over WebSocket на Cloudflare Worker);
 *  - всё остальное (банки, госуслуги, российские сайты) -> direct, а перечисленные
 *    в исключениях приложения вообще не попадают в TUN (Per-App Split Tunneling).
 *
 * safeMode =true исключает «экзотические» опции (фрагментацию, QUIC-reject, ECH):
 * такой конфиг используется как резервный, если полный не прошёл проверку ядра.
 */
object ConfigBuilder {

    private const val TUN_TAG = "tun-in"
    private const val OUT_DIRECT = "direct"
    private const val OUT_BRIDGE = "bridge"
    private const val DNS_REMOTE = "dns-remote"
    private const val DNS_LOCAL = "dns-local"

    fun build(
        context: Context,
        settings: VeloSettings,
        rules: DomainRules,
        safeMode: Boolean = false,
    ): String {
        val cachePath = File(context.filesDir, "cache.db").absolutePath

        val config = JSONObject()

        config.put(
            "log",
            JSONObject().put("level", if (safeMode) "info" else "warn").put("timestamp", true),
        )

        config.put(
            "experimental",
            JSONObject().put(
                "cache_file",
                JSONObject()
                    .put("enabled", true)
                    .put("path", cachePath)
                    .put("store_dns", true),
            ),
        )

        config.put("dns", buildDns(settings, rules))
        config.put("inbounds", buildInbounds())
        config.put("outbounds", buildOutbounds(settings, safeMode))
        config.put("route", buildRoute(settings, rules, safeMode))

        return config.toString(2)
    }

    private fun buildDns(settings: VeloSettings, rules: DomainRules): JSONObject {
        val dns = JSONObject()
        // DoH 1.1.1.1; если мост настроен — DNS идёт ЧЕРЕЗ МОСТ (detour):
        // у многих операторов прямой DoH душится, из-за чего «ядро работает,
        // а сайты не открываются»
        val remote = JSONObject()
            .put("type", "https")
            .put("tag", DNS_REMOTE)
            .put("server", "1.1.1.1")
            .put("path", "/dns-query")
        if (settings.bridgeConfigured) remote.put("detour", OUT_BRIDGE)
        dns.put(
            "servers",
            JSONArray()
                .put(remote)
                .put(
                    JSONObject()
                        .put("type", "udp")
                        .put("tag", DNS_LOCAL)
                        .put("server", "77.88.8.8"),
                ),
        )

        val dnsRules = JSONArray()
        dnsRules.put(
            JSONObject().put("domain_suffix", JSONArray(rules.ruDns)).put("server", DNS_LOCAL),
        )
        val foreign = JSONArray(
            (rules.youtube + rules.ai + rules.social).distinct(),
        )
        dnsRules.put(JSONObject().put("domain_suffix", foreign).put("server", DNS_REMOTE))
        dns.put("rules", dnsRules)
        dns.put("final", DNS_REMOTE)
        dns.put("strategy", "prefer_ipv4")
        return dns
    }

    private fun buildInbounds(): JSONArray {
        val tun = JSONObject()
            .put("type", "tun")
            .put("tag", TUN_TAG)
            .put("address", JSONArray().put("172.19.0.1/30").put("fdfe:dcba:9876::1/126"))
            .put("mtu", 9000)
            .put("auto_route", true)
            // strict_route на Android может ломать связность исключённых
            // приложений и режима точки доступа — не принуждаем
            // (официальный клиент тоже не включает)
            .put("stack", "mixed")
        return JSONArray().put(tun)
    }

    private fun buildOutbounds(settings: VeloSettings, safeMode: Boolean): JSONArray {
        val outbounds = JSONArray()

        // Облачный мост: VLESS over WebSocket на собственный Worker пользователя.
        // uTLS имитирует Chrome; ECH (шифрование SNI) включается переключателем.
        if (settings.bridgeConfigured) {
            val tls = JSONObject()
                .put("enabled", true)
                .put("server_name", settings.bridgeHost)
                .put("alpn", JSONArray().put("http/1.1"))
                .put(
                    "utls",
                    JSONObject().put("enabled", true).put("fingerprint", "chrome"),
                )
            if (settings.echEnabled && !safeMode) {
                tls.put("ech", JSONObject().put("enabled", true))
            }
            val bridge = JSONObject()
                .put("type", "vless")
                .put("tag", OUT_BRIDGE)
                .put("server", settings.bridgeHost)
                .put("server_port", 443)
                .put("uuid", settings.bridgeUuid)
                .put("network", "tcp")
                .put("tls", tls)
                .put(
                    "transport",
                    JSONObject()
                        .put("type", "ws")
                        .put("path", "/velo")
                        .put("max_early_data", 2048)
                        .put("early_data_header_name", "Sec-WebSocket-Protocol"),
                )
            outbounds.put(bridge)
        }

        outbounds.put(JSONObject().put("type", "direct").put("tag", OUT_DIRECT))
        return outbounds
    }

    private fun buildRoute(settings: VeloSettings, rules: DomainRules, safeMode: Boolean): JSONObject {
        val route = JSONObject()
        val rulesArray = JSONArray()

        // Определение протокола (TLS/QUIC/DNS) для доменной маршрутизации
        rulesArray.put(JSONObject().put("inbound", TUN_TAG).put("action", "sniff"))
        // DNS-запросы приложений перехватываются локальным DNS-модулем
        rulesArray.put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
        // Локальные/приватные адреса — напрямую
        rulesArray.put(
            JSONObject().put("ip_is_private", true).put("outbound", OUT_DIRECT),
        )

        if (settings.youtubeEnabled) {
            if (!safeMode) {
                // QUIC к YouTube отбрасываем (sniffer помечает протокол как "quic"):
                // Google откатится на TCP, где работает фрагментация
                rulesArray.put(
                    JSONObject()
                        .put("protocol", "quic")
                        .put("port", 443)
                        .put("domain_suffix", JSONArray(rules.youtube))
                        .put("action", "reject")
                        .put("method", "drop"),
                )
            }
            // YouTube: напрямую, но с фрагментацией TLS ClientHello (обход DPI)
            val youtubeRule = JSONObject()
                .put("domain_suffix", JSONArray(rules.youtube))
                .put("action", "route")
                .put("outbound", OUT_DIRECT)
            if (!safeMode) {
                youtubeRule.put("tls_fragment", true)
                youtubeRule.put("tls_fragment_fallback_delay", "500ms")
            }
            rulesArray.put(youtubeRule)
        }

        if (settings.bridgeConfigured && settings.aiEnabled) {
            rulesArray.put(
                JSONObject()
                    .put("domain_suffix", JSONArray(rules.ai))
                    .put("outbound", OUT_BRIDGE),
            )
        }

        if (settings.bridgeConfigured && settings.socialEnabled) {
            rulesArray.put(
                JSONObject()
                    .put("domain_suffix", JSONArray(rules.social))
                    .put("outbound", OUT_BRIDGE),
            )
        }

        route.put("rules", rulesArray)
        route.put("final", OUT_DIRECT)
        route.put("auto_detect_interface", true)
        route.put(
            "default_domain_resolver",
            JSONObject().put("server", DNS_REMOTE).put("strategy", "prefer_ipv4"),
        )
        return route
    }
}
