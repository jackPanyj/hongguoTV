// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

// 视频数据源适配：连接播放器读取请求与底层视频数据处理。

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp4.Mp4Extractor
import com.hongguotv.core.PlaybackDiagnosticException
import com.hongguotv.core.RemoteVideo
import java.io.IOException

/** Identify disposable samples so the video renderer can catch up before decoding them. */
@androidx.media3.common.util.UnstableApi
internal fun playbackSourceFactory(dataSource: DataSource.Factory) =
    ProgressiveMediaSource.Factory(
        dataSource,
        DefaultExtractorsFactory().setMp4ExtractorFlags(
            Mp4Extractor.FLAG_READ_WITHIN_GOP_SAMPLE_DEPENDENCIES or
                Mp4Extractor.FLAG_READ_WITHIN_GOP_SAMPLE_DEPENDENCIES_H265
        ),
    )

/**
 * Player-facing source: reads raw (encrypted) bytes, optionally through the disk [cache], and
 * decrypts them in the player's buffer. The cache therefore only ever stores CDN bytes.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class VideoDataSource(private val video: RemoteVideo, cache: Cache? = null) : BaseDataSource(true) {
    private val upstream: DataSource =
        if (cache == null) RawVideoDataSource(video)
        else {
            val key = video.contentKey()
            if (key == null) RawVideoDataSource(video)
            else CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory { RawVideoDataSource(video) }
                // Signed CDN URLs expire and change; the media's own identity keys the cache.
                .setCacheKeyFactory { key }
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
        }
    private val decryptor = video.decryptor()
    private var position = 0L
    private var opened = false

    override fun open(spec: DataSpec): Long {
        transferInitializing(spec)
        position = spec.position
        val length = upstream.open(spec)
        opened = true
        transferStarted(spec)
        return length
    }

    override fun read(target: ByteArray, targetOffset: Int, length: Int): Int {
        if (length == 0) return 0
        val n = upstream.read(target, targetOffset, length)
        if (n == C.RESULT_END_OF_INPUT) return n
        video.decryptInPlace(target, targetOffset, n, position, decryptor)
        position += n
        bytesTransferred(n)
        return n
    }

    override fun getUri() = upstream.uri

    override fun close() {
        try {
            upstream.close()
        } finally {
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}

/** Raw CDN bytes: the prepared prefix first, then bounded 1 MiB HTTP ranges. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class RawVideoDataSource(private val video: RemoteVideo) : BaseDataSource(true) {
    private var position = 0L
    private var remaining = 0L
    private var reader: java.io.InputStream? = null
    private var rangeRemaining = 0
    private var opened = false
    private var uri: Uri? = null

    override fun open(spec: DataSpec): Long {
        reader?.close()
        reader = null
        rangeRemaining = 0
        transferInitializing(spec)
        uri = spec.uri
        position = spec.position
        if (position > video.total) throw java.io.IOException("读取位置超出视频长度")
        remaining =
            if (spec.length == C.LENGTH_UNSET.toLong()) video.total - position
            else minOf(spec.length, video.total - position)
        opened = true
        transferStarted(spec)
        return remaining
    }

    override fun read(target: ByteArray, targetOffset: Int, length: Int): Int = try {
        readSegment(target, targetOffset, length)
    } catch (error: IOException) {
        error.addSuppressed(PlaybackDiagnosticException("stage=media-range"))
        throw error
    }

    private fun readSegment(target: ByteArray, targetOffset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val cached = if (reader == null) video.cachedBytes(position) else 0
        val count =
            if (cached > 0) {
                val bytes =
                    video.cachedRaw(position, minOf(length.toLong(), cached.toLong(), remaining, 32 * 1024L).toInt())
                bytes.copyInto(target, targetOffset)
                bytes.size
            } else {
                if (reader == null) {
                    // 1 MiB ranges halve the request count; seeks cancel the unread rest anyway.
                    rangeRemaining = minOf(1024 * 1024L, remaining).toInt()
                    reader = video.openRawRead(position, rangeRemaining)
                }
                val n =
                    reader!!.read(
                        target,
                        targetOffset,
                        minOf(length.toLong(), remaining, rangeRemaining.toLong()).toInt(),
                    )
                if (n <= 0) throw java.io.EOFException("视频分段意外结束")
                rangeRemaining -= n
                if (rangeRemaining == 0) {
                    reader?.close()
                    reader = null
                }
                n
            }
        position += count
        remaining -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri() = uri

    override fun close() {
        try {
            reader?.close()
        } finally {
            reader = null
            uri = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}
