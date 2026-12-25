package com.miao.appmcp.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 展示层格式化工具。 */
object Format {

    fun bytes(value: Long): String {
        if (value <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var v = value.toDouble()
        var i = 0
        while (v >= 1024.0 && i < units.lastIndex) {
            v /= 1024.0
            i++
        }
        return if (i == 0) "${value} B" else String.format(Locale.US, "%.2f %s", v, units[i])
    }

    fun dateTime(millis: Long): String =
        if (millis <= 0) "-"
        else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
}
