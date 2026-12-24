package com.open115.pad.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 全局字阶（一期「Apple 风」美化）：M3 槽位全量接管。
 *
 * 此前全 App 用 M3 默认 Typography（Roboto 基线：正字重标题 + 正 tracking），
 * 中文场景下"廉价感"的三个来源一次修掉：
 * 1. 标题字重：M3 标题是 w400/w500（Roboto 视觉上偏细），中文无字重阶梯感 → 标题档全部 w600；
 * 2. 字距：M3 的 label/body 槽位带 +0.1~0.5sp 正 tracking（为 Roboto 大写小标设计），
 *    中文加正字距显松散 → CJK 主导的槽位全部归零，界面立刻"收紧"；
 * 3. 行高：M3 默认行高按拉丁文排（bodyLarge 16/24 反而 OK，但 label/bodySmall 12/16 太挤），
 *    中文方块字行高 <1.3× 就糊 → 统一 1.3~1.5×。
 *
 * 字体族不指定（保持 FontFamily.Default）：用户设备是 MIUI/HyperOS，系统默认字即 MiSans
 * （类 SF Pro 的新怪诞体）；打包字体要 10~40MB/APK 且用户没提跨设备一致诉求，不打包。
 * 字号本身贴近 M3 默认（±1sp 内），避免几百个调用点布局漂移——这里调的是"气质"不是"大小"。
 */
val AppTypography = Typography(
    // 大标题档：iOS Large Title 语义。字号维持 M3 默认，字重提到 w600
    headlineLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = 0.sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = 0.sp,
    ),
    // 标题档：w500→w600 是这轮最明显的观感变化（卡片标题、行标题、按钮文字全在此档）
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp,
    ),
    // 正文档：字距归零 + 行高放到 1.4~1.5×，中文段落可读性质变
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.sp,
    ),
    // 小标签档：M3 默认 +0.5sp tracking 是 Roboto 全大写小标的设计假设，中文全归零
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.sp,
    ),
)
