package com.portafolio.services

import org.junit.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.mockito.Mockito.mock

class AdminCashControlServiceTest {
    private val service = AdminCashControlService(mock(JdbcTemplate::class.java))

    @Test(expected = AdminApiException::class)
    fun `rejects unsupported cash control status`() {
        service.list(1, "pending", 1)
    }
}
