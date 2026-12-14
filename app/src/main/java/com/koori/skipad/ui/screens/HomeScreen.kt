package com.koori.skipad.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.koori.skipad.data.model.CapturedTargetInfo
import com.koori.skipad.data.model.RomVendorGuide
import com.koori.skipad.service.WindowSessionGuard
import com.koori.skipad.ui.MainUiState
import java.util.Locale
import kotlin.math.roundToLong

@Composable
fun HomeScreen(
    state: MainUiState,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppDetailsSettings: () -> Unit,
    onRequestIgnoreBatteryOptimizations: () -> Unit,
    onToggleServiceByUser: (Boolean) -> Unit,
    onToggleInspectorOverlay: () -> Unit,
    onDetectionWindowChange: (Long) -> Unit,
    onToggleHotResume: (Boolean) -> Unit,
    onToggleWechatMiniProgram: (Boolean) -> Unit,
    onRemoveWechatFromWhitelist: () -> Unit,
    onToggleShowToast: (Boolean) -> Unit,
    onToggleElderMode: (Boolean) -> Unit
) {
    if (state.settings.elderModeEnabled) {
        ElderFriendlyHomeContent(
            state = state,
            onOpenAccessibilitySettings = onOpenAccessibilitySettings,
            onOpenAppDetailsSettings = onOpenAppDetailsSettings,
            onRequestIgnoreBatteryOptimizations = onRequestIgnoreBatteryOptimizations,
            onToggleServiceByUser = onToggleServiceByUser,
            onExitElderMode = { onToggleElderMode(false) }
        )
        return
    }

    val isActive = state.systemStatus.isAccessibilityEnabled && state.settings.serviceEnabledByUser
    val isPaused = state.systemStatus.isAccessibilityEnabled && !state.settings.serviceEnabledByUser

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ServiceStatusCard(
                isAccessibilityEnabled = state.systemStatus.isAccessibilityEnabled,
                isServiceConnected = state.systemStatus.isServiceConnected,
                isActive = isActive,
                isPaused = isPaused,
                isInspectorOpen = state.isInspectorOverlayOpen,
                serviceEnabledByUser = state.settings.serviceEnabledByUser,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onToggleServiceByUser = onToggleServiceByUser
            )
        }

        item {
            StatsSummaryRow(
                totalSkipCount = state.stats.totalSkipCount,
                todaySkipCount = state.stats.todaySkipCount
            )
        }

        item {
            OverlayInspectorCard(
                isServiceConnected = state.systemStatus.isServiceConnected,
                isInspectorOpen = state.isInspectorOverlayOpen,
                lastCaptured = state.lastCapturedTarget,
                onToggleInspectorOverlay = onToggleInspectorOverlay
            )
        }

        item {
            VendorThreeStepGuideCard(
                isAndroid13OrHigher = state.systemStatus.isAndroid13OrHigher,
                isAccessibilityEnabled = state.systemStatus.isAccessibilityEnabled,
                isBatteryIgnored = state.systemStatus.isBatteryOptimizationIgnored,
                romGuide = state.systemStatus.romVendorGuide,
                onOpenAppDetailsSettings = onOpenAppDetailsSettings,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onRequestIgnoreBatteryOptimizations = onRequestIgnoreBatteryOptimizations
            )
        }

        item {
            AdvancedSettingsCard(
                detectionWindowMs = state.settings.detectionWindowMs,
                hotResumeEnabled = state.settings.hotResumeDetectionEnabled,
                wechatMiniProgramEnabled = state.settings.wechatMiniProgramSkipEnabled,
                isWechatWhitelisted = WindowSessionGuard.WECHAT_PACKAGE_NAME in state.settings.whitelistPackages,
                showToastOnSkip = state.settings.showToastOnSkip,
                elderModeEnabled = state.settings.elderModeEnabled,
                whitelistCount = state.settings.whitelistPackages.size,
                enabledRuleCount = state.rulesConfig.rules.count { it.enabled },
                onDetectionWindowChange = onDetectionWindowChange,
                onToggleHotResume = onToggleHotResume,
                onToggleWechatMiniProgram = onToggleWechatMiniProgram,
                onRemoveWechatFromWhitelist = onRemoveWechatFromWhitelist,
                onToggleShowToast = onToggleShowToast,
                onToggleElderMode = onToggleElderMode
            )
        }
    }
}

@Composable
private fun ElderFriendlyHomeContent(
    state: MainUiState,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppDetailsSettings: () -> Unit,
    onRequestIgnoreBatteryOptimizations: () -> Unit,
    onToggleServiceByUser: (Boolean) -> Unit,
    onExitElderMode: () -> Unit
) {
    val isReady = state.systemStatus.isAccessibilityEnabled && state.settings.serviceEnabledByUser
    val romGuide = state.systemStatus.romVendorGuide

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (isReady) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    contentColor = if (isReady) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    }
                )
            ) {
                Column(modifier = Modifier.padding(22.dp)) {
                    Text(
                        text = if (isReady) "✅ 自动跳过广告：已开启" else "⚠️ 自动跳过广告：未开启",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (isReady) {
                            "已经为您自动跳过了 ${state.stats.totalSkipCount} 次开屏广告（今天 ${state.stats.todaySkipCount} 次）。平时不用管它，直接打开其他软件就行。"
                        } else {
                            "请按下面 3 个大按钮依次点一遍，就能自动帮您点掉打开软件时的广告。"
                        },
                        fontSize = 18.sp,
                        lineHeight = 26.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    if (!state.systemStatus.isAccessibilityEnabled) {
                        Button(
                            onClick = onOpenAccessibilitySettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                        ) {
                            Text("立即去打开无障碍开关", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = { onToggleServiceByUser(!state.settings.serviceEnabledByUser) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                        ) {
                            Text(
                                text = if (state.settings.serviceEnabledByUser) "暂时停止自动跳过" else "重新开启自动跳过",
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "三步开启教程（${romGuide.vendorName}）",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    if (state.systemStatus.isAndroid13OrHigher) {
                        ElderStepItem(
                            stepTitle = "第 1 步：解除安装限制（如按钮变灰才需要）",
                            stepDesc = "点下面按钮进「应用信息」→ 点右上角三个点「⋮」→ 点「允许受限设置」。",
                            isDone = state.systemStatus.isAccessibilityEnabled,
                            actionLabel = "打开应用信息",
                            onAction = onOpenAppDetailsSettings
                        )
                        HorizontalDivider()
                    }

                    ElderStepItem(
                        stepTitle = "第 2 步：打开无障碍开关（最关键）",
                        stepDesc = romGuide.accessibilityPathHint,
                        isDone = state.systemStatus.isAccessibilityEnabled,
                        actionLabel = if (state.systemStatus.isAccessibilityEnabled) "已开启（点此查看）" else "前往无障碍设置",
                        onAction = onOpenAccessibilitySettings
                    )

                    HorizontalDivider()

                    ElderStepItem(
                        stepTitle = "第 3 步：防止手机锁屏后关掉喵跳跳",
                        stepDesc = romGuide.keepAliveHint,
                        isDone = state.systemStatus.isBatteryOptimizationIgnored,
                        actionLabel = if (state.systemStatus.isBatteryOptimizationIgnored) "已设为不省电限制" else "一键设为允许后台",
                        onAction = onRequestIgnoreBatteryOptimizations
                    )
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onExitElderMode,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text("切回标准完整模式（含抓点器与高级设置）", fontSize = 16.sp)
            }
        }
    }
}

@Composable
private fun ElderStepItem(
    stepTitle: String,
    stepDesc: String,
    isDone: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (isDone) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isDone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(26.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stepTitle,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = stepDesc,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FilledTonalButton(
            onClick = onAction,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text(actionLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ServiceStatusCard(
    isAccessibilityEnabled: Boolean,
    isServiceConnected: Boolean,
    isActive: Boolean,
    isPaused: Boolean,
    isInspectorOpen: Boolean,
    serviceEnabledByUser: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleServiceByUser: (Boolean) -> Unit
) {
    val containerColor = when {
        isInspectorOpen -> MaterialTheme.colorScheme.tertiaryContainer
        isActive -> MaterialTheme.colorScheme.primaryContainer
        isPaused -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when {
        isInspectorOpen -> MaterialTheme.colorScheme.onTertiaryContainer
        isActive -> MaterialTheme.colorScheme.onPrimaryContainer
        isPaused -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onErrorContainer
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor
        )
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = when {
                        isInspectorOpen -> Icons.Rounded.MyLocation
                        isActive -> Icons.Rounded.CheckCircle
                        isPaused -> Icons.Rounded.Pause
                        else -> Icons.Rounded.WarningAmber
                    },
                    contentDescription = null,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            isInspectorOpen -> "悬浮抓点模式运行中"
                            isActive -> "自动跳过守护中"
                            isPaused -> "检测已临时暂停"
                            else -> "无障碍服务未开启"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = when {
                            isInspectorOpen -> "已自动暂停跳过，方便你拖动红圈抓硬碴广告"
                            isActive && isServiceConnected -> "服务已连接 · 全面屏物理坐标 + 热启动 + 小程序监测就绪"
                            isActive -> "系统已授权 · 等待无障碍服务绑定回调"
                            isPaused -> "系统无障碍保持开启，当前不会触发点击"
                            else -> "请按下方本机品牌指引前往开启「喵跳跳」"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (isAccessibilityEnabled) {
                    Switch(
                        checked = serviceEnabledByUser,
                        onCheckedChange = onToggleServiceByUser
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!isAccessibilityEnabled) {
                    Button(onClick = onOpenAccessibilitySettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("前往开启无障碍服务")
                    }
                } else {
                    OutlinedButton(onClick = onOpenAccessibilitySettings) {
                        Text("管理无障碍设置")
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsSummaryRow(
    totalSkipCount: Int,
    todaySkipCount: Int
) {
    val estimatedSavedSec = totalSkipCount * 4
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ElevatedCard(modifier = Modifier.weight(1f)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "累计跳过",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "$totalSkipCount 次",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "约节省 ${estimatedSavedSec} 秒",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        ElevatedCard(modifier = Modifier.weight(1f)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "今日跳过",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "$todaySkipCount 次",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.tertiary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "跨日自动清零",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun OverlayInspectorCard(
    isServiceConnected: Boolean,
    isInspectorOpen: Boolean,
    lastCaptured: CapturedTargetInfo?,
    onToggleInspectorOverlay: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "悬浮抓点准星器（专治硬碴广告）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "遇到纯图片/无文字/小众广告跳不过时，打开悬浮准星（无需额外悬浮窗权限），切到目标 App 把红圈拖到跳过按钮上点击「智能抓点」或「纯坐标」，自动生成精准规则并立即生效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            lastCaptured?.let { captured ->
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    )
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "最近抓点：${captured.appName} (${captured.packageName})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        val detail = buildString {
                            captured.activityScope?.let { append("限定页面=$it  ") }
                            captured.viewId?.let { append("viewId=$it  ") }
                            captured.text?.let { append("text=「$it」  ") }
                            append(
                                "坐标=(${String.format(Locale.US, "%.3f", captured.xRatio)}, ${
                                    String.format(Locale.US, "%.3f", captured.yRatio)
                                })"
                            )
                        }
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            if (isInspectorOpen) {
                OutlinedButton(onClick = onToggleInspectorOverlay) {
                    Text("关闭悬浮抓点器并恢复自动跳过")
                }
            } else {
                Button(
                    onClick = onToggleInspectorOverlay,
                    enabled = isServiceConnected
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isServiceConnected) "开启悬浮抓点器" else "请先开启无障碍服务")
                }
            }
        }
    }
}

@Composable
private fun VendorThreeStepGuideCard(
    isAndroid13OrHigher: Boolean,
    isAccessibilityEnabled: Boolean,
    isBatteryIgnored: Boolean,
    romGuide: RomVendorGuide,
    onOpenAppDetailsSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestIgnoreBatteryOptimizations: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "本机无障碍与保活 3 步向导",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "已自动适配：${romGuide.vendorName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (isAndroid13OrHigher) {
                CompactStepRow(
                    stepNumber = "1",
                    title = "Android 13+ 允许受限设置",
                    description = "侧载安装若无障碍开关变灰：打开「应用信息」→ 右上角「⋮」→「允许受限设置」。",
                    done = isAccessibilityEnabled,
                    buttonLabel = "应用信息",
                    onClick = onOpenAppDetailsSettings
                )
            }

            CompactStepRow(
                stepNumber = if (isAndroid13OrHigher) "2" else "1",
                title = "开启无障碍服务",
                description = romGuide.accessibilityPathHint,
                done = isAccessibilityEnabled,
                buttonLabel = if (isAccessibilityEnabled) "已开启" else "前往无障碍",
                onClick = onOpenAccessibilitySettings
            )

            CompactStepRow(
                stepNumber = if (isAndroid13OrHigher) "3" else "2",
                title = "忽略电池优化（后台保活）",
                description = romGuide.keepAliveHint,
                done = isBatteryIgnored,
                buttonLabel = if (isBatteryIgnored) "已优化" else "去设置",
                onClick = onRequestIgnoreBatteryOptimizations
            )
        }
    }
}

@Composable
private fun CompactStepRow(
    stepNumber: String,
    title: String,
    description: String,
    done: Boolean,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "第 $stepNumber 步 · $title",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        FilledTonalButton(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(buttonLabel, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun AdvancedSettingsCard(
    detectionWindowMs: Long,
    hotResumeEnabled: Boolean,
    wechatMiniProgramEnabled: Boolean,
    isWechatWhitelisted: Boolean,
    showToastOnSkip: Boolean,
    elderModeEnabled: Boolean,
    whitelistCount: Int,
    enabledRuleCount: Int,
    onDetectionWindowChange: (Long) -> Unit,
    onToggleHotResume: (Boolean) -> Unit,
    onToggleWechatMiniProgram: (Boolean) -> Unit,
    onRemoveWechatFromWhitelist: () -> Unit,
    onToggleShowToast: (Boolean) -> Unit,
    onToggleElderMode: (Boolean) -> Unit
) {
    var sliderValue by remember(detectionWindowMs) {
        mutableFloatStateOf(detectionWindowMs.toFloat())
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "进阶运行设置",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "切换应用检测时间窗",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${String.format(Locale.US, "%.1f", sliderValue / 1000f)} 秒",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = "超时后立即休眠；老旧手机加载广告较慢时可适当调高至 5.5–6.5 秒。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = sliderValue,
                    onValueChange = { sliderValue = it },
                    onValueChangeFinished = {
                        val snapped = ((sliderValue / 500f).roundToLong() * 500L)
                            .coerceIn(2000L, 8000L)
                        sliderValue = snapped.toFloat()
                        onDetectionWindowChange(snapped)
                    },
                    valueRange = 2000f..8000f,
                    steps = 11
                )
            }

            HorizontalDivider()

            SettingSwitchRow(
                title = "热启动切回广告监测",
                subtitle = "息屏亮屏或切出 App 再切回（如 B站）时自动重开检测窗",
                checked = hotResumeEnabled,
                onCheckedChange = onToggleHotResume
            )

            SettingSwitchRow(
                title = "微信小程序开屏跳过",
                subtitle = "自动监测微信内打开的小程序启动页（AppBrandUI），不影响微信聊天主界面；连续切换多个小程序也可跳过",
                checked = wechatMiniProgramEnabled,
                onCheckedChange = onToggleWechatMiniProgram
            )

            if (wechatMiniProgramEnabled && isWechatWhitelisted) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "微信当前在白名单中，移出后小程序跳过才会生效（聊天页默认免检）",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = onRemoveWechatFromWhitelist,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("移出白名单", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            SettingSwitchRow(
                title = "跳过成功轻提示（Toast）",
                subtitle = "每次自动跳过时在底部提示「喵跳跳已跳过：xxx」",
                checked = showToastOnSkip,
                onCheckedChange = onToggleShowToast
            )

            SettingSwitchRow(
                title = "长辈大字引导模式",
                subtitle = "放大字号与开启向导按钮，方便家里长辈一眼找到无障碍开关",
                checked = elderModeEnabled,
                onCheckedChange = onToggleElderMode
            )

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "纯本地离线 · 已启用 $enabledRuleCount 条精准规则 · 白名单 $whitelistCount 个",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
