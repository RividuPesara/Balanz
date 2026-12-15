package com.balanz.core.data

import javax.inject.Inject

open class Clock @Inject constructor() {
    open fun now(): Long = System.currentTimeMillis()
}
