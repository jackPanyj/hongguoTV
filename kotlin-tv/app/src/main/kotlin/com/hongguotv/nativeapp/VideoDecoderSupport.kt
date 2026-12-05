// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import android.media.MediaCodecInfo.CodecProfileLevel
import com.hongguotv.core.VideoTracks

@UnstableApi
internal fun VideoTracks.Track.videoFormat(): Format = Format.Builder()
    .setSampleMimeType(CodecCapabilities.mime(fourcc)).setCodecs(codecs)
    .setWidth(width).setHeight(height).build()

/** Software may ignore an overstated level, but a known profile/size mismatch is not equivalent. */
@UnstableApi
internal fun supportsSoftwareProfile(codec: MediaCodecInfo, format: Format): Boolean =
    codec.softwareOnly &&
        (codec.profileLevels.isEmpty() || codec.isFormatFunctionallySupported(format))

@UnstableApi
internal fun supportsSoftwareFormat(codec: MediaCodecInfo, format: Format): Boolean =
    supportsSoftwareProfile(codec, format) &&
        (format.width <= 0 || format.height <= 0 || codec.capabilities?.videoCapabilities == null ||
            codec.isVideoSizeAndRateSupportedV21(format.width, format.height, format.frameRate.toDouble()))

/**
 * "Force software" is only honoured when the device has a software decoder for this MIME type.
 * Some TV ROMs remove the platform HEVC software decoder; refusing hardware there would make
 * every episode unplayable instead of merely slower.
 */
internal fun <T> effectiveDecoderMode(
    mode: VideoDecoderMode,
    candidates: List<T>,
    softwareOnly: (T) -> Boolean,
): VideoDecoderMode =
    if (mode == VideoDecoderMode.SOFTWARE_ONLY && candidates.none(softwareOnly)) VideoDecoderMode.AUTOMATIC else mode

/** The decoders Media3 may consider for capabilities and initialization in [mode]. */
internal fun <T> selectableVideoDecoders(
    candidates: List<T>,
    mode: VideoDecoderMode,
    softwareOnly: (T) -> Boolean,
): List<T> =
    if (effectiveDecoderMode(mode, candidates, softwareOnly) == VideoDecoderMode.SOFTWARE_ONLY) candidates.filter(softwareOnly)
    else candidates

@UnstableApi
internal fun videoDecoderCandidates(
    candidates: List<MediaCodecInfo>,
    format: Format,
    requestedMode: VideoDecoderMode,
): List<MediaCodecInfo> = videoDecoderCandidatesIn(
    candidates, format, effectiveDecoderMode(requestedMode, candidates) { it.softwareOnly })

@UnstableApi
private fun videoDecoderCandidatesIn(
    candidates: List<MediaCodecInfo>,
    format: Format,
    mode: VideoDecoderMode,
): List<MediaCodecInfo> = orderVideoDecoders(
    candidates.filter {
        if (it.softwareOnly) supportsSoftwareFormat(it, format) else mode != VideoDecoderMode.SOFTWARE_ONLY
    },
    { it.softwareOnly }, { it.hardwareAccelerated }, { it.isFormatSupported(format) },
) { supportsCompatibleHevc(it, format, mode) }

/** The source commonly declares Main@L6.2 even for small SDR video. Only relax that known
 * declaration, within 1080P/30fps and the decoder's actual profile/size/rate capabilities.
 * Low-memory limits and runtime software fallback still apply before/after codec creation. */
@UnstableApi
internal fun supportsCompatibleHevc(codec: MediaCodecInfo, format: Format, mode: VideoDecoderMode): Boolean {
    if (mode == VideoDecoderMode.SOFTWARE_ONLY) return false
    if (mode == VideoDecoderMode.COMPATIBLE_HARDWARE) return supportsHevcWithoutLevel(codec, format)
    val profile = MediaCodecUtil.getCodecProfileAndLevel(format) ?: return false
    if (profile.first != CodecProfileLevel.HEVCProfileMain ||
        profile.second != CodecProfileLevel.HEVCMainTierLevel62 ||
        minOf(format.width, format.height) !in 1..1080 || maxOf(format.width, format.height) > 1920 ||
        format.frameRate > MAX_COMPATIBLE_HEVC_FPS) return false
    // Missing frame rate is not permission to skip the device's rate limit.
    return supportsHevcWithoutLevel(codec,
        if (format.frameRate <= 0) format.buildUpon().setFrameRate(30f).build() else format)
}

/** 30 fps nominal; MP4 timescales often round to values such as 30.000002. */
private const val MAX_COMPATIBLE_HEVC_FPS = 30.05f

internal data class VideoDecoderSupport(val playable: Boolean, val softwareOnly: Boolean)

@UnstableApi
internal fun videoDecoderSupport(track: VideoTracks.Track, mode: VideoDecoderMode): VideoDecoderSupport =
    try {
        val format = track.videoFormat()
        val mime = format.sampleMimeType
        // Existing size probing remains the fallback for containers without a usable HEVC record.
        if (mime != MimeTypes.VIDEO_H265 || track.codecs == null) {
            VideoDecoderSupport(CodecCapabilities.supports(track), mode == VideoDecoderMode.SOFTWARE_ONLY)
        } else {
            val candidates = videoDecoderCandidates(MediaCodecSelector.DEFAULT.getDecoderInfos(mime, false, false), format, mode)
            VideoDecoderSupport(candidates.isNotEmpty(), candidates.isNotEmpty() && candidates.all { it.softwareOnly })
        }
    } catch (_: Exception) {
        // A broken ROM query must not become a global ban. The renderer applies the final filter.
        VideoDecoderSupport(CodecCapabilities.supports(track), mode == VideoDecoderMode.SOFTWARE_ONLY)
    }

@UnstableApi
internal fun hasSoftwareVideoDecoder(format: Format?): Boolean = format?.sampleMimeType?.let { mime ->
    runCatching {
        // The retry opens and validates a new rendition. A decoder that cannot handle the failed
        // large frame can still play a lower tier; keep size checks in preflight and the renderer.
        MediaCodecSelector.DEFAULT.getDecoderInfos(mime, false, false).any { supportsSoftwareProfile(it, format) }
    }.getOrDefault(false)
} == true

@UnstableApi
internal fun acceptsPlaybackTrack(
    track: VideoTracks.Track?,
    safety: PlaybackSafetyPolicy,
    mode: VideoDecoderMode,
    failureScope: String,
    automaticQuality: Boolean = true,
): Boolean {
    if (track == null) return !automaticQuality || safety.accepts(null, mode == VideoDecoderMode.SOFTWARE_ONLY)
    if (automaticQuality && !CodecCapabilities.supports(track, failureScope)) return false
    val support = videoDecoderSupport(track, mode)
    return support.playable && (!automaticQuality || safety.accepts(track, support.softwareOnly))
}
