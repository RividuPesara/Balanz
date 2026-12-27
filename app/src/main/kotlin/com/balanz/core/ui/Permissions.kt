package com.balanz.core.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat

object BalanzPermissions {
    val sms = listOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)

    val all: List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) sms + Manifest.permission.POST_NOTIFICATIONS else sms

    fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun canReadSms(context: Context): Boolean = granted(context, Manifest.permission.READ_SMS)

    fun canReceiveSms(context: Context): Boolean = granted(context, Manifest.permission.RECEIVE_SMS)

    fun smsAllowed(context: Context): Boolean = canReadSms(context) && canReceiveSms(context)

    // samsung keeps the unrestricted battery option on the app info page
    fun appSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

@Composable
fun rememberPermissionsLauncher(onResult: (Map<String, Boolean>) -> Unit) =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions(), onResult)
