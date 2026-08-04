package com.loopassistant.app.data.local

import androidx.room.TypeConverter
import com.loopassistant.app.domain.loop.ClassificationSource
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopStatus
import com.loopassistant.app.domain.loop.LoopType
import com.loopassistant.app.domain.loop.ReviewCadence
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
    fun fromLoopStatus(value: LoopStatus?): String? = value?.name

    @TypeConverter
    fun toLoopStatus(value: String?): LoopStatus? = value?.let(LoopStatus::valueOf)

    @TypeConverter
    fun fromReviewCadence(value: ReviewCadence?): String? = value?.name

    @TypeConverter
    fun toReviewCadence(value: String?): ReviewCadence? = value?.let(ReviewCadence::valueOf)

    @TypeConverter
    fun fromClassificationSource(value: ClassificationSource?): String? = value?.name

    @TypeConverter
    fun toClassificationSource(value: String?): ClassificationSource? =
        value?.let(ClassificationSource::valueOf)
}
