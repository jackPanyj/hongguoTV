// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.core

import java.net.Socket
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Whole-connection deadline for the single-threaded LAN helpers. soTimeout only bounds the gap
 * between bytes, so a client trickling one byte per second could otherwise hold the only worker
 * for hours; closing the socket at the deadline unblocks the pending read.
 */
internal object ConnectionDeadline {
    private val timer =
        ScheduledThreadPoolExecutor(1) { runnable ->
            Thread(runnable, "hongguotv-lan-deadline").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }

    fun <T> guard(socket: Socket, millis: Long, block: () -> T): T {
        val expiry = timer.schedule({ runCatching { socket.close() } }, millis, TimeUnit.MILLISECONDS)
        try {
            return block()
        } finally {
            expiry.cancel(false)
        }
    }
}
