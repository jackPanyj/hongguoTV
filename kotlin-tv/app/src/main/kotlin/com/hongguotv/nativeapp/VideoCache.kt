// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.content.Context
import android.util.Log
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * Disk cache of watched video bytes, stored exactly as the CDN serves them (still encrypted), so
 * replays and backward seeks skip the network. Least-recently-used entries go first when full. It
 * lives in cacheDir, so the system may also reclaim it when storage runs low.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object VideoCache {
    const val MAX_BYTES = 1024L * 1024 * 1024

    @Volatile private var instance: Cache? = null
    @Volatile private var failed = false

    // The file-backed index avoids SQLite entirely: lighter on low-end TVs and testable on any JVM.
    @Suppress("DEPRECATION", "UNUSED_PARAMETER")
    fun create(context: Context, dir: File, maxBytes: Long): SimpleCache =
        SimpleCache(dir, LeastRecentlyUsedCacheEvictor(maxBytes))

    /** One instance per process (SimpleCache locks its folder); null if the cache cannot open. */
    fun get(context: Context): Cache? {
        instance?.let { return it }
        if (failed) return null
        return synchronized(this) {
            instance ?: runCatching {
                create(context.applicationContext, File(context.applicationContext.cacheDir, "video"), MAX_BYTES)
            }.onFailure {
                failed = true
                Log.w("HongguoTV", "Video cache unavailable; playing from network only", it)
            }.getOrNull()?.also { instance = it }
        }
    }

    fun usedBytes(context: Context): Long = get(context)?.cacheSpace ?: 0L

    /** Removes every cached episode. Call off the main thread. */
    fun clear(context: Context) {
        val cache = get(context) ?: return
        cache.keys.toList().forEach { key -> runCatching { cache.removeResource(key) } }
    }
}
