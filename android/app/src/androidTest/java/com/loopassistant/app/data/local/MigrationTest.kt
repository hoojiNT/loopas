package com.loopassistant.app.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TEST_DB = "migration-test.db"

@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LoopAssistantDatabase::class.java,
    )

    @Test
    fun migrate1To2_preservesExistingEntries() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL(
                """
                INSERT INTO loop_entries
                    (id, createdAt, rawTranscript, loopType, interventionLevel,
                     stateRetained, hasFeedbackSignal, adjustsBasedOnFeedback,
                     summary, classifiedByModel)
                VALUES
                    ('entry-1', 1000, 'Đọc sách nhưng không ghi chú', 'DECAY', 'STRUCTURE',
                     0, 0, 0, 'Thiếu feedback', 'claude-haiku-4-5')
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO loop_entries
                    (id, createdAt, rawTranscript, loopType, interventionLevel,
                     stateRetained, hasFeedbackSignal, adjustsBasedOnFeedback,
                     summary, classifiedByModel)
                VALUES
                    ('entry-2', 2000, 'Chưa kịp phân loại', NULL, NULL,
                     NULL, NULL, NULL, NULL, NULL)
                """.trimIndent(),
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 2, true, MIGRATION_1_2)

        db.query("SELECT id, rawTranscript, loopId, source FROM loop_entries ORDER BY createdAt").use {
            assertEquals(2, it.count)

            assertTrue(it.moveToFirst())
            assertEquals("entry-1", it.getString(0))
            assertEquals("Đọc sách nhưng không ghi chú", it.getString(1))
            // Entry cũ chưa gom cụm được — loopId để trống, không bịa ra loop.
            assertTrue(it.isNull(2))
            // Trước v2 người dùng chưa có đường sửa tay, nên mọi phân loại
            // sẵn có đều là của LLM.
            assertEquals("LLM", it.getString(3))

            assertTrue(it.moveToNext())
            assertEquals("entry-2", it.getString(0))
            assertTrue(it.isNull(2))
            // Entry chưa phân loại thì source vẫn null — nó là dấu hiệu duy
            // nhất phân biệt "đã phân loại" với "chưa".
            assertTrue(it.isNull(3))
        }

        db.query("SELECT COUNT(*) FROM loops").use {
            assertTrue(it.moveToFirst())
            assertEquals(0, it.getInt(0))
        }
    }

    @Test
    fun migrate2To3_addsReviewTableWithoutTouchingEntries() {
        helper.createDatabase(TEST_DB, 2).use { db ->
            db.execSQL(
                """
                INSERT INTO loop_entries
                    (id, createdAt, rawTranscript, loopId, loopType, interventionLevel,
                     stateRetained, hasFeedbackSignal, adjustsBasedOnFeedback,
                     summary, classifiedByModel, source)
                VALUES
                    ('entry-1', 1000, 'Đọc sách', NULL, 'GROWTH', NULL,
                     1, 1, 1, 'Có ghi chú lại', 'claude-haiku-4-5', 'LLM')
                """.trimIndent(),
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 3, true, MIGRATION_2_3)

        db.query("SELECT COUNT(*) FROM loop_entries").use {
            assertTrue(it.moveToFirst())
            assertEquals(1, it.getInt(0))
        }

        // Bảng mới phải tồn tại và rỗng — trước v3 chưa từng có lần review nào chạy.
        db.query("SELECT COUNT(*) FROM loop_reviews").use {
            assertTrue(it.moveToFirst())
            assertEquals(0, it.getInt(0))
        }
    }

    @Test
    fun migrate1To2_enforcesUniqueNormalizedLabel() {
        helper.createDatabase(TEST_DB, 1).close()
        val db = helper.runMigrationsAndValidate(TEST_DB, 2, true, MIGRATION_1_2)

        db.execSQL(
            "INSERT INTO loops (id, label, normalizedLabel, createdAt, status) " +
                "VALUES ('loop-1', 'Đọc sách', 'đọc sách', 1000, 'ACTIVE')",
        )

        val duplicate = runCatching {
            db.execSQL(
                "INSERT INTO loops (id, label, normalizedLabel, createdAt, status) " +
                    "VALUES ('loop-2', 'Đọc  Sách', 'đọc sách', 2000, 'ACTIVE')",
            )
        }

        assertTrue("Unique index phải chặn loop trùng nhãn", duplicate.isFailure)
    }
}
