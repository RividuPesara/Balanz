package com.balanz.core.ui

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController

// a second tap lands before the closed screen is gone and would close the one behind it too, down to a blank page
fun NavController.back(from: NavBackStackEntry): Boolean = currentBackStackEntry?.id == from.id && previousBackStackEntry != null && popBackStack()
