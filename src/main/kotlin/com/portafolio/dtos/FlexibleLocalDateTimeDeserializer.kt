package com.portafolio.dtos

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonDeserializer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeParseException

class FlexibleLocalDateTimeDeserializer : JsonDeserializer<LocalDateTime>() {
    override fun deserialize(parser: JsonParser, context: DeserializationContext): LocalDateTime {
        val value = parser.valueAsString
        try {
            return LocalDateTime.parse(value)
        } catch (_: DateTimeParseException) {
            try {
                return LocalDate.parse(value).atStartOfDay()
            } catch (error: DateTimeParseException) {
                throw context.weirdStringException(
                    value,
                    LocalDateTime::class.java,
                    "Expected an ISO date or date-time"
                )
            }
        }
    }
}
