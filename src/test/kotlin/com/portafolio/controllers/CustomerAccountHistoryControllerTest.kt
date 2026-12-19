package com.portafolio.controllers

import com.nhaarman.mockitokotlin2.mock
import com.nhaarman.mockitokotlin2.never
import com.nhaarman.mockitokotlin2.verify
import com.nhaarman.mockitokotlin2.whenever
import com.portafolio.dtos.CustomerAccountHistoryResponse
import com.portafolio.entities.ApplicationUser
import com.portafolio.repositories.ApplicationUserRepository
import com.portafolio.services.ApplicationUserService
import com.portafolio.services.CustomerAccountHistoryService
import org.junit.Assert.assertEquals
import org.junit.Test
import org.springframework.http.HttpStatus

class CustomerAccountHistoryControllerTest {
    private val historyService: CustomerAccountHistoryService = mock()
    private val applicationUserService: ApplicationUserService = mock()
    private val applicationUserRepository: ApplicationUserRepository = mock()
    private val controller = CustomerAccountHistoryController(
        historyService, applicationUserService, applicationUserRepository
    )

    @Test
    fun `rejects report for non administrator`() {
        whenever(applicationUserService.verifyToken("token")).thenReturn("collector")
        whenever(applicationUserRepository.findByUsername("collector")).thenReturn(user(profileId = 3))

        val response = controller.report("123", "Bearer token")

        assertEquals(HttpStatus.FORBIDDEN, response.statusCode)
        verify(historyService, never()).findByIdentificationNumber("123", 1)
    }

    @Test
    fun `administrator can search across company wallets`() {
        val expected = CustomerAccountHistoryResponse("123", emptyList(), emptyList())
        whenever(applicationUserService.verifyToken("token")).thenReturn("admin")
        whenever(applicationUserRepository.findByUsername("admin")).thenReturn(user(profileId = 1))
        whenever(historyService.findByIdentificationNumber("123", 1)).thenReturn(expected)

        val response = controller.report("123", "Bearer token")

        assertEquals(HttpStatus.OK, response.statusCode)
        assertEquals(expected, response.body)
        verify(historyService).findByIdentificationNumber("123", 1)
    }

    private fun user(profileId: Int) = ApplicationUser(
        applicationUserId = 1,
        companyId = 1,
        username = "user",
        name = "User",
        password = "secret",
        userProfileId = profileId,
        active = true
    )
}
