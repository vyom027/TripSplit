package com.ljku.tripsplit.data

import androidx.room.TypeConverter
import com.ljku.tripsplit.domain.ExpenseItem
import com.ljku.tripsplit.domain.PaidShare
import com.ljku.tripsplit.domain.SplitShare
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class Converters {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun fromPaidShareList(value: List<PaidShare>): String = json.encodeToString(value)

    @TypeConverter
    fun toPaidShareList(value: String): List<PaidShare> =
        if (value.isBlank()) emptyList() else json.decodeFromString(value)

    @TypeConverter
    fun fromSplitShareList(value: List<SplitShare>): String = json.encodeToString(value)

    @TypeConverter
    fun toSplitShareList(value: String): List<SplitShare> =
        if (value.isBlank()) emptyList() else json.decodeFromString(value)

    @TypeConverter
    fun fromItemList(value: List<ExpenseItem>): String = json.encodeToString(value)

    @TypeConverter
    fun toItemList(value: String): List<ExpenseItem> =
        if (value.isBlank()) emptyList() else json.decodeFromString(value)

    @TypeConverter
    fun fromLongMap(value: Map<String, Long>): String = json.encodeToString(value)

    @TypeConverter
    fun toLongMap(value: String): Map<String, Long> =
        if (value.isBlank()) emptyMap() else json.decodeFromString(value)
}
