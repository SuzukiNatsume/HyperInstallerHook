package com.suzuki.hyperinstallerhook

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.util.Log
import android.view.View
import android.widget.Button
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.Chain
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

internal class SystemSecurityHooks(
    private val xposed: XposedInterface,
    private val bypassShortDelays: Boolean,
    private val manualAdbInstall: Boolean,
    private val bypassAdbCloudVerify: Boolean,
) {
    private val hookedMethods = Collections.newSetFromMap(ConcurrentHashMap<Method, Boolean>())

    fun install(cl: ClassLoader, packageName: String) {
        if (bypassShortDelays) {
            when (packageName) {
                "com.android.settings" -> installSettingsDelayHooks(cl)
                "com.miui.securitycenter" -> installSecurityCenterDelayHooks(cl)
            }
        }
        if (packageName != "com.miui.securitycenter") return
        if (manualAdbInstall) {
            hookManualAdbInstall(cl)
        }
        if (bypassAdbCloudVerify) {
            hookAdbCloudVerify(cl)
        }
    }

    private fun installSettingsDelayHooks(cl: ClassLoader) {
        hookReplacement(cl, "com.android.settings.MiuiKeyguardSettingsUtils", "showWaitTurnOffPassword", listOf(Context::class.java), false)

        installSteppedActivity(cl, SteppedActivity("com.android.settings.BootloaderApplyActivity", "accept", "mCurrentStep", 5, "button_text_next_step", "button_text_accept"))
        installSteppedActivity(cl, SteppedActivity("com.android.settings.MiuiMasterClearApplyActivity", "ok", "mCurrentStep", 2, "button_text_next_step", "button_text_ok"))

        hookAfter(cl, "com.android.settings.development.Enable16kPagesWarningDialog", "onDangerDialogShown", listOf("miuix.appcompat.app.AlertDialog")) { target, _, _ ->
            finishCountdown(target, "mCountDownTimer")
        }
        hookAfter(cl, "com.android.settings.identification.OAIDSettings", "onPreferenceClick", listOf("androidx.preference.Preference")) { target, _, _ ->
            enableButtonField(target, "mBtnAllow", "restore_oaid_positive")
        }
        hookAfter(cl, "com.android.settings.privacy.PrivacyRevocationSettings", "showRevokeDialog", listOf(Context::class.java.name, "java.lang.String", "com.android.settings.privacy.PrivacyItem")) { target, _, result ->
            dialogButton(result, -1)?.let { button ->
                button.isEnabled = true
                val context = target as Context
                val textRes = context.resources.getIdentifier("privacy_authorize_revoke", "string", context.packageName)
                if (textRes != 0) button.setText(textRes)
            }
            cancelCountdown(target, "mCountdownTimer")
        }
        hookAfter(cl, "com.android.settings.emergency.ui.SosSettings", "showPrivacyRevockeDialog") { target, _, _ ->
            finishCountdown(target, "mCountdownTimer")
        }
    }

    private fun installSecurityCenterDelayHooks(cl: ClassLoader) {
        hookReplacement(cl, "com.miui.permcenter.privacymanager.InterceptBaseFragment", "f0", emptyList(), 0)

        installSteppedActivity(cl, SteppedActivity("com.miui.permcenter.install.AdbInputApplyActivity", "accept", "f21045f", 3, "button_text_next_step", "button_text_accept"))
        installSteppedActivity(cl, SteppedActivity("com.miui.permcenter.root.RootApplyActivity", "accept", "f21844f", 5, "button_text_next_step", "button_text_accept"))

        hookAfter(cl, "com.miui.idprovider.ui.legacy.OAIDSettingsLegacy", "onPreferenceClick", listOf("androidx.preference.Preference")) { target, _, _ ->
            enableButtonField(target, "f19426h", "restore_oaid_positive")
        }
        hookAfter(cl, "com.miui.securityscan.ui.settings.SettingsPrivacyActivity\$SettingsPrivacyFragment", "A0", listOf(Context::class.java.name)) { target, _, _ ->
            finishCountdown(target, "f24800i")
        }
        hookAfter(cl, "com.miui.electricrisk.ElectricProtectPhoneFragment\$AboutInfoFragment", "F0") { target, _, _ ->
            finishCountdown(target, "f15121a")
        }
        hookAfter(cl, "com.miui.applicationlock.ConfirmAccountActivity", "P0", listOf(Context::class.java.name)) { target, _, _ ->
            finishCountdown(target, "f11408h")
        }
        hookAfter(cl, "com.miui.networkassistant.ui.dialog.SecondCountDialog", "show") { target, _, _ ->
            runCatching {
                val handler = target.javaClass.getMethod("getMHandler").invoke(target) as Handler
                handler.removeCallbacksAndMessages(null)
                target.javaClass.getMethod("setTmpCount", Int::class.javaPrimitiveType).invoke(target, 0)
                target.javaClass.getMethod("flushText").invoke(target)
            }.onFailure { Log.w(TAG, "Failed to finish SecondCountDialog", it) }
        }
    }

    private fun installSteppedActivity(cl: ClassLoader, spec: SteppedActivity) {
        hookAfter(cl, spec.className, "onCreate", listOf(Bundle::class.java.name)) { target, _, _ ->
            enableSteppedButton(target, spec)
        }
        hookAfter(cl, spec.className, "onClick", listOf(View::class.java.name)) { target, _, _ ->
            enableSteppedButton(target, spec)
        }
    }

    private fun enableSteppedButton(target: Any, spec: SteppedActivity) {
        val activity = target as? Activity ?: return
        val button = findViewByResource(activity, spec.buttonId) as? Button ?: return
        button.isEnabled = true
        val step = getFieldValue(target, spec.stepField) as? Int
        val textName = if (step == spec.finalStep) spec.finalText else spec.nextText
        val textRes = activity.resources.getIdentifier(textName, "string", activity.packageName)
        if (textRes != 0) {
            button.setText(textRes)
            button.contentDescription = button.text
        }
    }

    private fun hookManualAdbInstall(cl: ClassLoader) {
        hookAfter(cl, "com.miui.permcenter.install.AdbInstallActivity", "onDialogCreated", listOf("miuix.appcompat.app.AlertDialog")) { target, args, _ ->
            (getFieldValue(target, "f21061m") as? Handler)?.removeMessages(ADB_INSTALL_TIMEOUT_MESSAGE)
            val activity = target as Activity
            val dialog = args.firstOrNull()
            val rejectRes = activity.resources.getIdentifier("button_text_reject", "string", activity.packageName)
            if (rejectRes != 0) {
                dialogButton(dialog, -1)?.setText(rejectRes)
            }
        }
    }

    private fun hookAdbCloudVerify(cl: ClassLoader) {
        val className = "com.miui.permcenter.install.AdbInstallVerifyActivity"
        hookCloudApprovalEntry(cl, className, "A0")
        hookCloudApprovalEntry(cl, className, "y0", Bundle::class.java)
    }

    private fun hookCloudApprovalEntry(
        cl: ClassLoader,
        className: String,
        methodName: String,
        vararg parameterTypes: Class<*>,
    ) {
        runCatching {
            val method = cl.loadClass(className).getDeclaredMethod(methodName, *parameterTypes)
            if (!hookedMethods.add(method)) return
            xposed.deoptimize(method)
            xposed.hook(method).intercept { chain: Chain ->
                val activity = chain.thisObject as Activity
                activity.javaClass.getDeclaredMethod("z0").invoke(activity)
                activity.setResult(Activity.RESULT_OK)
                activity.finish()
                null
            }
            Log.i(TAG, "Hooked $className.$methodName -> local approval")
        }.onFailure {
            Log.w(TAG, "Failed to hook $className.$methodName: ${it.message}")
        }
    }

    private fun enableButtonField(target: Any, fieldName: String, textResource: String) {
        val button = getFieldValue(target, fieldName) as? Button ?: return
        button.isEnabled = true
        val context = button.context
        val textRes = context.resources.getIdentifier(textResource, "string", context.packageName)
        if (textRes != 0) {
            button.setText(textRes)
            button.contentDescription = button.text
        }
    }

    private fun finishCountdown(target: Any, fieldName: String) {
        val timer = getFieldValue(target, fieldName) as? CountDownTimer ?: return
        timer.cancel()
        timer.onFinish()
    }

    private fun cancelCountdown(target: Any, fieldName: String) {
        (getFieldValue(target, fieldName) as? CountDownTimer)?.cancel()
    }

    private fun findViewByResource(activity: Activity, name: String): View? {
        val id = activity.resources.getIdentifier(name, "id", activity.packageName)
        return if (id == 0) null else activity.findViewById(id)
    }

    private fun dialogButton(dialog: Any?, which: Int): Button? =
        runCatching {
            dialog?.javaClass?.getMethod("getButton", Int::class.javaPrimitiveType)?.invoke(dialog, which) as? Button
        }.getOrNull()

    private fun hookReplacement(
        cl: ClassLoader,
        className: String,
        methodName: String,
        parameterTypes: List<Class<*>>,
        result: Any?,
    ) {
        runCatching {
            val method = cl.loadClass(className).getDeclaredMethod(methodName, *parameterTypes.toTypedArray())
            if (!hookedMethods.add(method)) return
            xposed.deoptimize(method)
            xposed.hook(method).intercept { _: Chain -> result }
            Log.i(TAG, "Hooked $className.$methodName -> $result")
        }.onFailure {
            Log.w(TAG, "Failed to hook $className.$methodName: ${it.message}")
        }
    }

    private fun hookAfter(
        cl: ClassLoader,
        className: String,
        methodName: String,
        parameterTypeNames: List<String> = emptyList(),
        action: (target: Any, args: List<Any>, result: Any?) -> Unit,
    ) {
        runCatching {
            val parameterTypes = parameterTypeNames.map { name ->
                when (name) {
                    Context::class.java.name -> Context::class.java
                    Bundle::class.java.name -> Bundle::class.java
                    View::class.java.name -> View::class.java
                    else -> cl.loadClass(name)
                }
            }
            val method = cl.loadClass(className).getDeclaredMethod(methodName, *parameterTypes.toTypedArray())
            if (!hookedMethods.add(method)) return
            xposed.deoptimize(method)
            xposed.hook(method).intercept { chain: Chain ->
                val result = chain.proceed()
                action(chain.thisObject, chain.args, result)
                result
            }
            Log.i(TAG, "Hooked $className.$methodName")
        }.onFailure {
            Log.w(TAG, "Failed to hook $className.$methodName: ${it.message}")
        }
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }

    private fun getFieldValue(target: Any, name: String): Any? =
        runCatching { findField(target.javaClass, name)?.get(target) }.getOrNull()

    private data class SteppedActivity(
        val className: String,
        val buttonId: String,
        val stepField: String,
        val finalStep: Int,
        val nextText: String,
        val finalText: String,
    )

    companion object {
        private const val TAG = "HyperInstallerHook"
        private const val ADB_INSTALL_TIMEOUT_MESSAGE = 10
    }
}
