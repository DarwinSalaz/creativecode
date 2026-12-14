package com.portafolio.services

import com.nhaarman.mockitokotlin2.any
import com.nhaarman.mockitokotlin2.eq
import com.nhaarman.mockitokotlin2.mock
import com.nhaarman.mockitokotlin2.verify
import com.portafolio.repositories.RelUserWalletRepository
import org.junit.Test
import org.springframework.jdbc.core.JdbcTemplate

class CollectionRouteServiceTest {
    private val jdbcTemplate = mock<JdbcTemplate>()
    private val relUserWalletRepository = mock<RelUserWalletRepository>()
    private val service = CollectionRouteService(jdbcTemplate, relUserWalletRepository)

    @Test
    fun `marks open stops as paid for the user and service`() {
        service.markServiceAsPaid(8, 101)

        verify(jdbcTemplate).update(any<String>(), eq(8L), eq(101L))
    }
}
