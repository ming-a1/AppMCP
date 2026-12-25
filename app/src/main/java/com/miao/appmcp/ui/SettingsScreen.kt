package com.miao.appmcp.ui

import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miao.appmcp.util.AppSettings

/** 设置页：外观（深色模式 / Material You 动态取色）、语言、更新（自动检查 / 静默下载）、引导。 */
@Composable
fun SettingsScreen() {
    val settings by AppSettings.state.collectAsState()
    val sdkAtLeast12 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            tr("设置", "Settings"),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )

        // ---------------- 外观
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionText(tr("外观", "Appearance"))
                Text(tr("主题模式", "Theme mode"), style = MaterialTheme.typography.bodyMedium)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemeChip("system", tr("跟随系统", "Follow system"), settings.themeMode)
                    ThemeChip("light", tr("浅色", "Light"), settings.themeMode)
                    ThemeChip("dark", tr("深色", "Dark"), settings.themeMode)
                }
                SwitchRow(
                    title = tr("动态取色（Material You）", "Dynamic color (Material You)"),
                    desc = if (sdkAtLeast12) tr("跟随壁纸取色（Android 12+）", "Colors from wallpaper (Android 12+)")
                    else tr("需要 Android 12 及以上", "Requires Android 12+"),
                    checked = settings.dynamicColor && sdkAtLeast12,
                    enabled = sdkAtLeast12,
                ) { checked -> AppSettings.set { it.copy(dynamicColor = checked) } }
            }
        }

        // ---------------- 语言
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionText(tr("语言", "Language"))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LanguageChip("system", tr("跟随系统", "System"), settings.language)
                    LanguageChip("zh", "简体中文", settings.language)
                    LanguageChip("en", "English", settings.language)
                }
            }
        }

        // ---------------- 更新
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionText(tr("更新", "Updates"))
                SwitchRow(
                    title = tr("自动检查更新", "Auto check for updates"),
                    desc = tr("每次打开应用时检查（每天最多一次）", "Check on app launch (at most once a day)"),
                    checked = settings.autoCheckUpdate,
                    enabled = true,
                ) { checked -> AppSettings.set { it.copy(autoCheckUpdate = checked) } }
                SwitchRow(
                    title = tr("静默下载更新", "Auto download updates"),
                    desc = tr(
                        "发现新版本后自动下载到公共下载文件夹（需已允许安装未知应用）",
                        "Download new versions automatically to public Downloads (needs install permission)",
                    ),
                    checked = settings.autoDownloadUpdate,
                    enabled = true,
                ) { checked -> AppSettings.set { it.copy(autoDownloadUpdate = checked) } }
            }
        }

        // ---------------- 引导
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionText(tr("引导", "Onboarding"))
                OutlinedButton(
                    onClick = { AppSettings.set { it.copy(onboardingDone = false) } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(tr("重新查看首次启动引导", "Show onboarding again")) }
            }
        }

        Text(
            "AppMCP · " + tr("设置会立即生效并自动保存", "Settings apply immediately and are saved automatically"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SectionText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun ThemeChip(value: String, label: String, current: String) {
    FilterChip(
        selected = current == value,
        onClick = { AppSettings.set { it.copy(themeMode = value) } },
        label = { Text(label) },
    )
}

@Composable
private fun LanguageChip(value: String, label: String, current: String) {
    FilterChip(
        selected = current == value,
        onClick = { AppSettings.set { it.copy(language = value) } },
        label = { Text(label) },
    )
}

@Composable
private fun SwitchRow(
    title: String,
    desc: String,
    checked: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onToggle, enabled = enabled)
    }
}
