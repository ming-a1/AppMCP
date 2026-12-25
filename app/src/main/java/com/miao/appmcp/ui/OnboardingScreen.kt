package com.miao.appmcp.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.miao.appmcp.R

/** 首次启动引导页（3 步，可在设置页重新查看）。 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    val total = 3

    val title = when (page) {
        0 -> tr("欢迎使用 AppMCP", "Welcome to AppMCP")
        1 -> tr("授予必要权限", "Grant the needed permissions")
        else -> tr("启动 MCP，连接 AI", "Start MCP and connect AI")
    }
    val desc = when (page) {
        0 -> tr(
            "查看手机应用列表与完整大小（APK + 数据 + 缓存），并把你手机上的应用信息提供给 AI 客户端。",
            "Browse installed apps with full size (APK + data + cache) and expose app info to AI clients.",
        )
        1 -> tr(
            "首次启动会自动申请：通知权限、部分国产 ROM 的「获取应用列表」权限，以及用于精确统计大小的「使用情况访问」权限；授权后自动刷新。",
            "On first launch we request: notifications, the vendor \"installed apps\" permission (some Chinese ROMs), and Usage Access for exact sizes. The list refreshes automatically.",
        )
        else -> tr(
            "在「MCP 服务」页启动服务器，把 http://手机IP:8765/mcp 填进 Claude / Cursor 等客户端；「关于」页可检查更新并应用内安装。",
            "Start the server on the MCP tab and put http://PHONE_IP:8765/mcp into Claude / Cursor. Check for updates on the About tab.",
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDone) { Text(tr("跳过", "Skip")) }
        }
        Spacer(Modifier.weight(1f))
        Image(
            painter = painterResource(R.drawable.about_icon),
            contentDescription = null,
            modifier = Modifier
                .size(96.dp)
                .clip(RoundedCornerShape(24.dp)),
        )
        Spacer(Modifier.height(24.dp))
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            desc,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(total) { i ->
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (i == page) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant,
                        ),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { if (page < total - 1) page++ else onDone() },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(if (page < total - 1) tr("下一步", "Next") else tr("开始使用", "Get started"))
        }
    }
}
