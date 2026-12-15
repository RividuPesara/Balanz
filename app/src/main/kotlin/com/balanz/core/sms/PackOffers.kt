package com.balanz.core.sms

import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.RuleRepo
import com.balanz.core.model.CategoryKind
import com.balanz.core.rules.RulePacks
import javax.inject.Inject

data class PackOffer(val sender: String, val ruleNames: List<String>)

class PackOffers @Inject constructor(private val rules: RuleRepo, private val categories: CategoryRepo) {

    suspend fun offerFor(sender: String): PackOffer? {
        val s = sender.trim()
        if (s.isEmpty()) return null
        val pack = RulePacks.forSender(s)
        val packId = pack.firstOrNull()?.packId ?: return null
        if (rules.forSender(s).any { it.packId == packId }) return null
        return PackOffer(s, pack.map { it.name })
    }

    suspend fun accept(offer: PackOffer) {
        val interest = categories.findActive("Interest", CategoryKind.INCOME)?.id
        rules.addPack(RulePacks.forSender(offer.sender, interest))
    }
}
