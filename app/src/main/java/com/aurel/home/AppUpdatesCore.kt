package com.aurel.home

/**
 * Pure update-detection and batch-summary helpers, independent of Android runtime APIs so they
 * can be exercised directly by JVM unit tests.
 */
object AppUpdatesCore {
    const val STATUS_OUTDATED = "outdated"
    const val STATUS_CURRENT = "current"
    const val STATUS_CHECKING = "checking"
    const val STATUS_ERROR = "error"
    const val STATUS_UNKNOWN = "unknown"

    private val APK_VERSION_LINE = Regex("""^(\S+)\s+<\s+(\S+)$""")
    private val APK_PKG_SPLIT = Regex("""^(.+?)-(\d\S*)$""")

    data class UpdateInfo(
        val status: String,
        val installedVersion: String? = null,
        val availableVersion: String? = null,
        val error: String? = null,
        val checkedAt: Long = 0L,
    ) {
        val eligible get() = status == STATUS_OUTDATED
    }

    fun parseApkInstalled(dbText: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var pkg: String? = null
        var ver: String? = null
        for (raw in dbText.lineSequence()) {
            val line = raw.trimEnd('\r')
            if (line.isEmpty()) {
                if (pkg != null && ver != null) out[pkg] = ver
                pkg = null
                ver = null
            } else if (line.startsWith("P:")) {
                pkg = line.substring(2)
            } else if (line.startsWith("V:")) {
                ver = line.substring(2)
            }
        }
        if (pkg != null && ver != null) out[pkg] = ver
        return out
    }

    fun parseApkUpgradable(output: String, installed: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (raw in output.lineSequence()) {
            val m = APK_VERSION_LINE.matchEntire(raw.trim()) ?: continue
            val left = m.groupValues[1]
            val newVer = m.groupValues[2]
            val known = installed.entries.firstOrNull { (pkg, ver) -> left == "$pkg-$ver" }
            val pkgName = known?.key ?: APK_PKG_SPLIT.matchEntire(left)?.groupValues?.get(1) ?: continue
            out[pkgName] = newVer
        }
        return out
    }

    fun checkApk(
        packages: List<String>,
        installed: Map<String, String>,
        upgradable: Map<String, String>,
        nowSec: Long = 0L,
    ): UpdateInfo {
        val primary = packages.firstOrNull()
        val instPrimary = primary?.let { installed[it] }
        val outdatedPkg = packages.firstOrNull { it in upgradable }
        if (outdatedPkg != null) {
            val refPkg = if (primary != null && primary in upgradable) primary else outdatedPkg
            return UpdateInfo(
                status = STATUS_OUTDATED,
                installedVersion = installed[refPkg] ?: instPrimary,
                availableVersion = upgradable[refPkg],
                checkedAt = nowSec,
            )
        }
        if (instPrimary != null) {
            // A catalog update can add a dependency before a new package version is published.
            // Keep the manual update available until the complete package set is installed.
            if (!installed.keys.containsAll(packages)) return UpdateInfo(STATUS_UNKNOWN, instPrimary, checkedAt = nowSec)
            return UpdateInfo(STATUS_CURRENT, instPrimary, instPrimary, checkedAt = nowSec)
        }
        return UpdateInfo(STATUS_UNKNOWN, checkedAt = nowSec)
    }

    fun formatBatchSummary(total: Int, succeeded: List<String>, failed: List<Pair<String, String>>): String? {
        if (failed.isEmpty()) return null
        val details = failed.joinToString("; ") { (name, err) -> "$name ($err)" }
        return "Updated ${succeeded.size} of $total apps; failed: $details"
    }
}
