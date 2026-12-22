package com.aurel.home

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.net.Inet4Address
import java.net.NetworkInterface

/** Health of the phone itself, for the app screen. */
class Device(ctx: Context) {
    val batteryPercent: Int
    val batteryTempC: Float
    val charging: Boolean
    val ramFreeMb: Long
    val ramTotalMb: Long
    val storageFreeMb: Long
    val storageTotalMb: Long

    init {
        val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        batteryPercent = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        batteryTempC = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        charging = (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val mem = ActivityManager.MemoryInfo()
        ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(mem)
        ramFreeMb = mem.availMem shr 20
        ramTotalMb = mem.totalMem shr 20
        storageFreeMb = ctx.filesDir.freeSpace shr 20
        storageTotalMb = ctx.filesDir.totalSpace shr 20
    }

    val hot get() = batteryTempC >= 45f

    companion object {
        /** The addresses other devices at home reach this phone at: Wi-Fi and cable first, never mobile data or a VPN. */
        fun localIps(): List<String> = try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { i -> i.isUp && !i.isLoopback && !i.isPointToPoint && listOf("rmnet", "ccmni", "tun", "ppp", "pdp").none { i.name.startsWith(it) } }
                .sortedBy { i -> listOf("wlan", "eth").none { i.name.startsWith(it) } }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }
                .mapNotNull { it.hostAddress }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
