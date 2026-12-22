package com.balanz.core.update

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class AppVersion(val name: String) {
    @Inject constructor(@ApplicationContext context: Context) : this(context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty())

    fun isOlderThan(other: String): Boolean {
        val mine = parts(name) ?: return false
        val theirs = parts(other) ?: return false
        return mine.zip(theirs).firstOrNull { (a, b) -> a != b }?.let { (a, b) -> a < b } ?: false
    }

    private fun parts(version: String): List<Int>? =
        Regex("""(\d{1,6})\.(\d{1,6})\.(\d{1,6})""").matchEntire(version)?.groupValues?.drop(1)?.map { it.toInt() }
}
