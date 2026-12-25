package com.sentinel.app.core.data.repository

import com.sentinel.app.core.data.db.AppLimitEntity
import com.sentinel.app.core.data.db.BlockLogEntity
import com.sentinel.app.core.data.db.BlockedTargetEntity
import com.sentinel.app.core.data.db.BlockerDao
import com.sentinel.app.core.data.model.AppLimit
import com.sentinel.app.core.data.model.BlockLogEntry
import com.sentinel.app.core.data.model.BlockSource
import com.sentinel.app.core.data.model.BlockedTarget
import com.sentinel.app.core.data.model.BlockedTargetType
import com.sentinel.app.core.data.model.ResistedTargetStat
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

    /**
     * Built-in Adult Content blocklist (enabled by default while Sentinel Shield is active).
     * Covers major Western, Indian, and Asian adult domains; DomainMatcher matches all subdomains.
     */
    val adultDomains: Set<String> = setOf(
        // Western / Global
        "pornhub.com", "pornhubpremium.com", "xvideos.com", "xvideos2.com", "xvideos3.com",
        "xnxx.com", "xnxx2.com", "xnxx3.com", "xhamster.com", "xhamster.desi", "xhamster2.com",
        "xhamster3.com", "xhamster42.desi", "redtube.com", "youporn.com", "tube8.com",
        "spankbang.com", "eporner.com", "txxx.com", "hclips.com", "upornia.com",
        "beeg.com", "hqporner.com", "tnaflix.com", "drtuber.com", "porn.com",
        "porntrex.com", "pornone.com", "porndoe.com", "pornzog.com", "pornhat.com",
        "motherless.com", "daftsex.com", "sxyprn.com", "vporn.com", "nuvid.com",
        "sunporno.com", "gotporn.com", "fapello.com", "coomer.su", "kemono.su",
        "onlyfans.com", "fansly.com", "chaturbate.com", "stripchat.com", "bongacams.com",
        "livejasmin.com", "cam4.com", "myfreecams.com", "camsoda.com", "flirt4free.com",
        "brazzers.com", "bangbros.com", "realitykings.com", "naughtyamerica.com",
        "mofos.com", "vixen.com", "blacked.com", "tushy.com", "deeper.com",
        "evilangel.com", "kink.com", "manyvids.com", "clips4sale.com", "iwantclips.com",
        "literotica.com", "rule34.xxx", "rule34video.com", "e621.net", "gelbooru.com",
        "danbooru.donmai.us", "nhentai.net", "hentaihaven.xxx", "hanime.tv", "hitomi.la",
        "e-hentai.org", "exhentai.org", "luscious.net", "multporn.net", "8muses.com",
        "sex.com", "youjizz.com", "jizzbunker.com", "fux.com", "thumbzilla.com",
        "zbporn.com", "4tube.com", "fapvid.com", "fuq.com", "alohatube.com",
        "efukt.com", "heavy-r.com", "yespornplease.sexy", "anyporn.com", "iceporn.com",
        // Indian / South Asian
        "desipapa.com", "desixnxx.net", "desiporn.tube", "indianpornvideos.com",
        "indianpornvideos2.com", "fsiblog.cc", "fsiblog5.com", "antarvasna.com",
        "antarvasna3.com", "antarvasnaphotos.com", "bhabhixxx.com", "desibhabhi.net",
        "kamababa.com", "kamababa2.com", "kamababa.desi", "masalaseen.com",
        "masaladesi.com", "mallu.desi", "mallusex.net", "tamilsex.net", "telugusex.net",
        "hindisex.net", "xossip.com", "xforum.live", "exbii.com", "indiansexstories.net",
        "indiansexstories2.net", "desisexstories.net", "ullu.app", "kooku.app",
        "hotshots.app", "desitales2.com", "sexvid.xxx", "xxxbp.tv", "bfsex.net",
        "indiangilma.com", "desijugaad.net", "desimms.com", "mmsbee.com", "desikahani.net",
        "mastkahani.com", "hindipornvideos.com", "indiansexmms.net", "desifakes.com",
        // Asian / East & Southeast Asian
        "javhd.com", "javbus.com", "javdb.com", "javlibrary.com", "javmost.com",
        "javdoe.com", "javguru.com", "jav.guru", "javgg.net", "javbangers.com",
        "missav.com", "missav.ws", "missav.ai", "jable.tv", "netflav.com",
        "supjav.com", "hpjav.tv", "avgle.com", "av01.tv", "avtb.net",
        "caribbeancom.com", "1pondo.tv", "tokyo-hot.com", "heyzo.com", "dmm.co.jp",
        "r18.com", "fc2.com", "thisav.com", "91porn.com", "caoliu.com",
        "t66y.com", "sis001.com", "javfree.me", "javfor.me", "javfinder.la",
        "asianporn.com", "asianssex.com", "koreanbj.club", "kpopdeepfakes.net",
        "javct.net", "javstream.tv", "javcl.com", "javsub.co", "javtiful.com",
        "watchjavonline.com", "bestjavporn.com", "vjav.com", "njav.tv", "123av.com",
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

    /** Primary user-facing website domains to show in the Blocked Websites list for an app. */
    fun primaryDomainsForAppName(appName: String): List<String> {
        val preset = findPreset(appName)
        if (preset != null) {
            return when (preset.canonicalKey) {
                "twitter" -> listOf("x.com", "twitter.com")
                "threads" -> listOf("threads.net", "threads.com")
                else -> preset.domains.take(1)
            }
        }
        val clean = sanitizeName(appName)
        if (clean.length < 2) return emptyList()
        return listOf("$clean.com")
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
    fun observeWebsiteBlockCountSince(sinceEpochMs: Long): Flow<Int> = kotlinx.coroutines.flow.flowOf(0)
    fun observeAppBlockCountSince(sinceEpochMs: Long): Flow<Int> = kotlinx.coroutines.flow.flowOf(0)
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
    suspend fun clearRecentLogDetails()
    suspend fun clearLogs()
}

class RoomBlocklistRepository(
    private val dao: BlockerDao,
) : BlocklistRepository {

    private val logWriteCounter = java.util.concurrent.atomic.AtomicInteger(0)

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
                    val trimmed = target.value.trim().lowercase(java.util.Locale.ROOT)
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

    override fun observeWebsiteBlockCountSince(sinceEpochMs: Long): Flow<Int> =
        dao.observeWebsiteBlockCountSince(sinceEpochMs)

    override fun observeAppBlockCountSince(sinceEpochMs: Long): Flow<Int> =
        dao.observeAppBlockCountSince(sinceEpochMs)

    override fun observeMostResistedTargets(sinceEpochMs: Long, limit: Int): Flow<List<ResistedTargetStat>> =
        dao.observeMostResistedTargets(sinceEpochMs, limit).map { rows ->
            rows.map { ResistedTargetStat(target = it.target, count = it.count) }
        }

    override suspend fun seedDefaultsIfEmpty() {
        // Fresh installs start clean with zero pre-blocked apps or websites; users choose their own rules.
    }

    override suspend fun setAppLimit(
        packageName: String,
        appName: String,
        dailyLimitMinutes: Int,
        usedMinutesToday: Int,
    ) {
        dao.setAppLimitAtomic(
            packageName = packageName,
            appName = appName,
            dailyLimitMinutes = dailyLimitMinutes,
            usedMinutesToday = usedMinutesToday,
            todayDate = LocalDate.now().toString(),
        )
    }

    override suspend fun syncDailyAppUsage(
        usageMinutesByPackage: Map<String, Int>,
        todayDate: String,
    ) {
        dao.syncDailyAppUsageAtomic(
            usageMinutesByPackage = usageMinutesByPackage,
            todayDate = todayDate,
        )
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
        if (type == BlockedTargetType.UNINSTALLED_APP && dao.existsTargetIgnoreCase(cleaned, type)) {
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
        // Prune on first write per process and every LOG_PRUNE_EVERY writes thereafter so frequent
        // process restarts cannot allow block_logs to grow without bound.
        if (logWriteCounter.incrementAndGet() % LOG_PRUNE_EVERY == 1) {
            dao.pruneLogs(MAX_LOG_ROWS)
        }
    }

    override suspend fun clearRecentLogDetails() {
        dao.redactLogDetails()
    }

    override suspend fun clearLogs() {
        dao.clearLogs()
    }

    private companion object {
        const val MAX_LOG_ROWS = 500
        const val LOG_PRUNE_EVERY = 25
    }
}
