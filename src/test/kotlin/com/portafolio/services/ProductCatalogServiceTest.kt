package com.portafolio.services

import com.nhaarman.mockitokotlin2.mock
import com.portafolio.dtos.ProductCatalogRequest
import com.portafolio.entities.ApplicationUser
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.springframework.jdbc.core.JdbcTemplate
import java.math.BigDecimal

class ProductCatalogServiceTest {
    private val jdbcTemplate: JdbcTemplate = mock()
    private val service = ProductCatalogService(jdbcTemplate)

    @Test
    fun `rejects catalog without wallets before writing data`() {
        try {
            service.create(user(1), ProductCatalogRequest("Mesa", value = BigDecimal("100")))
            fail("Expected IllegalArgumentException")
        } catch (error: IllegalArgumentException) {
            assertEquals("Selecciona al menos una cartera", error.message)
        }
    }

    @Test
    fun `rejects non administrator access`() {
        try {
            service.list(user(3))
            fail("Expected SecurityException")
        } catch (error: SecurityException) {
            assertEquals("Esta operación solo está disponible para administradores", error.message)
        }
    }

    private fun user(profileId: Int) = ApplicationUser(
        companyId = 1,
        username = "user",
        name = "Usuario",
        password = "secret",
        userProfileId = profileId,
        active = true
    )
}
