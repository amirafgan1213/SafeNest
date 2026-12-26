package com.example.services

import com.example.data.local.LocalPolicyState

data class DomainBlockVerdict(
    val blocked: Boolean,
    val reason: String = ""
)

object SafeNestDomainRules {

    private val ADULT_DOMAINS = setOf(
        "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com", "redtube.com",
        "youporn.com", "onlyfans.com", "chaturbate.com", "brazzers.com", "spankbang.com"
    )

    private val GAMBLING_DOMAINS = setOf(
        "bet365.com", "draftkings.com", "fanduel.com", "pokerstars.com", "betmgm.com",
        "888casino.com", "williamhill.com", "stake.com", "bovada.lv", "betway.com"
    )

    val MONITORED_BROWSERS = mapOf(
        "com.android.chrome" to listOf("com.android.chrome:id/url_bar"),
        "com.chrome.beta" to listOf("com.chrome.beta:id/url_bar"),
        "org.mozilla.firefox" to listOf("org.mozilla.firefox:id/mozac_browser_toolbar_url_view", "org.mozilla.firefox:id/url_bar_title"),
        "com.microsoft.emmx" to listOf("com.microsoft.emmx:id/url_bar"),
        "com.brave.browser" to listOf("com.brave.browser:id/url_bar"),
        "com.sec.android.app.sbrowser" to listOf("com.sec.android.app.sbrowser:id/location_bar_edit_text"),
        "com.opera.browser" to listOf("com.opera.browser:id/url_field")
    )

    val SOCIAL_CHAT_PACKAGES = mapOf(
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "com.instagram.android" to "Instagram",
        "com.snapchat.android" to "Snapchat",
        "com.discord" to "Discord",
        "org.telegram.messenger" to "Telegram",
        "com.facebook.orca" to "Messenger",
        "com.zhiliaoapp.musically" to "TikTok",
        "com.ss.android.ugc.trill" to "TikTok",
        "com.twitter.android" to "X",
        "com.google.android.apps.messaging" to "Messages",
        "org.thoughtcrime.securesms" to "Signal",
        "com.viber.voip" to "Viber",
        "jp.naver.line.android" to "LINE"
    )

    fun normalizeHost(raw: String): String {
        var host = raw.trim().lowercase()
        host = host.removePrefix("https://").removePrefix("http://").removePrefix("www.")
        val slashIdx = host.indexOf('/')
        if (slashIdx >= 0) host = host.substring(0, slashIdx)
        val qIdx = host.indexOf('?')
        if (qIdx >= 0) host = host.substring(0, qIdx)
        val colonIdx = host.indexOf(':')
        if (colonIdx >= 0) host = host.substring(0, colonIdx)
        return host.trimEnd('.')
    }

    private fun matchesDomainSet(host: String, domains: Set<String>): String? {
        if (host.isBlank()) return null
        for (rule in domains) {
            val cleanRule = normalizeHost(rule)
            if (cleanRule.isBlank()) continue
            if (host == cleanRule || host.endsWith(".$cleanRule")) {
                return cleanRule
            }
        }
        return null
    }

    fun evaluateDomain(rawHostOrUrl: String, policy: LocalPolicyState): DomainBlockVerdict {
        val host = normalizeHost(rawHostOrUrl)
        if (host.isBlank()) return DomainBlockVerdict(false)

        if (policy.blockAdultDomains) {
            val adultMatch = matchesDomainSet(host, ADULT_DOMAINS)
            if (adultMatch != null) {
                return DomainBlockVerdict(true, "Adult content filter ($adultMatch)")
            }
        }
        if (policy.blockGamblingDomains) {
            val gamblingMatch = matchesDomainSet(host, GAMBLING_DOMAINS)
            if (gamblingMatch != null) {
                return DomainBlockVerdict(true, "Gambling filter ($gamblingMatch)")
            }
        }
        val customMatch = matchesDomainSet(host, policy.customBlockedDomains)
        if (customMatch != null) {
            return DomainBlockVerdict(true, "Parent blacklist ($customMatch)")
        }
        val loweredUrl = rawHostOrUrl.lowercase()
        for (keyword in policy.flaggedKeywords) {
            val clean = keyword.trim().lowercase()
            if (clean.length >= 3 && loweredUrl.contains(clean)) {
                return DomainBlockVerdict(true, "Restricted keyword ($clean)")
            }
        }
        return DomainBlockVerdict(false)
    }

    fun findFlaggedKeyword(text: String, keywords: Set<String>): String? {
        val lowered = text.lowercase()
        for (keyword in keywords) {
            val clean = keyword.trim().lowercase()
            if (clean.isNotBlank() && lowered.contains(clean)) {
                return clean
            }
        }
        return null
    }
}
