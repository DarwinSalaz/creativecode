package com.portafolio.services

import com.portafolio.dtos.ResumeWalletRequest
import com.portafolio.mappers.ServiceMapper
import com.portafolio.models.PaymentReportResponse
import com.portafolio.entities.Company
import com.portafolio.entities.Wallet
import com.portafolio.entities.ApplicationUser
import com.portafolio.repositories.ApplicationUserRepository
import com.portafolio.repositories.ServiceRepository
import com.portafolio.repositories.WalletRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.time.LocalDateTime
import java.util.Optional

class AdminReportServiceTest {
    private val repository = mock(ServiceRepository::class.java)
    private val mapper = mock(ServiceMapper::class.java)
    private val walletRepository = mock(WalletRepository::class.java)
    private val applicationUserRepository = mock(ApplicationUserRepository::class.java)
    private val service = AdminReportService(repository, mapper, walletRepository, applicationUserRepository)
    private val request = ResumeWalletRequest(
        walletId = 32,
        startsAt = LocalDateTime.of(2026, 12, 1, 15, 20),
        endsAt = LocalDateTime.of(2026, 12, 28, 8, 10)
    )

    @Test
    fun `generates payment report with normalized day range`() {
        `when`(walletRepository.findById(32)).thenReturn(Optional.of(wallet(32, 7)))
        val rows = emptyList<com.portafolio.models.PaymentReportInterface>()
        val response = PaymentReportResponse("$0", "$0", emptyList())
        `when`(repository.reportPayments(
            32,
            LocalDateTime.of(2026, 12, 1, 0, 0),
            LocalDateTime.of(2026, 12, 28, 23, 59, 59),
            0
        )).thenReturn(rows)
        `when`(mapper.mapPaymentReport(rows)).thenReturn(response)

        assertEquals(response, service.generate("payments", request, 7))
        verify(mapper).mapPaymentReport(rows)
    }

    @Test(expected = AdminApiException::class)
    fun `rejects unsupported report type`() {
        `when`(walletRepository.findById(32)).thenReturn(Optional.of(wallet(32, 7)))
        service.generate("unknown", request, 7)
    }

    @Test(expected = AdminApiException::class)
    fun `rejects report for wallet outside administrator company`() {
        `when`(walletRepository.findById(32)).thenReturn(Optional.of(wallet(32, 8)))
        service.generate("sales", request, 7)
    }

    @Test(expected = AdminApiException::class)
    fun `rejects report for user outside administrator company`() {
        `when`(walletRepository.findById(32)).thenReturn(Optional.of(wallet(32, 7)))
        `when`(applicationUserRepository.findById(90)).thenReturn(Optional.of(user(90, 8)))
        service.generate("sales", request.copy(applicationUserId = 90), 7)
    }

    private fun wallet(id: Int, companyId: Int) = Wallet(
        walletId = id, company = Company(companyId, "Company", "", true), name = "Wallet", active = true
    )

    private fun user(id: Long, companyId: Int) = ApplicationUser(
        applicationUserId = id, companyId = companyId, username = "seller$id", name = "Seller",
        password = "", userProfileId = 3, active = true
    )
}
