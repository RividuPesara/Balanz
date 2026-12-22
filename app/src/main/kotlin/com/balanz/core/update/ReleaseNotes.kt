package com.balanz.core.update

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

// the version comes first, then one change per line, and the release workflow publishes the same file
data class ReleaseNotes(val version: String, val changes: List<String>) {

    fun showAfterUpdate(current: String, onboardingDone: Boolean, seen: String?): Boolean = onboardingDone && version == current && seen != current

    companion object {
        fun parse(text: String): ReleaseNotes = lines(text).let { ReleaseNotes(it.firstOrNull().orEmpty(), it.drop(1)) }

        fun lines(text: String): List<String> = text.lines().map { it.trim().removePrefix("- ").trim() }.filter { it.isNotEmpty() }
    }
}

class BundledNotes(val notes: ReleaseNotes) {
    @Inject constructor(@ApplicationContext context: Context) : this(ReleaseNotes.parse(context.assets.open(FILE).bufferedReader().use { it.readText() }))

    companion object {
        const val FILE = "whats_new.txt"
    }
}
