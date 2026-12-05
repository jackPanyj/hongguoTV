// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.core

import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool

/**
 * One idle-connection pool for the small auxiliary clients (account, artwork, comments, updates,
 * relay). Each client still owns its dispatcher, so cancelling or shutting one down never touches
 * another client's calls; only idle keep-alive sockets and TLS sessions are reused, which saves
 * handshakes and sockets on a slow TV. Never call evictAll() on this pool from a single client.
 */
object SharedHttp {
    @JvmStatic val pool = ConnectionPool(6, 2, TimeUnit.MINUTES)
}
