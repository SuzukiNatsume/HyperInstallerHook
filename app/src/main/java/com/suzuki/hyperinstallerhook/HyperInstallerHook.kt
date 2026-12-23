package com.suzuki.hyperinstallerhook

import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Runtime LSPosed (API 102) hook module for Xiaomi/MIUI PackageInstaller (com.miui.packageinstaller).
 *
 * Targets unobfuscated model classes (ApkInfo, CloudParams, Virus) so hooks remain resilient
 * across PackageInstaller updates. Verified on v5.5.9.0.0-20261119 (HyperOS / peridot).
 */
class HyperInstallerHook : XposedModule() {

    companion object {
        private const val TAG = "HyperInstallerHook"
        private const val TARGET_PACKAGE = "com.miui.packageinstaller"
        private val TARGET_PACKAGES = setOf(TARGET_PACKAGE, "com.android.settings", "com.miui.securitycenter")

        private const val APK_INFO_CLASS = "com.miui.packageInstaller.model.ApkInfo"
        private const val CLOUD_PARAMS_CLASS = "com.miui.packageInstaller.model.CloudParams"
        private const val VIRUS_CLASS = "com.miui.packageInstaller.model.Virus"
        private const val RISK_CONTROL_RULES_CLASS = "com.miui.packageInstaller.model.RiskControlRules"
    }

    private val hookedMethods = Collections.newSetFromMap(ConcurrentHashMap<Method, Boolean>())

    @Volatile
    private var remotePrefs: SharedPreferences? = null

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        if (param.packageName !in TARGET_PACKAGES || !param.isFirstPackage) return

        remotePrefs = runCatching { getRemotePreferences(Config.PREFS_NAME) }
            .onFailure { Log.w(TAG, "Failed to read remote prefs, using defaults: ${it.message}") }
            .getOrNull()

        if (!Config.isEnabled(remotePrefs)) {
            Log.i(TAG, "Module disabled in settings; skipping all hooks.")
            return
        }

        val cl = param.defaultClassLoader
        Log.i(TAG, "Installing hooks for ${param.packageName}")

        if (param.packageName != TARGET_PACKAGE) {
            SystemSecurityHooks(
                this,
                Config.isBypassShortSecurityDelays(remotePrefs),
                Config.isManualAdbInstall(remotePrefs),
                Config.isBypassAdbCloudVerify(remotePrefs),
            ).install(cl, param.packageName)
            return
        }

        val bypassCloud = Config.isBypassCloudBlock(remotePrefs)
        val bypassUnreg = Config.isBypassUnregistered(remotePrefs)
        val bypassVirus = Config.isBypassVirusBlock(remotePrefs)
        val bypassFrequent = Config.isBypassFrequentVerify(remotePrefs)
        val hideAds = Config.isHideAdsAndGuide(remotePrefs)

        if (bypassCloud || bypassUnreg || hideAds) {
            hookApkInfoSetCloudParams(cl, bypassCloud, bypassUnreg, hideAds)
        }

        if (bypassCloud) {
            hookCloudParamsReturnFalse(
                cl,
                listOf(
                    "isProhibitInstalling",
                    "isAreaForbidden",
                    "isFromAFC",
                    "isFromGov",
                    "isBundleDetected",
                ),
            )
        }

        if (bypassUnreg) {
            hookCloudParamsReturnFalse(
                cl,
                listOf(
                    "isNewUnregistered",
                    "isUnrecorded",
                ),
            )
        }

        if (bypassVirus) {
            hookVirusModel(cl)
        }

        if (bypassFrequent) {
            hookRiskControlRules(cl)
        }
    }

    private fun hookApkInfoSetCloudParams(
        cl: ClassLoader,
        bypassCloud: Boolean,
        bypassUnreg: Boolean,
        hideAds: Boolean,
    ) {
        runCatching {
            val apkInfoClass = cl.loadClass(APK_INFO_CLASS)
            val cloudParamsClass = cl.loadClass(CLOUD_PARAMS_CLASS)
            val setCloudParams = apkInfoClass.getDeclaredMethod("setCloudParams", cloudParamsClass)

            if (!hookedMethods.add(setCloudParams)) return
            deoptimize(setCloudParams)

            hook(setCloudParams).intercept { chain: Chain ->
                val cp = chain.getArg(0)
                if (cp != null) {
                    sanitizeCloudParams(cp, bypassCloud, bypassUnreg, hideAds)
                }
                chain.proceed()
            }
            Log.i(TAG, "Hooked ApkInfo.setCloudParams(CloudParams)")
        }.onFailure {
            Log.w(TAG, "Failed to hook ApkInfo.setCloudParams: ${it.message}")
        }
    }

    private fun sanitizeCloudParams(
        cp: Any,
        bypassCloud: Boolean,
        bypassUnreg: Boolean,
        hideAds: Boolean,
    ) {
        val origLevel = getFieldValue(cp, "strategyLevel")
        val origProhibit = runCatching {
            cp.javaClass.getMethod("isProhibitInstalling").invoke(cp)
        }.getOrNull()

        if (bypassCloud) {
            // Forces FullSafeHelper (k5.b.g) to return FullSafeStrategyType.WHITELIST
            setFieldIfPresent(cp, "useSystemAppRules", java.lang.Boolean.TRUE)
            setFieldIfPresent(cp, "strategyLevel", Integer.valueOf(0))
            setFieldIfPresent(cp, "riskDetailTip", null)
            setFieldIfPresent(cp, "securityTip", null)
            setFieldIfPresent(cp, "secureWarningTip", null)
            setFieldIfPresent(cp, "areaForbiddenInstall", null)
            setFieldIfPresent(cp, "enhanceModeWarningTip", null)
            setFieldIfPresent(cp, "bundleApp", java.lang.Boolean.FALSE)
            setFieldIfPresent(cp, "bundleTip", null)
            setFieldIfPresent(cp, "bundleConfirmPopUpTip", null)
            setFieldIfPresent(cp, "bundleInstallPopUpTip", null)
            setFieldIfPresent(cp, "bundlePolicyTip", null)
            setFieldIfPresent(cp, "useMiRiskyApp", java.lang.Boolean.FALSE)
            setFieldIfPresent(cp, "underAgeShield", java.lang.Boolean.FALSE)
            setFieldIfPresent(cp, "verifyAccount", Integer.valueOf(0))
            setFieldIfPresent(cp, "showSafeModeTip", java.lang.Boolean.FALSE)
        }

        if (bypassUnreg) {
            setFieldIfPresent(cp, "useRegistrationPop", java.lang.Boolean.FALSE)
            setFieldIfPresent(cp, "devAppAuthInfo", null)
            setFieldIfPresent(cp, "advCertResponse", null)
        }

        if (hideAds) {
            setFieldIfPresent(cp, "showAdsBefore", java.lang.Boolean.FALSE)
            setFieldIfPresent(cp, "showAdsAfter", java.lang.Boolean.FALSE)
            setFieldIfPresent(cp, "storeGuidePopup", null)
        }

        Log.i(
            TAG,
            "Sanitized CloudParams (orig strategyLevel=$origLevel, prohibit=$origProhibit -> WHITELIST)",
        )
    }

    private fun hookCloudParamsReturnFalse(cl: ClassLoader, methodNames: List<String>) {
        val clazz = runCatching { cl.loadClass(CLOUD_PARAMS_CLASS) }.onFailure {
            Log.w(TAG, "Failed to load $CLOUD_PARAMS_CLASS: ${it.message}")
        }.getOrNull() ?: return

        for (name in methodNames) {
            runCatching {
                val method = clazz.getDeclaredMethod(name)
                if (!hookedMethods.add(method)) return@runCatching
                deoptimize(method)
                hook(method).intercept { _: Chain -> false }
                Log.i(TAG, "Hooked CloudParams.$name -> false")
            }.onFailure {
                Log.w(TAG, "Failed to hook CloudParams.$name: ${it.message}")
            }
        }
    }

    private fun hookVirusModel(cl: ClassLoader) {
        val clazz = runCatching { cl.loadClass(VIRUS_CLASS) }.onFailure {
            Log.w(TAG, "Failed to load $VIRUS_CLASS: ${it.message}")
        }.getOrNull() ?: return

        runCatching {
            val m = clazz.getDeclaredMethod("isProhibitInstalling")
            if (hookedMethods.add(m)) {
                deoptimize(m)
                hook(m).intercept { _: Chain -> false }
                Log.i(TAG, "Hooked Virus.isProhibitInstalling -> false")
            }
        }.onFailure {
            Log.w(TAG, "Failed to hook Virus.isProhibitInstalling: ${it.message}")
        }

        runCatching {
            val m = clazz.getDeclaredMethod("getVirusInfo")
            if (hookedMethods.add(m)) {
                deoptimize(m)
                hook(m).intercept { _: Chain -> null }
                Log.i(TAG, "Hooked Virus.getVirusInfo -> null")
            }
        }.onFailure {
            Log.w(TAG, "Failed to hook Virus.getVirusInfo: ${it.message}")
        }
    }

    private fun hookRiskControlRules(cl: ClassLoader) {
        val clazz = runCatching { cl.loadClass(RISK_CONTROL_RULES_CLASS) }.onFailure {
            Log.w(TAG, "Failed to load $RISK_CONTROL_RULES_CLASS: ${it.message}")
        }.getOrNull() ?: return

        val intZeroMethods = listOf(
            "getCurrentLevel",
            "getRiskControlAccountFirstVerifyCount",
            "getRiskControlHumanVerifyCount",
            "getRiskControlSecurityVerifyCount",
        )
        for (name in intZeroMethods) {
            runCatching {
                val m = clazz.getDeclaredMethod(name)
                if (hookedMethods.add(m)) {
                    deoptimize(m)
                    hook(m).intercept { _: Chain -> 0 }
                    Log.i(TAG, "Hooked RiskControlRules.$name -> 0")
                }
            }.onFailure {
                Log.w(TAG, "Failed to hook RiskControlRules.$name: ${it.message}")
            }
        }
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var c: Class<*>? = clazz
        while (c != null) {
            try {
                return c.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            }
        }
        return null
    }

    private fun getFieldValue(target: Any, name: String): Any? =
        runCatching { findField(target.javaClass, name)?.get(target) }.getOrNull()

    private fun setFieldIfPresent(target: Any, name: String, value: Any?) {
        runCatching {
            findField(target.javaClass, name)?.set(target, value)
        }.onFailure {
            Log.w(TAG, "Failed to set field $name: ${it.message}")
        }
    }
}
