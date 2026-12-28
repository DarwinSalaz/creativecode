package com.portafolio.services

import com.portafolio.dtos.ResumeWalletRequest
import com.portafolio.mappers.ServiceMapper
import com.portafolio.models.PaymentReportResponse
import com.portafolio.repositories.ServiceRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.time.LocalDateTime

class AdminReportServiceTest {
    private val repository = mock(ServiceRepository::class.java)
    private val mapper = mock(ServiceMapper::class.java)
    private val service = AdminReportService(repository, mapper)
    private val request = ResumeWalletRequest(
        walletId = 32,
        startsAt = LocalDateTime.of(2026, 12, 1, 15, 20),
        endsAt = LocalDateTime.of(2026, 12, 28, 8, 10)
    )

    @Test
    fun `generates payment report with normalized day range`() {
        val rows = emptyList<com.portafolio.models.PaymentReportInterface>()
        val response = PaymentReportResponse("$0", "$0", emptyList())
        `when`(repository.reportPayments(
            32,
            LocalDateTime.of(2026, 12, 1, 0, 0),
            LocalDateTime.of(2026, 12, 28, 23, 59, 59),
            0
        )).thenReturn(rows)
        `when`(mapper.mapPaymentReport(rows)).thenReturn(response)

        assertEquals(response, service.generate("payments", request))
        verify(mapper).mapPaymentReport(rows)
    }

    @Test(expected = AdminApiException::class)
    fun `rejects unsupported report type`() {
        service.generate("unknown", request)
    }
}
