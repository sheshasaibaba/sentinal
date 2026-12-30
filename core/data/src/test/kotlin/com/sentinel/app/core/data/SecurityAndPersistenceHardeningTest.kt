package com.sentinel.app.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.sentinel.app.core.data.datastore.RecoveryTimerBackupStore
import com.sentinel.app.core.data.datastore.SettingsDataStore
import com.sentinel.app.core.data.security.RecoveryTimerEngine
import com.sentinel.app.core.data.security.RecoveryTimerState
import com.sentinel.app.core.data.db.AppLimitEntity
import com.sentinel.app.core.data.db.BlockLogEntity
import com.sentinel.app.core.data.db.BlockedTargetEntity
import com.sentinel.app.core.data.db.BlockerDao
import com.sentinel.app.core.data.db.BlockerDatabase
import com.sentinel.app.core.data.db.BlockerTypeConverters
import com.sentinel.app.core.data.db.ResistedTargetRow
import com.sentinel.app.core.data.model.BlockSource
import com.sentinel.app.core.data.model.BlockedTargetType
import com.sentinel.app.core.data.model.FocusSchedule
import com.sentinel.app.core.data.model.ThemeMode
import com.sentinel.app.core.data.repository.RoomBlocklistRepository
import com.sentinel.app.core.data.schedule.FocusScheduleEvaluator
import com.sentinel.app.core.data.security.SecretHasher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.nio.file.Path
import java.util.Locale

class SecurityAndPersistenceHardeningTest {

    @Test
    fun `SecretHasher rejects malformed hashes and out-of-bounds iteration counts without throwing`() {
        val sampleWord = "sample-input"
        val malformed = listOf(
            "",
            listOf("p1", "0", "AAAA", "BBBB").joinToString("$"),
            listOf("p1", "-5", "AAAA", "BBBB").joinToString("$"),
            listOf("p1", "99999999", "AAAA", "BBBB").joinToString("$"),
            listOf("p1", "60000", "invalid_b64", "BBBB").joinToString("$"),
            listOf("p1", "60000", "", "").joinToString("$"),
            listOf("p1", "60000", "only_two_parts").joinToString("$"),
        )
        for (badHash in malformed) {
            assertFalse(SecretHasher.verify(sampleWord, badHash))
        }

        val sampleInput = "test-unicode-cafe\u0301"
        val hashed = SecretHasher.hash(sampleInput)
        assertTrue(SecretHasher.isHashed(hashed))
        assertEquals(SecretHasher.CURRENT_ITERATIONS, SecretHasher.parsedIterations(hashed))
        assertFalse(SecretHasher.needsIterationUpgrade(hashed))
        assertTrue(SecretHasher.verify(sampleInput, hashed))
        assertFalse(SecretHasher.verify("wrong", hashed))

        // Existing 60,000-iteration hashes continue to verify and are flagged for safe upgrade.
        val legacyValue = "legacy-passphrase"
        val legacy60k = SecretHasher.hashWithIterations(legacyValue, 60_000)
        assertEquals(60_000, SecretHasher.parsedIterations(legacy60k))
        assertTrue(SecretHasher.verify(legacyValue, legacy60k))
        assertFalse(SecretHasher.verify("other", legacy60k))
        assertTrue(SecretHasher.needsIterationUpgrade(legacy60k))
        assertTrue(SecretHasher.needsIterationUpgrade("plaintext-legacy"))
    }

    @Test
    fun `corrupted DataStore file enters fail-safe recovery state instead of disabling Strict Lock`(@TempDir tempDir: Path) = runTest {
        val corruptedFile = File(tempDir.toFile(), "focus_shield_settings.preferences_pb")
        corruptedFile.writeBytes(byteArrayOf(0xFF.toByte(), 0x00, 0xFE.toByte(), 0x13, 0x37, 0x42))

        val backingStore = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { SettingsDataStore.createRecoveryPreferences() },
            scope = backgroundScope,
            produceFile = { corruptedFile },
        )
        val settingsStore = SettingsDataStore(backingStore)

        val recovered = settingsStore.settings.first()
        assertTrue(recovered.isStrictLockEnabled, "Corrupted DataStore must not silently disable Strict Lock")
        assertTrue(recovered.storageRecoveryRequired, "Corrupted DataStore must flag storageRecoveryRequired")
        assertTrue(recovered.onboardingCompleted, "Corrupted DataStore must not bounce back to onboarding")
        assertFalse(recovered.isAdultContentBlockEnabled, "Adult blocking stays opt-in by default")
        assertTrue(settingsStore.hasSeededDefaults())

        // Saving fresh credentials clears storageRecoveryRequired cleanly.
        val testPass = listOf("unit", "test", "pass").joinToString("-")
        settingsStore.saveCredentials(testPass, listOf(0, 1, 2, 5))
        val afterRecovery = settingsStore.settings.first()
        assertFalse(afterRecovery.storageRecoveryRequired)
        assertTrue(afterRecovery.hasCredentialsConfigured)
        assertTrue(afterRecovery.verifyPassword(testPass))
        assertFalse(afterRecovery.allowPublicDnsFallback, "Public DNS fallback must remain off by default")
    }

    @Test
    fun `partially written truncated DataStore file enters fail-safe recovery and preserves independent recovery timer`(@TempDir tempDir: Path) = runTest {
        val backingFile = File(tempDir.toFile(), "focus_shield_partial.preferences_pb")
        val backupStore = InMemoryRecoveryTimerBackupStore()

        // 1. Write a valid DataStore with Strict Lock ON and an active 24h recovery timer at 18h progress.
        val store1 = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { SettingsDataStore.createRecoveryPreferences() },
            scope = backgroundScope,
            produceFile = { backingFile },
        )
        val settings1 = SettingsDataStore(store1, backupStore)
        settings1.setStrictLockEnabled(true)
        val initialPass = listOf("first", "test", "pass").joinToString("-")
        settings1.saveCredentials(initialPass, listOf(0, 1, 2, 5))
        settings1.startRecoveryTimer(nowElapsedMs = 10_000L, nowEpochMs = 1_700_000_000_000L)
        val eighteenHoursMs = 18L * 60L * 60L * 1000L
        settings1.checkpointRecoveryTimer(
            nowElapsedMs = 10_000L + eighteenHoursMs,
            nowEpochMs = 1_700_000_000_000L + eighteenHoursMs,
        )
        val validBytes = backingFile.readBytes()
        assertTrue(validBytes.size > 16, "Expected non-trivial protobuf file")

        // 2. Simulate a mid-write crash by truncating the protobuf file to a partial prefix.
        val truncatedFile = File(tempDir.toFile(), "focus_shield_truncated.preferences_pb")
        truncatedFile.writeBytes(validBytes.copyOf(validBytes.size / 2))

        val store2 = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { SettingsDataStore.createRecoveryPreferences() },
            scope = backgroundScope,
            produceFile = { truncatedFile },
        )
        val settings2 = SettingsDataStore(store2, backupStore)
        val recovered = settings2.settings.first()

        assertTrue(recovered.isStrictLockEnabled, "Truncated DataStore must fail closed with Strict Lock ON")
        assertTrue(recovered.storageRecoveryRequired, "Truncated DataStore must flag storageRecoveryRequired")
        assertFalse(recovered.allowPublicDnsFallback, "Public DNS fallback must stay OFF after corruption")
        assertTrue(recovered.recoveryTimer.isActive, "Independent backup must preserve active recovery timer")
        assertEquals(eighteenHoursMs, recovered.recoveryTimer.accumulatedMs)

        // 3. Completing recovery by saving new credentials clears both recovery mode and backup timer.
        val recoveredPass = listOf("second", "test", "pass").joinToString("-")
        settings2.saveCredentials(recoveredPass, listOf(0, 4, 8, 7))
        val afterReset = settings2.settings.first()
        assertFalse(afterReset.storageRecoveryRequired)
        assertFalse(afterReset.recoveryTimer.isActive)
        assertFalse(backupStore.load().isActive)
    }

    @Test
    fun `allowPublicDnsFallback defaults to false and persists explicit opt-in`(@TempDir tempDir: Path) = runTest {
        val file = File(tempDir.toFile(), "focus_shield_dns_pref.preferences_pb")
        val backingStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { file },
        )
        val settingsStore = SettingsDataStore(backingStore)
        assertFalse(settingsStore.settings.first().allowPublicDnsFallback)

        settingsStore.setAllowPublicDnsFallback(true)
        assertTrue(settingsStore.settings.first().allowPublicDnsFallback)

        settingsStore.setAllowPublicDnsFallback(false)
        assertFalse(settingsStore.settings.first().allowPublicDnsFallback)
    }

    @Test
    fun `themeMode defaults to DARK and persists LIGHT and SYSTEM choices`(@TempDir tempDir: Path) = runTest {
        val file = File(tempDir.toFile(), "focus_shield_theme_pref.preferences_pb")
        val backingStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { file },
        )
        val settingsStore = SettingsDataStore(backingStore)
        assertEquals(ThemeMode.DARK, settingsStore.settings.first().themeMode)

        settingsStore.setThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, settingsStore.settings.first().themeMode)

        settingsStore.setThemeMode(ThemeMode.SYSTEM)
        assertEquals(ThemeMode.SYSTEM, settingsStore.settings.first().themeMode)
    }

    private class InMemoryRecoveryTimerBackupStore : RecoveryTimerBackupStore {
        private var state: RecoveryTimerState = RecoveryTimerState()
        override fun load(): RecoveryTimerState = state
        override fun save(state: RecoveryTimerState) {
            this.state = state
        }
        override fun clear() {
            this.state = RecoveryTimerState()
        }
    }

    @Test
    fun `unreadable DataStore IOException preserves last-known-good security state or fails safe on cold start`() = runTest {
        // Case 1: Cold-start IOException (no prior snapshot) -> fail-safe recovery state, never emptyPreferences().
        val coldFailStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("EACCES unreadable file") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw IOException("EACCES unreadable file")
        }
        val coldSettings = SettingsDataStore(coldFailStore)
        val coldSnapshot = coldSettings.settings.first()
        assertTrue(coldSnapshot.isStrictLockEnabled)
        assertTrue(coldSnapshot.storageRecoveryRequired)
        assertTrue(coldSettings.hasSeededDefaults())

        // Case 2: Runtime IOException after a valid snapshot -> preserves Strict Lock and credential hashes.
        val validStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File.createTempFile("sentinel_valid_", ".preferences_pb").apply { deleteOnExit() } },
        )
        val tempSettings = SettingsDataStore(validStore)
        tempSettings.setStrictLockEnabled(true)
        val lockedPass = listOf("locked", "test", "pass").joinToString("-")
        tempSettings.saveCredentials(lockedPass, listOf(0, 3, 6, 7))
        val goodPrefs = validStore.data.first()

        val flakyStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                emit(goodPrefs)
                throw IOException("I/O error mid-stream")
            }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = goodPrefs
        }
        val flakySettings = SettingsDataStore(flakyStore)
        val emissions = flakySettings.settings.take(2).toList()
        assertEquals(2, emissions.size)
        assertFalse(emissions[0].storageRecoveryRequired)
        assertTrue(emissions[1].storageRecoveryRequired)
        assertTrue(emissions[1].isStrictLockEnabled)
        assertEquals(emissions[0].passwordHash, emissions[1].passwordHash)
        assertEquals(emissions[0].patternHash, emissions[1].patternHash)
    }

    @Test
    fun `BlockerDatabase defines explicit non-destructive MIGRATION_1_2`() {
        assertEquals(1, BlockerDatabase.MIGRATION_1_2.startVersion)
        assertEquals(2, BlockerDatabase.MIGRATION_1_2.endVersion)
    }

    @Test
    fun `BlockerTypeConverters falls back safely on unknown enum value`() {
        val converters = BlockerTypeConverters()
        assertEquals(BlockedTargetType.WEBSITE, converters.toTargetType("UNKNOWN_FUTURE_TYPE"))
        assertEquals(BlockedTargetType.UNINSTALLED_APP, converters.toTargetType("UNINSTALLED_APP"))
    }

    @Test
    fun `SettingsDataStore schedule serialization preserves intentionally empty daysOfWeek`() {
        val emptyDays = FocusSchedule.DEFAULTS.map {
            if (it.id == "deep_work") it.copy(enabled = true, daysOfWeek = emptySet()) else it
        }
        val encoded = SettingsDataStore.encodeSchedules(emptyDays)
        val decoded = SettingsDataStore.decodeSchedules(encoded)
        val deepWork = decoded.first { it.id == "deep_work" }
        assertTrue(deepWork.daysOfWeek.isEmpty())
        assertFalse(deepWork.enabled)
    }

    @Test
    fun `FocusScheduleEvaluator guards out-of-range inputs and formats with ASCII digits`() {
        val overnight = FocusSchedule(
            id = "bedtime",
            name = "Bedtime",
            startHour = 22,
            endHour = 7,
            daysOfWeek = setOf(7), // Sunday night -> Monday morning
            enabled = true,
        )
        assertFalse(FocusScheduleEvaluator.isActiveAt(overnight, dayOfWeekIso = 0, minuteOfDay = 60))
        assertFalse(FocusScheduleEvaluator.isActiveAt(overnight, dayOfWeekIso = 1, minuteOfDay = -1))
        assertFalse(FocusScheduleEvaluator.isActiveAt(overnight, dayOfWeekIso = 1, minuteOfDay = 1440))
        // Sunday night carries into Monday 02:00 (dayOfWeekIso = 1, prevDay = 7)
        assertTrue(FocusScheduleEvaluator.isActiveAt(overnight, dayOfWeekIso = 1, minuteOfDay = 120))

        val prevLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            assertEquals("22:00 – 07:00", FocusScheduleEvaluator.formatWindow(overnight))
        } finally {
            Locale.setDefault(prevLocale)
        }
    }

    @Test
    fun `RoomBlocklistRepository syncDailyAppUsage never resurrects deleted limits and deduplicates apps case-insensitively`() = runTest {
        val dao = FakeBlockerDao()
        val repo = RoomBlocklistRepository(dao)

        // Add app limit and consume 10 minutes
        repo.setAppLimit("com.reddit.frontpage", "Reddit", dailyLimitMinutes = 30, usedMinutesToday = 10)
        assertEquals(10, dao.getAppLimit("com.reddit.frontpage")?.usedMinutesToday)

        // Delete limit, then sync usage -> deleted row must NOT be resurrected
        repo.deleteAppLimit("com.reddit.frontpage")
        repo.syncDailyAppUsage(mapOf("com.reddit.frontpage" to 25), todayDate = "2026-12-20")
        assertNull(dao.getAppLimit("com.reddit.frontpage"))

        // Case-insensitive UNINSTALLED_APP deduplication
        assertTrue(repo.addBlockedTarget("Reddit", BlockedTargetType.UNINSTALLED_APP))
        assertFalse(repo.addBlockedTarget("reddit", BlockedTargetType.UNINSTALLED_APP))
        assertFalse(repo.addBlockedTarget("REDDIT", BlockedTargetType.UNINSTALLED_APP))

        // First log write triggers pruning immediately so frequent restarts cannot cause unbounded growth
        repo.recordBlockEvent("reddit.com", BlockSource.DNS_VPN)
        assertEquals(1, dao.pruneCalls)

        // Clearing recent log details scrubs target names while preserving total block counts
        repo.recordBlockEvent("example.com", BlockSource.ACCESSIBILITY_BROWSER)
        assertEquals(2, repo.observeTodayBlockCount(0L).first())
        assertEquals(2, repo.observeRecentLogs(10).first().size)
        repo.clearRecentLogDetails()
        assertEquals(2, repo.observeTodayBlockCount(0L).first(), "Block count must be preserved after clearing details")
        assertTrue(repo.observeRecentLogs(10).first().isEmpty(), "Recent log details must be hidden after clear")
    }

    private class FakeBlockerDao : BlockerDao {
        private val limits = LinkedHashMap<String, AppLimitEntity>()
        private val limitsFlow = MutableStateFlow<List<AppLimitEntity>>(emptyList())
        private val targets = mutableListOf<BlockedTargetEntity>()
        private val targetsFlow = MutableStateFlow<List<BlockedTargetEntity>>(emptyList())
        private val logs = mutableListOf<BlockLogEntity>()
        var pruneCalls: Int = 0

        override fun observeAppLimits(): Flow<List<AppLimitEntity>> = limitsFlow
        override suspend fun getAllAppLimitsSnapshot(): List<AppLimitEntity> = limits.values.toList()
        override suspend fun getAppLimit(packageName: String): AppLimitEntity? = limits[packageName]
        override suspend fun upsertAppLimit(entity: AppLimitEntity) {
            limits[entity.packageName] = entity
            limitsFlow.value = limits.values.toList()
        }

        override suspend fun updateAppLimitUsage(
            packageName: String,
            usedMinutesToday: Int,
            lastResetDate: String,
            isBlocked: Boolean,
        ): Int {
            val existing = limits[packageName] ?: return 0
            limits[packageName] = existing.copy(
                usedMinutesToday = usedMinutesToday,
                lastResetDate = lastResetDate,
                isBlocked = isBlocked,
            )
            limitsFlow.value = limits.values.toList()
            return 1
        }

        override suspend fun deleteAppLimit(packageName: String) {
            limits.remove(packageName)
            limitsFlow.value = limits.values.toList()
        }

        override fun observeAllBlockedTargets(): Flow<List<BlockedTargetEntity>> = targetsFlow
        override fun observeBlockedTargetsByType(type: BlockedTargetType): Flow<List<BlockedTargetEntity>> =
            targetsFlow.map { list -> list.filter { it.type == type } }

        override suspend fun countBlockedTargets(): Int = targets.size
        override suspend fun existsTargetIgnoreCase(value: String, type: BlockedTargetType): Boolean =
            targets.any { it.type == type && it.value.equals(value, ignoreCase = true) }

        override suspend fun insertBlockedTarget(entity: BlockedTargetEntity): Long {
            if (targets.any { it.type == entity.type && it.value == entity.value }) return -1L
            val id = (targets.size + 1).toLong()
            targets.add(entity.copy(id = id))
            targetsFlow.value = targets.toList()
            return id
        }

        override suspend fun insertBlockedTargets(entities: List<BlockedTargetEntity>) {
            entities.forEach { insertBlockedTarget(it) }
        }

        override suspend fun deleteBlockedTarget(id: Long) {
            targets.removeAll { it.id == id }
            targetsFlow.value = targets.toList()
        }

        override fun observeRecentLogs(limit: Int): Flow<List<BlockLogEntity>> =
            MutableStateFlow(logs.filter { it.target.isNotEmpty() }.take(limit))
        override fun observeBlockCountSince(sinceEpochMs: Long): Flow<Int> = MutableStateFlow(logs.size)
        override fun observeWebsiteBlockCountSince(sinceEpochMs: Long): Flow<Int> =
            MutableStateFlow(logs.count { it.source == "DNS_VPN" || it.source == "ACCESSIBILITY_BROWSER" })
        override fun observeAppBlockCountSince(sinceEpochMs: Long): Flow<Int> =
            MutableStateFlow(logs.count { it.source == "APP_TIMER" || it.source == "ACCESSIBILITY_PLAY_STORE" })
        override fun observeMostResistedTargets(sinceEpochMs: Long, limit: Int): Flow<List<ResistedTargetRow>> =
            MutableStateFlow(emptyList())

        override suspend fun insertLog(entity: BlockLogEntity) {
            logs.add(entity)
        }

        override suspend fun pruneLogs(keep: Int) {
            pruneCalls++
        }

        override suspend fun redactLogDetails() {
            for (i in logs.indices) {
                logs[i] = logs[i].copy(target = "")
            }
        }

        override suspend fun clearLogs() {
            logs.clear()
        }
    }
}
