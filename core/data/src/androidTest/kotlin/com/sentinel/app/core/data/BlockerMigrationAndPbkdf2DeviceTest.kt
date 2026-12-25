package com.sentinel.app.core.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Debug
import android.util.Log
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sentinel.app.core.data.db.BlockerDatabase
import com.sentinel.app.core.data.model.BlockSource
import com.sentinel.app.core.data.model.BlockedTargetType
import com.sentinel.app.core.data.security.SecretHasher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BlockerMigrationAndPbkdf2DeviceTest {

    @Test
    fun migration1To2PreservesAllUserRulesAppLimitsAndLogsWithoutDestruction() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "sentinel_migration_1_to_2_test.db"
        context.deleteDatabase(dbName)

        // Create a version-1 SQLite database mimicking pre-v2 user data (including a duplicate target row).
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { rawDb ->
            rawDb.execSQL(
                """
                CREATE TABLE `app_limits` (
                    `packageName` TEXT NOT NULL,
                    `appName` TEXT NOT NULL,
                    `dailyLimitMinutes` INTEGER NOT NULL,
                    `usedMinutesToday` INTEGER NOT NULL,
                    `lastResetDate` TEXT NOT NULL,
                    `isBlocked` INTEGER NOT NULL,
                    PRIMARY KEY(`packageName`)
                )
                """.trimIndent(),
            )
            rawDb.execSQL(
                """
                CREATE TABLE `blocked_targets` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `value` TEXT NOT NULL,
                    `type` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            rawDb.execSQL(
                """
                CREATE TABLE `block_logs` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `target` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `timestampEpochMs` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            rawDb.execSQL(
                "INSERT INTO `app_limits` VALUES ('com.reddit.frontpage', 'Reddit', 25, 12, '2026-12-19', 0)",
            )
            rawDb.execSQL(
                "INSERT INTO `blocked_targets` (`value`, `type`, `createdAt`) VALUES ('reddit.com', 'WEBSITE', 1000)",
            )
            rawDb.execSQL(
                "INSERT INTO `blocked_targets` (`value`, `type`, `createdAt`) VALUES ('reddit.com', 'WEBSITE', 2000)",
            )
            rawDb.execSQL(
                "INSERT INTO `blocked_targets` (`value`, `type`, `createdAt`) VALUES ('tiktok', 'UNINSTALLED_APP', 3000)",
            )
            rawDb.execSQL(
                "INSERT INTO `block_logs` (`target`, `source`, `timestampEpochMs`) VALUES ('reddit.com', 'DNS_VPN', 5000)",
            )
            rawDb.version = 1
        }

        val migrated = Room.databaseBuilder(context, BlockerDatabase::class.java, dbName)
            .addMigrations(BlockerDatabase.MIGRATION_1_2)
            .build()
        try {
            val dao = migrated.blockerDao()
            val limits = dao.getAllAppLimitsSnapshot()
            assertEquals(1, limits.size)
            assertEquals("com.reddit.frontpage", limits[0].packageName)
            assertEquals(25, limits[0].dailyLimitMinutes)
            assertEquals(12, limits[0].usedMinutesToday)

            val targets = dao.observeAllBlockedTargets().first()
            assertEquals(2, targets.size)
            assertTrue(targets.any { it.value == "reddit.com" && it.type == BlockedTargetType.WEBSITE })
            assertTrue(targets.any { it.value == "tiktok" && it.type == BlockedTargetType.UNINSTALLED_APP })

            val logs = dao.observeRecentLogs(limit = 10).first()
            assertEquals(1, logs.size)
            assertEquals("reddit.com", logs[0].target)
            assertEquals(BlockSource.DNS_VPN.name, logs[0].source)
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun benchmarkPbkdf2120kIterationsOnTargetDeviceAndVerifyLegacyHash() {
        val secret = "Sentinel-Bench-Passphrase-2026!"
        // Warmup
        val warmupHash = SecretHasher.hash(secret)
        assertTrue(SecretHasher.verify(secret, warmupHash))

        // Measure 60k, 120k (current), 300k, and 600k (OWASP 2023+ server baseline)
        val profiles = listOf(
            60_000 to 5,
            120_000 to 10,
            300_000 to 3,
            600_000 to 3,
        )
        var median120kVerify = 0L

        for ((cost, runs) in profiles) {
            val hashWallMs = LongArray(runs)
            val verifyWallMs = LongArray(runs)
            val verifyCpuMs = LongArray(runs)

            System.gc()
            val runtime = Runtime.getRuntime()
            val heapBeforeKb = (runtime.totalMemory() - runtime.freeMemory()) / 1024L

            for (i in 0 until runs) {
                val t0 = System.nanoTime()
                val h = SecretHasher.hashWithIterations(secret, cost)
                val t1 = System.nanoTime()
                val cpu0 = Debug.threadCpuTimeNanos()
                val ok = SecretHasher.verify(secret, h)
                val cpu1 = Debug.threadCpuTimeNanos()
                val t2 = System.nanoTime()
                assertTrue(ok)
                hashWallMs[i] = (t1 - t0) / 1_000_000L
                verifyWallMs[i] = (t2 - t1) / 1_000_000L
                verifyCpuMs[i] = (cpu1 - cpu0) / 1_000_000L
            }

            val heapAfterKb = (runtime.totalMemory() - runtime.freeMemory()) / 1024L
            hashWallMs.sort()
            verifyWallMs.sort()
            verifyCpuMs.sort()
            val vMed = verifyWallMs[runs / 2]
            if (cost == 120_000) median120kVerify = vMed

            Log.i(
                "SentinelBenchmark",
                "PBKDF2_${cost} runs=$runs hash_med=${hashWallMs[runs / 2]}ms verify_min=${verifyWallMs.first()}ms " +
                    "verify_med=${vMed}ms verify_avg=${"%.1f".format(verifyWallMs.average())}ms verify_max=${verifyWallMs.last()}ms " +
                    "cpu_med=${verifyCpuMs[runs / 2]}ms heap_delta=${heapAfterKb - heapBeforeKb}KB",
            )
        }

        // Verify legacy 60k hash works seamlessly on device
        val legacy60k = SecretHasher.hashWithIterations(secret, 60_000)
        assertTrue(SecretHasher.verify(secret, legacy60k))
        assertFalse(SecretHasher.verify("wrong-secret", legacy60k))
        assertTrue(SecretHasher.needsIterationUpgrade(legacy60k))
        assertFalse(SecretHasher.needsIterationUpgrade(warmupHash))

        // Sanity bound: 120k iterations should complete well under 2 seconds on modern ARM64 hardware
        assertTrue("Expected median verify < 2000ms, got ${median120kVerify}ms", median120kVerify < 2000L)
    }
}
