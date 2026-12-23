package com.suzuki.hyperinstallerhook

import android.content.SharedPreferences

object Config {
    const val PREFS_NAME = "miui_installer_hook"

    const val KEY_ENABLED = "enabled"
    const val KEY_BYPASS_CLOUD_BLOCK = "bypass_cloud_block"
    const val KEY_BYPASS_UNREGISTERED = "bypass_unregistered"
    const val KEY_BYPASS_VIRUS_BLOCK = "bypass_virus_block"
    const val KEY_BYPASS_FREQUENT_VERIFY = "bypass_frequent_verify"
    const val KEY_HIDE_ADS_AND_GUIDE = "hide_ads_and_guide"
    const val KEY_BYPASS_SHORT_SECURITY_DELAYS = "bypass_short_security_delays"
    const val KEY_MANUAL_ADB_INSTALL = "manual_adb_install"
    const val KEY_BYPASS_ADB_CLOUD_VERIFY = "bypass_adb_cloud_verify"

    fun isEnabled(prefs: SharedPreferences?): Boolean =
        prefs?.getBoolean(KEY_ENABLED, true) ?: true

    fun isBypassCloudBlock(prefs: SharedPreferences?): Boolean =
        prefs?.getBoolean(KEY_BYPASS_CLOUD_BLOCK, true) ?: true

    fun isBypassUnregistered(prefs: SharedPreferences?): Boolean =
        prefs?.getBoolean(KEY_BYPASS_UNREGISTERED, true) ?: true

    fun isBypassVirusBlock(prefs: SharedPreferences?): Boolean =
        prefs?.getBoolean(KEY_BYPASS_VIRUS_BLOCK, true) ?: true

    fun isBypassFrequentVerify(prefs: SharedPreferences?): Boolean =
        prefs?.getBoolean(KEY_BYPASS_FREQUENT_VERIFY, true) ?: true

    fun isHideAdsAndGuide(prefs: SharedPreferences?): Boolean =
        prefs?.getBoolean(KEY_HIDE_ADS_AND_GUIDE, true) ?: true

    fun isBypassShortSecurityDelays(prefs: SharedPreferences?): Boolean =
        prefs?.getBoolean(KEY_BYPASS_SHORT_SECURITY_DELAYS, true) ?: true

    fun isManualAdbInstall(prefs: SharedPreferences?): Boolean =
        prefs?.getBoolean(KEY_MANUAL_ADB_INSTALL, true) ?: true

    fun isBypassAdbCloudVerify(prefs: SharedPreferences?): Boolean =
        prefs?.getBoolean(KEY_BYPASS_ADB_CLOUD_VERIFY, true) ?: true
}
