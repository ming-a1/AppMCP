package com.miao.appmcp.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/** 是否英文界面（跟随系统/简体中文/English 设置）。 */
val LocalEnglish = compositionLocalOf { false }

/** 组合函数内取文案：tr("中文", "English")。 */
@Composable
fun tr(zh: String, en: String): String = if (LocalEnglish.current) en else zh

/** 非组合回调内取文案：tri(isEnglish, "中文", "English")。 */
fun tri(isEnglish: Boolean, zh: String, en: String): String = if (isEnglish) en else zh
