package dev.gakomi.extractor.data

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.text.Collator

class AppRepository(private val pm: PackageManager) {
    @Suppress("DEPRECATION")
    fun scan(): List<InstalledApp> {
        val packages = if (Build.VERSION.SDK_INT >= 33)
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
        else pm.getInstalledPackages(0)
        val order = Collator.getInstance().apply { strength = Collator.PRIMARY }
        return packages.map { it.toApp() }.sortedWith(compareBy(order) { app: InstalledApp -> app.name })
    }

    @Suppress("DEPRECATION")
    fun current(id: String): InstalledApp {
        val info = if (Build.VERSION.SDK_INT >= 33)
            pm.getPackageInfo(id, PackageManager.PackageInfoFlags.of(0))
        else pm.getPackageInfo(id, 0)
        return info.toApp()
    }

    private fun PackageInfo.toApp(): InstalledApp {
        val app = applicationInfo
        val systemFlags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        return mapApp(
            app?.loadLabel(pm)?.toString(), packageName, versionName, longVersionCode,
            ((app?.flags ?: 0) and systemFlags) != 0, lastUpdateTime,
            app?.sourceDir, app?.splitSourceDirs
        )
    }
}
