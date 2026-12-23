package com.suzuki.hyperinstallerhook

import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

class MainActivity : ComponentActivity() {
    private var remotePrefs: SharedPreferences? = null
    private lateinit var localPrefs: SharedPreferences
    private val serviceActive = mutableStateOf(false)
    private val frameworkName = mutableStateOf("")
    private val refreshTick = mutableIntStateOf(0)

    private val serviceListener = object : XposedServiceHelper.OnServiceListener {
        override fun onServiceBind(service: XposedService) {
            runOnUiThread {
                remotePrefs = runCatching { service.getRemotePreferences(Config.PREFS_NAME) }.getOrNull()
                syncLocalToRemoteIfNeeded()
                frameworkName.value = "${service.frameworkName} ${service.frameworkVersion}"
                serviceActive.value = true
                refreshTick.intValue++
            }
        }

        override fun onServiceDied(service: XposedService) {
            runOnUiThread {
                remotePrefs = null
                serviceActive.value = false
                refreshTick.intValue++
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        localPrefs = getSharedPreferences(Config.PREFS_NAME, MODE_PRIVATE)
        enableEdgeToEdge()
        setContent {
            HyperInstallerTheme {
                HyperInstallerSettings()
            }
        }
        runCatching { XposedServiceHelper.registerListener(serviceListener) }
    }

    @Composable
    private fun HyperInstallerTheme(content: @Composable () -> Unit) {
        val dark = isSystemInDarkTheme()
        val controller = remember(dark) {
            ThemeController(
                colorSchemeMode = if (dark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight,
                keyColor = Color(0xFF3482FF),
                isDark = dark,
                paletteStyle = ThemePaletteStyle.TonalSpot,
            )
        }
        MiuixTheme(controller = controller, content = content)
    }

    @Composable
    private fun HyperInstallerSettings() {
        val scrollBehavior = MiuixScrollBehavior()
        Scaffold(
            topBar = {
                SmallTopAppBar(title = "HyperInstallerHook", scrollBehavior = scrollBehavior)
            },
            popupHost = {},
            contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal),
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    text = "适配应用包管理组件、设置与安全中心。修改开关后请强行停止对应应用。",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
                StatusCard()
                Section("模块总控") {
                    FeatureSwitch(
                        Config.KEY_ENABLED,
                        "启用模块总开关",
                        "控制全部 Hook，关闭后恢复系统原始行为",
                    )
                }
                Section("拦截解除与净化") {
                    FeatureSwitch(
                        Config.KEY_BYPASS_CLOUD_BLOCK,
                        "解除云端风险 / 涉诈禁止安装",
                        "清洗 CloudParams，解除高风险、涉诈、区域及捆绑拦截",
                    )
                    FeatureSwitch(
                        Config.KEY_BYPASS_UNREGISTERED,
                        "跳过未备案 / 开发者未验证弹窗",
                        "隐藏安装前未备案确认弹窗及开发者未验证提示卡片",
                    )
                    FeatureSwitch(
                        Config.KEY_BYPASS_VIRUS_BLOCK,
                        "解除病毒 / 风险扫描阻断",
                        "忽略安全扫描返回的禁止安装与风险详情标记",
                    )
                    FeatureSwitch(
                        Config.KEY_BYPASS_FREQUENT_VERIFY,
                        "禁用频繁安装风险验证弹窗",
                        "屏蔽频繁安装提示及人机、安全、账号验证",
                    )
                    FeatureSwitch(
                        Config.KEY_HIDE_ADS_AND_GUIDE,
                        "隐藏广告与应用商店导流弹窗",
                        "关闭安装前后推荐广告及应用商店引导弹窗",
                    )
                }
                Section("系统安全延时与 ADB") {
                    FeatureSwitch(
                        Config.KEY_BYPASS_SHORT_SECURITY_DELAYS,
                        "短安全延时归零",
                        "保留多步确认；保留 12 小时丢失设备保护及所有密码、图形、指纹错误锁定",
                    )
                    FeatureSwitch(
                        Config.KEY_MANUAL_ADB_INSTALL,
                        "ADB 安装仅由用户决定",
                        "取消 10 秒自动拒绝，保留继续安装和拒绝按钮供用户选择",
                    )
                    FeatureSwitch(
                        Config.KEY_BYPASS_ADB_CLOUD_VERIFY,
                        "跳过 ADB 云端验证",
                        "USB 模拟输入与 ADB 安装开关直接本地通过，不发起账号云端验证",
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    @Composable
    private fun StatusCard() {
        Card(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = if (serviceActive.value) "LSPosed 已激活" else "LSPosed 服务未连接",
                    style = MiuixTheme.textStyles.title4,
                    color = if (serviceActive.value) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.error,
                )
                if (serviceActive.value) {
                    Text(
                        text = frameworkName.value,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Text(
                    text = "LSPosed 作用域需勾选：\n应用包管理组件 · com.miui.packageinstaller\n设置 · com.android.settings\n安全中心 · com.miui.securitycenter",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
    }

    @Composable
    private fun Section(title: String, content: @Composable () -> Unit) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.title4,
            color = MiuixTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 8.dp),
        )
        Card(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            content()
        }
    }

    @Composable
    private fun FeatureSwitch(key: String, title: String, summary: String) {
        val refresh = refreshTick.intValue
        var checked by remember(key) { mutableStateOf(readBool(key)) }
        LaunchedEffect(refresh) {
            checked = readBool(key)
        }
        SwitchPreference(
            title = title,
            summary = summary,
            checked = checked,
            onCheckedChange = {
                checked = it
                saveBool(key, it)
            },
        )
    }

    private fun readBool(key: String): Boolean =
        remotePrefs?.getBoolean(key, localPrefs.getBoolean(key, true))
            ?: localPrefs.getBoolean(key, true)

    private fun saveBool(key: String, value: Boolean) {
        localPrefs.edit().putBoolean(key, value).apply()
        runCatching { remotePrefs?.edit()?.putBoolean(key, value)?.apply() }
    }

    private fun syncLocalToRemoteIfNeeded() {
        val remote = remotePrefs ?: return
        if (remote.all.isEmpty() && localPrefs.all.isNotEmpty()) {
            val editor = remote.edit()
            localPrefs.all.forEach { (key, value) ->
                if (value is Boolean) editor.putBoolean(key, value)
            }
            editor.apply()
        }
    }
}
