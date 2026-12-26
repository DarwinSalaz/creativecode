package com.portafolio.services

import com.nhaarman.mockitokotlin2.mock
import com.nhaarman.mockitokotlin2.whenever
import com.portafolio.entities.ApplicationUser
import com.portafolio.repositories.ApplicationUserRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class AdminAccessServiceTest {
    private val userService: ApplicationUserService = mock()
    private val repository: ApplicationUserRepository = mock()
    private val service = AdminAccessService(userService, repository)

    @Test
    fun `accepts active administrator with bearer token`() {
        whenever(userService.verifyToken("valid-token")).thenReturn("admin")
        whenever(repository.findByUsername("admin")).thenReturn(user(1))

        val authenticated = service.authenticate("Bearer valid-token")

        assertEquals("admin", authenticated.username)
    }

    @Test
    fun `rejects non administrator profiles`() {
        whenever(userService.verifyToken("valid-token")).thenReturn("collector")
        whenever(repository.findByUsername("collector")).thenReturn(user(3, "collector"))

        try {
            service.authenticate("Bearer valid-token")
            fail("Expected AdminApiException")
        } catch (error: AdminApiException) {
            assertEquals(403, error.status)
            assertEquals("Esta consola es exclusiva para administradores", error.message)
        }
    }

    @Test
    fun `rejects inactive administrators`() {
        whenever(userService.verifyToken("valid-token")).thenReturn("admin")
        whenever(repository.findByUsername("admin")).thenReturn(user(1, active = false))

        try {
            service.authenticate("Bearer valid-token")
            fail("Expected AdminApiException")
        } catch (error: AdminApiException) {
            assertEquals(403, error.status)
            assertEquals("El usuario está inactivo", error.message)
        }
    }

    private fun user(profileId: Int, username: String = "admin", active: Boolean = true) = ApplicationUser(
        companyId = 1,
        username = username,
        name = "Usuario",
        password = "secret",
        userProfileId = profileId,
        active = active
    )
}
