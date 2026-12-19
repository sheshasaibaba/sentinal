package com.androidblocker.serious.core.data.repository

import com.androidblocker.serious.core.data.db.AppLimitEntity
import com.androidblocker.serious.core.data.db.BlockLogEntity
import com.androidblocker.serious.core.data.db.BlockedTargetEntity
import com.androidblocker.serious.core.data.db.BlockerDao
import com.androidblocker.serious.core.data.model.AppLimit
import com.androidblocker.serious.core.data.model.BlockLogEntry
import com.androidblocker.serious.core.data.model.BlockSource
import com.androidblocker.serious.core.data.model.BlockedTarget
import com.androidblocker.serious.core.data.model.BlockedTargetType
import com.androidblocker.serious.core.data.model.ResistedTargetStat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

data class PopularAppPreset(
    val displayName: String,
    val canonicalKey: String,
    val packageNames: List<String>,
    val domains: List<String>,
    val isSocialFeed: Boolean = true,
)

object DefaultBlockRules {
    val popularApps: List<PopularAppPreset> = listOf(
        PopularAppPreset(
            displayName = "Instagram",
            canonicalKey = "instagram",
            packageNames = listOf("com.instagram.android", "com.instagram.lite"),
            domains = listOf("instagram.com", "cdninstagram.com", "instagr.am"),
        ),
        PopularAppPreset(
            displayName = "TikTok",
            canonicalKey = "tiktok",
            packageNames = listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go"),
            domains = listOf("tiktok.com", "tiktokcdn.com", "vm.tiktok.com", "m.tiktok.com"),
        ),
        PopularAppPreset(
            displayName = "YouTube",
            canonicalKey = "youtube",
            packageNames = listOf("com.google.android.youtube", "com.google.android.apps.youtube.kids"),
            domains = listOf("youtube.com", "youtu.be", "m.youtube.com", "youtube-nocookie.com"),
        ),
        PopularAppPreset(
            displayName = "Facebook",
            canonicalKey = "facebook",
            packageNames = listOf("com.facebook.katana", "com.facebook.lite"),
            domains = listOf("facebook.com", "fb.com", "m.facebook.com", "fbcdn.net"),
        ),
        PopularAppPreset(
            displayName = "Reddit",
            canonicalKey = "reddit",
            packageNames = listOf("com.reddit.frontpage"),
            domains = listOf("reddit.com", "redd.it", "redditstatic.com", "redditmedia.com"),
        ),
        PopularAppPreset(
            displayName = "X / Twitter",
            canonicalKey = "twitter",
            packageNames = listOf("com.twitter.android", "com.twitter.android.lite"),
            domains = listOf("x.com", "twitter.com", "t.co", "twimg.com"),
        ),
        PopularAppPreset(
            displayName = "Snapchat",
            canonicalKey = "snapchat",
            packageNames = listOf("com.snapchat.android"),
            domains = listOf("snapchat.com", "sc-cdn.net"),
        ),
        PopularAppPreset(
            displayName = "Threads",
            canonicalKey = "threads",
            packageNames = listOf("com.instagram.barcelona"),
            domains = listOf("threads.net", "threads.com"),
        ),
        PopularAppPreset(
            displayName = "Twitch",
            canonicalKey = "twitch",
            packageNames = listOf("tv.twitch.android.app"),
            domains = listOf("twitch.tv", "m.twitch.tv"),
            isSocialFeed = false,
        ),
        PopularAppPreset(
            displayName = "Discord",
            canonicalKey = "discord",
            packageNames = listOf("com.discord"),
            domains = listOf("discord.com", "discord.gg", "discordapp.com"),
            isSocialFeed = false,
        ),
        PopularAppPreset(
            displayName = "Pinterest",
            canonicalKey = "pinterest",
            packageNames = listOf("com.pinterest"),
            domains = listOf("pinterest.com", "pin.it"),
            isSocialFeed = false,
        ),
        PopularAppPreset(
            displayName = "Netflix",
            canonicalKey = "netflix",
            packageNames = listOf("com.netflix.mediaclient"),
            domains = listOf("netflix.com"),
            isSocialFeed = false,
        ),
    )

    val domains: List<String> = listOf(
        "reddit.com",
        "redd.it",
        "redditstatic.com",
        "redditmedia.com",
    )

    val keywords: List<String> = listOf(
        "reddit",
        "com.reddit.frontpage",
    )

    private val presetAliases: Map<String, PopularAppPreset> = buildMap {
        for (preset in popularApps) {
            put(preset.canonicalKey, preset)
            put(sanitizeName(preset.displayName), preset)
        }
        popularApps.firstOrNull { it.canonicalKey == "twitter" }?.let {
            put("x", it)
            put("xtwitter", it)
        }
        popularApps.firstOrNull { it.canonicalKey == "facebook" }?.let {
            put("fb", it)
        }
        popularApps.firstOrNull { it.canonicalKey == "instagram" }?.let {
            put("ig", it)
            put("insta", it)
        }
        popularApps.firstOrNull { it.canonicalKey == "youtube" }?.let {
            put("yt", it)
        }
    }

    private fun sanitizeName(raw: String): String =
        raw.trim().lowercase().replace(Regex("[^a-z0-9]"), "")

    fun findPreset(appName: String): PopularAppPreset? =
        presetAliases[sanitizeName(appName)]

    fun normalizeDomainPattern(raw: String): String {
        return raw.trim()
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore(":")
            .trimEnd('.')
    }

    fun deriveDomainsForAppName(appName: String): Set<String> {
        val preset = findPreset(appName)
        if (preset != null) return preset.domains.toSet()
        val clean = sanitizeName(appName)
        if (clean.length < 2) return emptySet()
        return setOf("$clean.com")
    }

    fun derivePackageNamesForAppName(appName: String): Set<String> {
        return findPreset(appName)?.packageNames?.toSet().orEmpty()
    }
}

interface BlocklistRepository {
    fun observeAppLimits(): Flow<List<AppLimit>>
    fun observeBlockedTargets(type: BlockedTargetType): Flow<List<BlockedTarget>>
    fun observeAllBlockedTargets(): Flow<List<BlockedTarget>>
    fun observeEnabledDomainPatterns(): Flow<Set<String>>
    fun observeEnabledKeywords(): Flow<Set<String>>
    fun observeRecentLogs(limit: Int = 50): Flow<List<BlockLogEntry>>
    fun observeTodayBlockCount(startOfDayEpochMs: Long): Flow<Int>
    fun observeMostResistedTargets(sinceEpochMs: Long, limit: Int = 4): Flow<List<ResistedTargetStat>>

    suspend fun seedDefaultsIfEmpty()
    suspend fun setAppLimit(
        packageName: String,
        appName: String,
        dailyLimitMinutes: Int,
        usedMinutesToday: Int = 0,
    )
    suspend fun syncDailyAppUsage(
        usageMinutesByPackage: Map<String, Int>,
        todayDate: String = LocalDate.now().toString(),
    )
    suspend fun deleteAppLimit(packageName: String)

    suspend fun addBlockedTarget(rawValue: String, type: BlockedTargetType): Boolean
    suspend fun deleteBlockedTarget(id: Long)

    suspend fun recordBlockEvent(target: String, source: BlockSource)
    suspend fun clearLogs()
}

class RoomBlocklistRepository(
    private val dao: BlockerDao,
) : BlocklistRepository {

    @Volatile
    private var logWriteCounter = 0

    override fun observeAppLimits(): Flow<List<AppLimit>> =
        dao.observeAppLimits().map { list ->
            list.map {
                AppLimit(
                    packageName = it.packageName,
                    appName = it.appName,
                    dailyLimitMinutes = it.dailyLimitMinutes,
                    usedMinutesToday = it.usedMinutesToday,
                    lastResetDate = it.lastResetDate,
                    isBlocked = it.isBlocked,
                )
            }
        }

    override fun observeBlockedTargets(type: BlockedTargetType): Flow<List<BlockedTarget>> =
        dao.observeBlockedTargetsByType(type).map { list ->
            list.map {
                BlockedTarget(
                    id = it.id,
                    value = it.value,
                    type = it.type,
                    createdAt = it.createdAt,
                )
            }
        }

    override fun observeAllBlockedTargets(): Flow<List<BlockedTarget>> =
        dao.observeAllBlockedTargets().map { list ->
            list.map {
                BlockedTarget(
                    id = it.id,
                    value = it.value,
                    type = it.type,
                    createdAt = it.createdAt,
                )
            }
        }

    override fun observeEnabledDomainPatterns(): Flow<Set<String>> =
        dao.observeAllBlockedTargets().map { targets ->
            buildSet {
                for (target in targets) {
                    when (target.type) {
                        BlockedTargetType.WEBSITE -> {
                            val normalized = DefaultBlockRules.normalizeDomainPattern(target.value)
                            if (normalized.isNotBlank()) add(normalized)
                        }
                        BlockedTargetType.UNINSTALLED_APP -> {
                            addAll(DefaultBlockRules.deriveDomainsForAppName(target.value))
                        }
                    }
                }
            }
        }

    override fun observeEnabledKeywords(): Flow<Set<String>> =
        dao.observeBlockedTargetsByType(BlockedTargetType.UNINSTALLED_APP).map { targets ->
            buildSet {
                for (target in targets) {
                    val trimmed = target.value.trim().lowercase()
                    if (trimmed.length >= 2) {
                        add(trimmed)
                        // Also include exact known Android package IDs (e.g. TikTok -> com.zhiliaoapp.musically)
                        // and canonical search keyword (e.g. "X / Twitter" -> "twitter") for Play Store & direct launches.
                        DefaultBlockRules.findPreset(trimmed)?.let { preset ->
                            add(preset.canonicalKey)
                            addAll(preset.packageNames)
                        }
                    }
                }
            }
        }

    override fun observeRecentLogs(limit: Int): Flow<List<BlockLogEntry>> =
        dao.observeRecentLogs(limit).map { list ->
            list.map {
                BlockLogEntry(
                    id = it.id,
                    target = it.target,
                    source = runCatching { BlockSource.valueOf(it.source) }
                        .getOrDefault(BlockSource.DNS_VPN),
                    timestampEpochMs = it.timestampEpochMs,
                )
            }
        }

    override fun observeTodayBlockCount(startOfDayEpochMs: Long): Flow<Int> =
        dao.observeBlockCountSince(startOfDayEpochMs)

    override fun observeMostResistedTargets(sinceEpochMs: Long, limit: Int): Flow<List<ResistedTargetStat>> =
        dao.observeMostResistedTargets(sinceEpochMs, limit).map { rows ->
            rows.map { ResistedTargetStat(target = it.target, count = it.count) }
        }

    override suspend fun seedDefaultsIfEmpty() {
        if (dao.countBlockedTargets() == 0) {
            dao.insertBlockedTargets(
                listOf(
                    BlockedTargetEntity(value = "Reddit", type = BlockedTargetType.UNINSTALLED_APP),
                    BlockedTargetEntity(value = "reddit.com", type = BlockedTargetType.WEBSITE),
                    BlockedTargetEntity(value = "redd.it", type = BlockedTargetType.WEBSITE),
                ),
            )
        }
    }

    override suspend fun setAppLimit(
        packageName: String,
        appName: String,
        dailyLimitMinutes: Int,
        usedMinutesToday: Int,
    ) {
        val safeLimit = dailyLimitMinutes.coerceAtLeast(0)
        val today = LocalDate.now().toString()
        // Re-saving a limit must never refund minutes already consumed today (bypass vector).
        val existing = dao.getAllAppLimitsSnapshot().firstOrNull { it.packageName == packageName }
        val carriedUsage = if (existing != null && existing.lastResetDate >= today) {
            existing.usedMinutesToday
        } else {
            0
        }
        val used = maxOf(usedMinutesToday, carriedUsage).coerceAtLeast(0)
        dao.upsertAppLimit(
            AppLimitEntity(
                packageName = packageName,
                appName = appName,
                dailyLimitMinutes = safeLimit,
                usedMinutesToday = used,
                lastResetDate = maxOf(today, existing?.lastResetDate ?: today),
                isBlocked = safeLimit == 0 || used >= safeLimit,
            ),
        )
    }

    override suspend fun syncDailyAppUsage(
        usageMinutesByPackage: Map<String, Int>,
        todayDate: String,
    ) {
        val currentLimits = dao.getAllAppLimitsSnapshot()
        for (entity in currentLimits) {
            // ISO dates compare lexicographically; only roll forward so moving the system clock
            // backwards cannot reset today's consumed allowance.
            val isNewDay = todayDate > entity.lastResetDate
            val reportedMinutes = usageMinutesByPackage[entity.packageName] ?: 0
            val nextUsed = if (isNewDay) {
                reportedMinutes.coerceAtLeast(0)
            } else {
                maxOf(entity.usedMinutesToday, reportedMinutes).coerceAtLeast(0)
            }
            val nextBlocked = entity.dailyLimitMinutes == 0 || nextUsed >= entity.dailyLimitMinutes
            if (isNewDay || nextUsed != entity.usedMinutesToday || nextBlocked != entity.isBlocked) {
                dao.upsertAppLimit(
                    entity.copy(
                        usedMinutesToday = nextUsed,
                        lastResetDate = maxOf(todayDate, entity.lastResetDate),
                        isBlocked = nextBlocked,
                    ),
                )
            }
        }
    }

    override suspend fun deleteAppLimit(packageName: String) {
        dao.deleteAppLimit(packageName)
    }

    override suspend fun addBlockedTarget(rawValue: String, type: BlockedTargetType): Boolean {
        val cleaned = when (type) {
            BlockedTargetType.WEBSITE -> DefaultBlockRules.normalizeDomainPattern(rawValue)
            BlockedTargetType.UNINSTALLED_APP -> rawValue.trim()
        }
        if (type == BlockedTargetType.WEBSITE && (!cleaned.contains(".") || cleaned.length < 3)) {
            return false
        }
        if (type == BlockedTargetType.UNINSTALLED_APP && cleaned.length < 2) {
            return false
        }
        return dao.insertBlockedTarget(
            BlockedTargetEntity(value = cleaned, type = type),
        ) != -1L
    }

    override suspend fun deleteBlockedTarget(id: Long) {
        dao.deleteBlockedTarget(id)
    }

    override suspend fun recordBlockEvent(target: String, source: BlockSource) {
        dao.insertLog(BlockLogEntity(target = target, source = source.name))
        if (++logWriteCounter % LOG_PRUNE_EVERY == 0) dao.pruneLogs(MAX_LOG_ROWS)
    }

    override suspend fun clearLogs() {
        dao.clearLogs()
    }

    private companion object {
        const val MAX_LOG_ROWS = 500
        const val LOG_PRUNE_EVERY = 25
    }
}
