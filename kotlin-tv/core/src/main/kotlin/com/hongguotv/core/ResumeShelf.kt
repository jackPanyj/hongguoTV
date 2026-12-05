package com.hongguotv.core

/**
 * 首页「接着看」：本机进度与账号云端进度按剧合并，较新的一方胜出，按最近观看排序。
 * 云端记录没有 completed 标记，按播放位置推断；整部看完的剧不再出现。
 */
object ResumeShelf {
    /** 播到这个比例以上视为这一集看完了。 */
    private const val EPISODE_DONE = 0.95

    fun merge(
        local: List<BackupProgress>,
        cloud: List<CloudProgress>,
        watched: (String) -> Boolean = { false },
    ): List<BackupProgress> {
        val newest = LinkedHashMap<String, BackupProgress>()
        val candidates = local + cloud.mapNotNull(::fromCloud)
        for (item in candidates) {
            val id = item.series.id
            if (id.isBlank()) continue
            val known = newest[id]
            if (known == null || item.updatedAt > known.updatedAt) newest[id] = item
        }
        return newest.values
            .filterNot { watched(it.series.id) }
            .sortedByDescending { it.updatedAt }
    }

    internal fun fromCloud(cloud: CloudProgress): BackupProgress? {
        val done = cloud.duration > 0 && cloud.position >= cloud.duration * EPISODE_DONE
        // 最后一集也看完了：整部剧结束，不再提示接着看。
        if (done && cloud.episodeCount > 0 && cloud.episodeIndex + 1 >= cloud.episodeCount) return null
        return BackupProgress(
            cloud.series,
            cloud.episodeId,
            cloud.episodeIndex,
            cloud.position,
            cloud.duration,
            done,
            cloud.updatedAt,
        )
    }
}
