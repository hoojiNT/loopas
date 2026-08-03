package com.loopassistant.app.data.local

import androidx.room.TypeConverter
import com.loopassistant.app.domain.loop.ClassificationStatus
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopType
import java.time.Instant

class Converters {
    @TypeConverter
    fun fromInstant(value: Instant?): Long? = value?.toEpochMilli()

    @TypeConverter
    fun toInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)

    @TypeConverter
    fun fromLoopType(value: LoopType?): String? = value?.name

    @TypeConverter
    fun toLoopType(value: String?): LoopType? = value?.let(LoopType::valueOf)

    @TypeConverter
    fun fromInterventionLevel(value: InterventionLevel?): String? = value?.name

    @TypeConverter
    fun toInterventionLevel(value: String?): InterventionLevel? = value?.let(InterventionLevel::valueOf)

    @TypeConverter
    fun fromClassificationStatus(value: ClassificationStatus): String = value.name

    @TypeConverter
    fun toClassificationStatus(value: String): ClassificationStatus = ClassificationStatus.valueOf(value)
}
