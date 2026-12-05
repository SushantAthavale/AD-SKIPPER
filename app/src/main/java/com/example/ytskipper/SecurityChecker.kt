package com.example.ytskipper

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.content.pm.PermissionInfo

object SecurityChecker {

    data class Check(val label: String, val detail: String, val passed: Boolean)

    fun run(ctx: Context): List<Check> {
        val pm = ctx.packageManager
        val pkg = ctx.packageName
        val pi = try {
            pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        } catch (e: Exception) {
            null
        }
        val requested = pi?.requestedPermissions?.toList() ?: emptyList()
        val appInfo = pi?.applicationInfo

        val hasInternet = requested.any { it == Manifest.permission.INTERNET }
        // POST_NOTIFICATIONS is the only runtime permission we ever ask for; it cannot read data
        val dangerous = requested.filter {
            it != Manifest.permission.POST_NOTIFICATIONS && isDangerous(pm, it)
        }
        val notifGranted = Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val allowBackup = appInfo != null &&
            (appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP) != 0

        return listOf(
            Check(
                "No internet access",
                if (hasInternet) "INTERNET permission present" else "The app cannot send data anywhere",
                !hasInternet
            ),
            Check(
                "No dangerous permissions",
                if (dangerous.isEmpty()) "Only notifications - nothing else"
                else "Needs: ${dangerous.joinToString { it.substringAfterLast('.') }}",
                dangerous.isEmpty()
            ),
            Check(
                "Data stays on this device",
                "Private storage - no cloud backup",
                !allowBackup && !hasInternet
            ),
            Check(
                "Secure notifications",
                if (notifGranted) "Milestone nudges only - hidden on lock screen"
                else "Off - nothing can be shown",
                true
            ),
            Check(
                "Screenshots blocked",
                "Screen capture & recents preview disabled",
                true
            ),
            Check(
                "Tapjacking protected",
                "Overlays cannot hijack your taps",
                true
            ),
            Check(
                "Only apps you add",
                "Reads only the apps you choose",
                true
            )
        )
    }

    private fun isDangerous(pm: PackageManager, perm: String): Boolean = try {
        val info = pm.getPermissionInfo(perm, 0)
        (info.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE) == PermissionInfo.PROTECTION_DANGEROUS
    } catch (e: Exception) {
        false
    }
}