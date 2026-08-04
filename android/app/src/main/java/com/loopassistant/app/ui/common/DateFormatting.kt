package com.loopassistant.app.ui.common

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm")

fun Instant.formatShort(zone: ZoneId = ZoneId.systemDefault()): String =
    SHORT_DATE.format(atZone(zone))
