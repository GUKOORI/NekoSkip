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
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.koori.skipad.ui.MainUiState

@Composable
fun HomeScreen(
    state: MainUiState,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppDetailsSettings: () -> Unit,
    onRequestIgnoreBatteryOptimizations: () -> Unit,
    onToggleServiceByUser: (Boolean) -> Unit
) {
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
            RestrictedSettingsGuideCard(
                isAndroid13OrHigher = state.systemStatus.isAndroid13OrHigher,
                isAccessibilityEnabled = state.systemStatus.isAccessibilityEnabled,
                onOpenAppDetailsSettings = onOpenAppDetailsSettings,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings
            )
        }

        item {
            BatteryOptimizationGuideCard(
                isIgnored = state.systemStatus.isBatteryOptimizationIgnored,
                onRequestIgnoreBatteryOptimizations = onRequestIgnoreBatteryOptimizations
            )
        }

        item {
            WindowMechanismCard(
                windowMs = state.settings.detectionWindowMs,
                whitelistCount = state.settings.whitelistPackages.size,
                enabledRuleCount = state.rulesConfig.rules.count { it.enabled }
            )
        }
    }
}

@Composable
private fun ServiceStatusCard(
    isAccessibilityEnabled: Boolean,
    isServiceConnected: Boolean,
    isActive: Boolean,
    isPaused: Boolean,
    serviceEnabledByUser: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleServiceByUser: (Boolean) -> Unit
) {
    val containerColor = when {
        isActive -> MaterialTheme.colorScheme.primaryContainer
        isPaused -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when {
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
                            isActive -> "自动跳过守护中"
                            isPaused -> "检测已临时暂停"
                            else -> "无障碍服务未开启"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = when {
                            isActive && isServiceConnected -> "服务已连接 · 切换新 App 自动开启 4.5s 检测窗"
                            isActive -> "系统已授权 · 等待无障碍服务绑定回调"
                            isPaused -> "系统无障碍保持开启，当前不会触发点击"
                            else -> "请前往系统无障碍设置中启用「喵跳跳」"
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
private fun RestrictedSettingsGuideCard(
    isAndroid13OrHigher: Boolean,
    isAccessibilityEnabled: Boolean,
    onOpenAppDetailsSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isAndroid13OrHigher) {
                        "Android 13+ 允许受限设置指引"
                    } else {
                        "Android 13+ 受限设置说明（当前系统无需此步）"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "若通过 APK 侧载安装，系统会默认锁定无障碍开关并提示“受限设置”：\n" +
                    "1. 先点击下方「打开应用信息」；\n" +
                    "2. 点击应用信息页右上角「⋮」菜单，选择「允许受限设置」并验证锁屏密码；\n" +
                    "3. 返回系统「无障碍」列表中即可正常打开「喵跳跳」。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(onClick = onOpenAppDetailsSettings) {
                    Text("打开应用信息")
                }
                if (!isAccessibilityEnabled) {
                    OutlinedButton(onClick = onOpenAccessibilitySettings) {
                        Text("打开无障碍")
                    }
                }
            }
        }
    }
}

@Composable
private fun BatteryOptimizationGuideCard(
    isIgnored: Boolean,
    onRequestIgnoreBatteryOptimizations: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.BatteryChargingFull,
                    contentDescription = null,
                    tint = if (isIgnored) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isIgnored) "已忽略电池优化" else "建议关闭电池优化（防止后台掉线）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (isIgnored) {
                            "系统不会轻易冻结本应用，无障碍服务更稳定。"
                        } else {
                            "部分国产 ROM 锁屏后会清理无障碍进程，建议设为“无限制”并在最近任务卡片中加锁。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!isIgnored) {
                Spacer(modifier = Modifier.height(12.dp))
                FilledTonalButton(onClick = onRequestIgnoreBatteryOptimizations) {
                    Text("设为忽略电池优化")
                }
            }
        }
    }
}

@Composable
private fun WindowMechanismCard(
    windowMs: Long,
    whitelistCount: Int,
    enabledRuleCount: Int
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Timer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "低功耗防误触策略（Phase 1）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "• 检测时间窗：切入新 App 后开启 ${windowMs}ms，超时立即休眠\n" +
                    "• 冷却锁：同一启动周期仅允许触发 1 次，避免连点误触主界面\n" +
                    "• 当前配置：已启用 $enabledRuleCount 条精准规则，白名单应用 $whitelistCount 个（系统桌面与输入法已自动豁免）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "纯本地离线运行 · 无网络权限",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
