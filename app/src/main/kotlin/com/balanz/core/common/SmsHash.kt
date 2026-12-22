package com.balanz.core.common

import java.security.MessageDigest

fun smsBodyHash(body: String): String = smsHash("", 0, body)

// sentAt is the service centre time so a live copy and an imported copy hash the same
fun smsHash(sender: String, sentAt: Long, body: String): String {
    val input = "${sender.uppercase()}|$sentAt|${normalize(body)}"
    return MessageDigest.getInstance("SHA-256")
        .digest(input.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}
