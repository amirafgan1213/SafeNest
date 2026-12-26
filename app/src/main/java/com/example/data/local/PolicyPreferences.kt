package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest

private val Context.safeNestDataStore: DataStore<Preferences> by preferencesDataStore(name = "safenest_policy_prefs")

object PinSecurity {
    private const val SALT = "SafeNest::ParentPin::v1::"

    fun hashPin(pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest((SALT + pin).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun verifyPin(candidate: String, storedHash: String): Boolean {
        if (storedHash.isBlank() || candidate.length != 4) return false
        val candidateHash = hashPin(candidate)
        return MessageDigest.isEqual(
            candidateHash.toByteArray(Charsets.UTF_8),
            storedHash.toByteArray(Charsets.UTF_8)
        )
    }
}

data class LocalPolicyState(
    val deviceRole: String = "PARENT", // "PARENT" or "CHILD"
    val childName: String = "Alex's Phone",
    val devicePaused: Boolean = false,
    val pinHash: String = "",
    val biometricEnabled: Boolean = false,
    val dnsFilterEnabled: Boolean = false,
    val vpnConsentAccepted: Boolean = false,
    val blockAdultDomains: Boolean = true,
    val blockGamblingDomains: Boolean = true,
    val customBlockedDomains: Set<String> = DEFAULT_CUSTOM_DOMAINS,
    val flaggedKeywords: Set<String> = DEFAULT_FLAGGED_KEYWORDS,
    val batteryLevel: Int = 100,
    val batteryOptimizationIgnored: Boolean = false,
    val networkStatus: String = "ONLINE", // "ONLINE" | "OFFLINE" | "AIRPLANE"
    val onboardingCompleted: Boolean = false
) {
    val hasPinConfigured: Boolean get() = pinHash.isNotBlank()

    companion object {
        val DEFAULT_CUSTOM_DOMAINS = setOf("tiktok.com", "omegle.com", "4chan.org")
        val DEFAULT_FLAGGED_KEYWORDS = setOf(
            "bully", "kill yourself", "nude", "drugs", "vape", "meet alone", "secret photo", "hate you"
        )
    }
}

class PolicyPreferences(private val context: Context) {

    private object Keys {
        val DEVICE_ROLE = stringPreferencesKey("device_role")
        val CHILD_NAME = stringPreferencesKey("child_name")
        val DEVICE_PAUSED = booleanPreferencesKey("device_paused")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val DNS_FILTER_ENABLED = booleanPreferencesKey("dns_filter_enabled")
        val VPN_CONSENT_ACCEPTED = booleanPreferencesKey("vpn_consent_accepted")
        val BLOCK_ADULT = booleanPreferencesKey("block_adult")
        val BLOCK_GAMBLING = booleanPreferencesKey("block_gambling")
        val CUSTOM_DOMAINS = stringSetPreferencesKey("custom_domains")
        val FLAGGED_KEYWORDS = stringSetPreferencesKey("flagged_keywords")
        val BATTERY_LEVEL = intPreferencesKey("battery_level")
        val BATTERY_OPT_IGNORED = booleanPreferencesKey("battery_opt_ignored")
        val NETWORK_STATUS = stringPreferencesKey("network_status")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    }

    val policyFlow: Flow<LocalPolicyState> = context.applicationContext.safeNestDataStore.data.map { prefs ->
        LocalPolicyState(
            deviceRole = prefs[Keys.DEVICE_ROLE] ?: "PARENT",
            childName = prefs[Keys.CHILD_NAME] ?: "Alex's Phone",
            devicePaused = prefs[Keys.DEVICE_PAUSED] ?: false,
            pinHash = prefs[Keys.PIN_HASH] ?: "",
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
            dnsFilterEnabled = prefs[Keys.DNS_FILTER_ENABLED] ?: false,
            vpnConsentAccepted = prefs[Keys.VPN_CONSENT_ACCEPTED] ?: false,
            blockAdultDomains = prefs[Keys.BLOCK_ADULT] ?: true,
            blockGamblingDomains = prefs[Keys.BLOCK_GAMBLING] ?: true,
            customBlockedDomains = prefs[Keys.CUSTOM_DOMAINS] ?: LocalPolicyState.DEFAULT_CUSTOM_DOMAINS,
            flaggedKeywords = prefs[Keys.FLAGGED_KEYWORDS] ?: LocalPolicyState.DEFAULT_FLAGGED_KEYWORDS,
            batteryLevel = prefs[Keys.BATTERY_LEVEL] ?: 100,
            batteryOptimizationIgnored = prefs[Keys.BATTERY_OPT_IGNORED] ?: false,
            networkStatus = prefs[Keys.NETWORK_STATUS] ?: "ONLINE",
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false
        )
    }

    suspend fun getSnapshot(): LocalPolicyState = policyFlow.first()

    suspend fun setPin(pin: String): String {
        val hash = PinSecurity.hashPin(pin)
        context.applicationContext.safeNestDataStore.edit { it[Keys.PIN_HASH] = hash }
        return hash
    }

    suspend fun setDeviceRole(role: String) {
        context.applicationContext.safeNestDataStore.edit { it[Keys.DEVICE_ROLE] = role }
    }

    suspend fun setChildName(name: String) {
        context.applicationContext.safeNestDataStore.edit { it[Keys.CHILD_NAME] = name.trim().take(60) }
    }

    suspend fun setDevicePaused(paused: Boolean) {
        context.applicationContext.safeNestDataStore.edit { it[Keys.DEVICE_PAUSED] = paused }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.applicationContext.safeNestDataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setDnsFilterEnabled(enabled: Boolean) {
        context.applicationContext.safeNestDataStore.edit { it[Keys.DNS_FILTER_ENABLED] = enabled }
    }

    suspend fun setVpnConsentAccepted(accepted: Boolean) {
        context.applicationContext.safeNestDataStore.edit { it[Keys.VPN_CONSENT_ACCEPTED] = accepted }
    }

    suspend fun setDomainCategories(blockAdult: Boolean, blockGambling: Boolean) {
        context.applicationContext.safeNestDataStore.edit {
            it[Keys.BLOCK_ADULT] = blockAdult
            it[Keys.BLOCK_GAMBLING] = blockGambling
        }
    }

    suspend fun setCustomBlockedDomains(domains: Set<String>) {
        val cleaned = domains.map { it.trim().lowercase() }.filter { it.isNotBlank() }.take(100).toSet()
        context.applicationContext.safeNestDataStore.edit { it[Keys.CUSTOM_DOMAINS] = cleaned }
    }

    suspend fun setFlaggedKeywords(keywords: Set<String>) {
        val cleaned = keywords.map { it.trim().lowercase() }.filter { it.isNotBlank() }.take(100).toSet()
        context.applicationContext.safeNestDataStore.edit { it[Keys.FLAGGED_KEYWORDS] = cleaned }
    }

    suspend fun updateDeviceHealth(batteryLevel: Int, batteryOptIgnored: Boolean, networkStatus: String) {
        context.applicationContext.safeNestDataStore.edit {
            it[Keys.BATTERY_LEVEL] = batteryLevel.coerceIn(0, 100)
            it[Keys.BATTERY_OPT_IGNORED] = batteryOptIgnored
            it[Keys.NETWORK_STATUS] = networkStatus
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.applicationContext.safeNestDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun applyRemotePolicy(
        deviceRole: String?,
        childName: String,
        devicePaused: Boolean,
        pinHash: String,
        biometricEnabled: Boolean,
        dnsFilterEnabled: Boolean,
        blockAdultDomains: Boolean,
        blockGamblingDomains: Boolean,
        customBlockedDomains: List<String>,
        flaggedKeywords: List<String>,
        batteryLevel: Int,
        batteryOptimizationIgnored: Boolean,
        networkStatus: String
    ) {
        context.applicationContext.safeNestDataStore.edit { prefs ->
            if (!deviceRole.isNullOrBlank()) prefs[Keys.DEVICE_ROLE] = deviceRole
            if (childName.isNotBlank()) prefs[Keys.CHILD_NAME] = childName
            prefs[Keys.DEVICE_PAUSED] = devicePaused
            if (pinHash.isNotBlank()) prefs[Keys.PIN_HASH] = pinHash
            prefs[Keys.BIOMETRIC_ENABLED] = biometricEnabled
            prefs[Keys.DNS_FILTER_ENABLED] = dnsFilterEnabled
            prefs[Keys.BLOCK_ADULT] = blockAdultDomains
            prefs[Keys.BLOCK_GAMBLING] = blockGamblingDomains
            prefs[Keys.CUSTOM_DOMAINS] = customBlockedDomains.toSet()
            prefs[Keys.FLAGGED_KEYWORDS] = flaggedKeywords.toSet()
            prefs[Keys.BATTERY_LEVEL] = batteryLevel.coerceIn(0, 100)
            prefs[Keys.BATTERY_OPT_IGNORED] = batteryOptimizationIgnored
            prefs[Keys.NETWORK_STATUS] = networkStatus
        }
    }
}
