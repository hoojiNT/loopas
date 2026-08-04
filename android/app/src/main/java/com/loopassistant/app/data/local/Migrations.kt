package com.loopassistant.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v1 → v2: bổ sung khái niệm [com.loopassistant.app.domain.loop.Loop].
 *
 * Entry cũ giữ nguyên với `loopId = NULL` (chưa gom cụm được) và được gán
 * `source = 'LLM'` nếu chúng đã có phân loại — vì trước v2 chỉ LLM mới phân
 * loại được, người dùng chưa có đường sửa tay.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE loop_entries ADD COLUMN loopId TEXT")
        db.execSQL("ALTER TABLE loop_entries ADD COLUMN source TEXT")
        db.execSQL("UPDATE loop_entries SET source = 'LLM' WHERE loopType IS NOT NULL")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_loop_entries_loopId ON loop_entries (loopId)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS loops (
                id TEXT NOT NULL PRIMARY KEY,
                label TEXT NOT NULL,
                normalizedLabel TEXT NOT NULL,
                createdAt INTEGER NOT NULL,
                status TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS index_loops_normalizedLabel ON loops (normalizedLabel)",
        )
    }
}

/**
 * v2 → v3: lưu lại bản tổng kết theo nhịp review
 * ([com.loopassistant.app.domain.loop.LoopReview]).
 *
 * Chỉ thêm bảng mới, không đụng dữ liệu cũ — không có gì để backfill vì trước
 * v3 chưa từng có lần review nào chạy.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS loop_reviews (
                id TEXT NOT NULL PRIMARY KEY,
                cadence TEXT NOT NULL,
                periodStart INTEGER NOT NULL,
                periodEnd INTEGER NOT NULL,
                createdAt INTEGER NOT NULL,
                entryCount INTEGER NOT NULL,
                summary TEXT NOT NULL,
                generatedByModel TEXT
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS index_loop_reviews_createdAt ON loop_reviews (createdAt)",
        )
    }
}
