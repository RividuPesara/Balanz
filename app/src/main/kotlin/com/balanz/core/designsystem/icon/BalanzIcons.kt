package com.balanz.core.designsystem.icon

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AttachMoney
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Work
import androidx.compose.ui.graphics.vector.ImageVector

object BalanzIcons {
    val categories: Map<String, ImageVector> = linkedMapOf(
        "rent" to Icons.Rounded.Home,
        "internet" to Icons.Rounded.Wifi,
        "food" to Icons.Rounded.Restaurant,
        "transport" to Icons.Rounded.DirectionsBus,
        "phone_bills" to Icons.Rounded.Receipt,
        "personal" to Icons.Rounded.Celebration,
        "health" to Icons.Rounded.MedicalServices,
        "misc" to Icons.Rounded.Category,
        "salary" to Icons.Rounded.Payments,
        "interest" to Icons.Rounded.Savings,
        "other_income" to Icons.Rounded.AttachMoney,
        "groceries" to Icons.Rounded.ShoppingCart,
        "shopping" to Icons.Rounded.ShoppingBag,
        "cafe" to Icons.Rounded.LocalCafe,
        "fuel" to Icons.Rounded.LocalGasStation,
        "car" to Icons.Rounded.DirectionsCar,
        "travel" to Icons.Rounded.Flight,
        "education" to Icons.Rounded.School,
        "fitness" to Icons.Rounded.FitnessCenter,
        "entertainment" to Icons.Rounded.Movie,
        "gifts" to Icons.Rounded.CardGiftcard,
        "kids" to Icons.Rounded.ChildCare,
        "pets" to Icons.Rounded.Pets,
        "repairs" to Icons.Rounded.Build,
        "work" to Icons.Rounded.Work,
        "mobile" to Icons.Rounded.Smartphone,
        "investment" to Icons.AutoMirrored.Rounded.TrendingUp,
        "bills" to Icons.AutoMirrored.Rounded.ReceiptLong,
    )

    val accounts: Map<String, ImageVector> = linkedMapOf(
        "bank" to Icons.Rounded.AccountBalance,
        "wallet" to Icons.Rounded.AccountBalanceWallet,
        "card" to Icons.Rounded.CreditCard,
        "savings" to Icons.Rounded.Savings,
    )

    val accountLabels: Map<String, String> = mapOf("bank" to "Bank", "wallet" to "Wallet", "card" to "Card", "savings" to "Savings")

    fun category(key: String?): ImageVector = categories[key] ?: Icons.Rounded.Category

    fun account(key: String?): ImageVector = accounts[key] ?: Icons.Rounded.AccountBalance
}
