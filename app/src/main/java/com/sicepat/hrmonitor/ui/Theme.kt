package com.sicepat.hrmonitor.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Brand = Color(0xFFC8102E)
val BrandDark = Color(0xFF9E0C24)
val Ok = Color(0xFF16A34A)
val Warn = Color(0xFFD97706)
val Bad = Color(0xFFDC2626)
val Info = Color(0xFF2563EB)
val Muted = Color(0xFF6B7280)
val Purple = Color(0xFF7C3AED)
val Slate = Color(0xFF94A3B8)

fun attendanceColor(status: String): Color = when (status.lowercase()) {
    "hadir" -> Ok
    "absen tidak lengkap" -> Warn
    "alfa" -> Bad
    "cuti" -> Info
    "karyawan off" -> Purple
    else -> Slate
}

fun fptkColor(status: String): Color = when (status.lowercase()) {
    "completed", "complete" -> Ok
    "confirm" -> Warn
    "submit to os" -> Info
    "reject", "rejected" -> Bad
    else -> Slate
}

@Composable
fun HrTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Brand,
            onPrimary = Color.White,
            primaryContainer = Color(0xFFFDECEF),
            onPrimaryContainer = BrandDark,
            secondary = Color(0xFF374151),
            background = Color(0xFFF4F5F7),
            surface = Color.White,
            surfaceVariant = Color(0xFFF1F2F4),
        ),
        content = content,
    )
}
