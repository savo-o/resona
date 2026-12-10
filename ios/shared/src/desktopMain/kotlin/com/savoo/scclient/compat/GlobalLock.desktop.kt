package com.savoo.scclient.compat

import java.util.concurrent.locks.ReentrantLock

actual object GlobalLock {
    private val lock = ReentrantLock()
    actual fun lock() = lock.lock()
    actual fun unlock() = lock.unlock()
}
