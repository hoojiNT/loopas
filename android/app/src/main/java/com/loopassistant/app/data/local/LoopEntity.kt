package com.loopassistant.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopStatus
import java.time.Instant

/**
 * [normalizedLabel] được lưu thành cột riêng có unique index để việc chống
 * trùng loop được DB bảo đảm, không phụ thuộc vào việc tầng repository có
 * nhớ kiểm tra hay không.
 */
@Entity(
    tableName = "loops",
    indices = [Index(value = ["normalizedLabel"], unique = true)],
)
data class LoopEntity(
    @PrimaryKey val id: String,
    val label: String,
    val normalizedLabel: String,
    val createdAt: Instant,
    val status: LoopStatus,
)

fun LoopEntity.toDomain(): Loop = Loop(
    id = id,
    label = label,
    createdAt = createdAt,
    status = status,
)

fun Loop.toEntity(): LoopEntity = LoopEntity(
    id = id,
    label = label,
    normalizedLabel = Loop.normalizeLabel(label),
    createdAt = createdAt,
    status = status,
)
