package com.miao.appmcp.util

import java.net.Inet4Address
import java.net.NetworkInterface

/** 网络小工具。 */
object Net {

    /** 取 Wi-Fi 局域网 IPv4 地址（如 192.168.1.23），失败返回 null。 */
    fun lanIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { it.inetAddresses.asSequence() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress
    }.getOrNull()
}
