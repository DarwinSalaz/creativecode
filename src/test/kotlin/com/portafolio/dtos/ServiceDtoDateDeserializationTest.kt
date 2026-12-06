package com.portafolio.dtos

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class ServiceDtoDateDeserializationTest {
    private val mapper = jacksonObjectMapper()

    @Test
    fun `accepts a date without time from Android clients`() {
        val service = mapper.readValue(serviceJson("2026-12-10"), ServiceDto::class.java)

        assertEquals(LocalDateTime.of(2026, 12, 10, 0, 0), service.nextPaymentDate)
    }

    @Test
    fun `keeps accepting an ISO date time`() {
        val service = mapper.readValue(serviceJson("2026-12-10T14:30:00"), ServiceDto::class.java)

        assertEquals(LocalDateTime.of(2026, 12, 10, 14, 30), service.nextPaymentDate)
    }

    private fun serviceJson(nextPaymentDate: String) = """
        {
          "service_id": 0,
          "application_user_id": 0,
          "service_value": 100,
          "down_payment": 10,
          "discount": 0,
          "debt": 90,
          "total_value": 100,
          "days_per_fee": 7,
          "quantity_of_fees": 10,
          "fee_value": 10,
          "wallet_id": 1,
          "customer_id": 2,
          "observations": null,
          "next_payment_date": "$nextPaymentDate",
          "pending_fees": 9
        }
    """.trimIndent()
}
