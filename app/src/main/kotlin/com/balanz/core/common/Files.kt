package com.balanz.core.common

import android.content.Context
import android.net.Uri
import java.io.OutputStream

// plain w mode keeps the tail of a longer old file since android 10
fun Context.openForReplace(target: Uri): OutputStream = contentResolver.openOutputStream(target, "wt") ?: error("cannot open $target")
