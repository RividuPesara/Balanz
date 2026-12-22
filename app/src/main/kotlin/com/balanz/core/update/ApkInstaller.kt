package com.balanz.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject

class ApkInstaller @Inject constructor(@ApplicationContext private val context: Context) {

    val file: File get() = File(context.cacheDir, "updates/balanz.apk")

    // null when the file is a newer balanz signed by the same key
    fun problem(apk: File): String? {
        val pm = context.packageManager
        val found = pm.getPackageArchiveInfo(apk.path, SIGNERS) ?: return "The download was damaged. Try again."
        val mine = pm.getPackageInfo(context.packageName, SIGNERS)
        val theirSigners = signers(found)
        return when {
            found.packageName != context.packageName -> "The download isn't Balanz, so it wasn't installed."
            PackageInfoCompat.getLongVersionCode(found) <= PackageInfoCompat.getLongVersionCode(mine) -> "The download isn't newer than what you have."
            // some android versions cannot read the signers of a file, the system installer still refuses a wrong key
            theirSigners.isNotEmpty() && theirSigners != signers(mine) -> "This copy of Balanz was signed with a different key. Uninstall it and install the new one from GitHub."
            else -> null
        }
    }

    fun intent(apk: File): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.files", apk), "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val all = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.signingInfo?.apkContentsSigners else info.signatures
        return all.orEmpty().filterNotNull().map { it.toCharsString() }.toSet()
    }

    private companion object {
        @Suppress("DEPRECATION")
        val SIGNERS = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    }
}
