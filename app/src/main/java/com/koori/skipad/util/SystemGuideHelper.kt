package com.koori.skipad.util

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.koori.skipad.data.model.InstalledAppInfo
import com.koori.skipad.data.model.RomVendorGuide
import com.koori.skipad.service.AdSkipAccessibilityService

object SystemGuideHelper {

    fun isAndroid13OrHigher(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun detectRomVendorGuide(): RomVendorGuide {
        val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        return when {
            brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco") -> RomVendorGuide(
                vendorName = "小米 / 红米 (HyperOS / MIUI)",
                accessibilityPathHint = "点「前往无障碍」后，直接滑到页面最底部点「已下载的应用」→ 点「喵跳跳」→ 打开开关（遇到 10 秒倒计时勾选“已知晓风险”后点确定）。",
                keepAliveHint = "在应用信息里把省电策略设为「无限制」，并在多任务后台下拉/长按「喵跳跳」卡片加锁防清理。"
            )

            brand.contains("oppo") || brand.contains("oneplus") || brand.contains("realme") -> RomVendorGuide(
                vendorName = "OPPO / 一加 / 真我 (ColorOS)",
                accessibilityPathHint = "点「前往无障碍」后，点击页面顶部分栏「已下载的应用」→ 找到「喵跳跳」→ 打开开关。",
                keepAliveHint = "打开「耗电管理 → 允许后台运行 / 允许自启动」，并在最近任务卡片右上角锁定「喵跳跳」。"
            )

            brand.contains("vivo") || brand.contains("iqoo") -> RomVendorGuide(
                vendorName = "vivo / iQOO (OriginOS)",
                accessibilityPathHint = "点「前往无障碍」后，下滑找到「已下载的服务」或「已安装的应用」→ 找到「喵跳跳」→ 打开开关。",
                keepAliveHint = "在电池设置中设为「高耗电允许后台运行」，并在多任务后台下滑卡片加锁。"
            )

            brand.contains("huawei") || brand.contains("honor") -> RomVendorGuide(
                vendorName = "华为 / 荣耀 (HarmonyOS / MagicOS)",
                accessibilityPathHint = "点「前往无障碍」后，进入「已安装的服务」→ 找到「喵跳跳」→ 打开开关。",
                keepAliveHint = "在「应用启动管理」中关闭自动管理，手动开启「允许自启动」和「允许后台活动」。"
            )

            brand.contains("samsung") -> RomVendorGuide(
                vendorName = "三星 (One UI)",
                accessibilityPathHint = "点「前往无障碍」后，点击「已安装的应用程序」→ 找到「喵跳跳」→ 打开开关。",
                keepAliveHint = "将「喵跳跳」设为「不受限制」电池模式，并从深度休眠应用列表中排除。"
            )

            else -> RomVendorGuide(
                vendorName = "Android 通用系统",
                accessibilityPathHint = "点「前往无障碍」后，在列表或「已下载的应用」中找到「喵跳跳 · 开屏广告自动跳过」并打开开关。",
                keepAliveHint = "设为「忽略电池优化」，防止系统锁屏后休眠无障碍服务。"
            )
        }
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        if (AdSkipAccessibilityService.isRunning.value) return true

        val expectedComponent = ComponentName(context, AdSkipAccessibilityService::class.java)
            .flattenToString()
        val expectedShortComponent = ComponentName(context, AdSkipAccessibilityService::class.java)
            .flattenToShortString()

        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()

        return enabledServices
            .split(':')
            .any { entry ->
                entry.equals(expectedComponent, ignoreCase = true) ||
                    entry.equals(expectedShortComponent, ignoreCase = true)
            }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        return runCatching {
            powerManager.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(false)
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivitySafely(context, intent)
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivitySafely(context, intent)
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context) {
        val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (startActivitySafely(context, directIntent)) return

        val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (startActivitySafely(context, listIntent)) return

        openAppDetailsSettings(context)
    }

    fun copyToClipboard(context: Context, label: String, text: String): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return false
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            true
        }.getOrDefault(false)
    }

    fun readFromClipboard(context: Context): String? {
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return null
            val clip = cm.primaryClip ?: return null
            if (clip.itemCount <= 0) return null
            clip.getItemAt(0).coerceToText(context)?.toString()
        }.getOrNull()
    }

    fun loadLaunchableApps(context: Context): List<InstalledAppInfo> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val selfPkg = context.packageName
        return runCatching {
            pm.queryIntentActivities(mainIntent, 0)
                .mapNotNull { resolveInfo ->
                    val pkg = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == selfPkg) return@mapNotNull null
                    val label = resolveInfo.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                    InstalledAppInfo(packageName = pkg, appName = label)
                }
                .distinctBy { it.packageName }
                .sortedBy { it.appName.lowercase() }
        }.getOrDefault(emptyList())
    }

    private fun startActivitySafely(context: Context, intent: Intent): Boolean {
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
