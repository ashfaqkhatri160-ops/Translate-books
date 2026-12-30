package com.example.engine

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

data class DeviceCompatResult(
    val compatible: Boolean,
    val deviceSdk: Int,
    val deviceAbis: List<String>,
    val checks: List<Pair<Boolean, String>>,
)

/**
 * Real on-device APK installation compatibility checker.
 * Validates minSdk, CPU ABIs, installed versionCode downgrade, and signing certificate conflicts.
 */
object DeviceInstallChecker {

    @Suppress("DEPRECATION")
    fun check(context: Context, report: ApkInspectionReport): DeviceCompatResult {
        val sdk = Build.VERSION.SDK_INT
        val abis = Build.SUPPORTED_ABIS.toList()
        val checks = mutableListOf<Pair<Boolean, String>>()

        // 1. minSdk check
        val sdkOk = report.minSdk == 0 || sdk >= report.minSdk
        checks += sdkOk to "Android API: device $sdk vs APK minSdk ${report.minSdk}"

        // 2. ABI compatibility check
        val abiOk = report.abis.isEmpty() || report.abis.any { it in abis }
        checks += abiOk to if (report.abis.isEmpty()) {
            "ABI: pure Java/DEX/Web (universal on all CPUs)"
        } else {
            "ABI: APK [${report.abis.joinToString()}] vs device [${abis.take(3).joinToString()}]"
        }

        // 3. Existing package versionCode & signature conflict check
        val pm = context.packageManager
        val existing = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageInfo(report.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                pm.getPackageInfo(report.packageName, PackageManager.GET_SIGNATURES)
            }
        }.getOrNull()

        if (existing == null) {
            checks += true to "Install mode: Fresh install (${report.packageName} not yet installed)"
        } else {
            val installedCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                existing.longVersionCode
            } else {
                existing.versionCode.toLong()
            }
            val codeOk = report.versionCode.toLong() >= installedCode
            checks += codeOk to "Version code: APK ${report.versionCode} vs installed $installedCode"

            val sigBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                existing.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                existing.signatures?.firstOrNull()?.toByteArray()
            }
            if (sigBytes != null && report.certSha256 != "—") {
                val installedSha = KeystoreEngine.fingerprint(sigBytes, "SHA-256")
                val sameCert = installedSha.equals(report.certSha256, ignoreCase = true)
                checks += sameCert to if (sameCert) {
                    "Signature: Matches installed app (in-place update OK)"
                } else {
                    "Signature CONFLICT: Uninstall existing app before installing this build"
                }
            }
        }

        return DeviceCompatResult(
            compatible = checks.all { it.first },
            deviceSdk = sdk,
            deviceAbis = abis,
            checks = checks,
        )
    }
}
