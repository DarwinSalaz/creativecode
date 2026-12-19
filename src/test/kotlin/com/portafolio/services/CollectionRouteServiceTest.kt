package com.portafolio.services

import com.nhaarman.mockitokotlin2.any
import com.nhaarman.mockitokotlin2.eq
import com.nhaarman.mockitokotlin2.mock
import com.nhaarman.mockitokotlin2.verify
import com.nhaarman.mockitokotlin2.whenever
import com.portafolio.repositories.RelUserWalletRepository
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentCaptor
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

    @Test
    fun `updates every route position with one bulk statement`() {
        val sqlCaptor = ArgumentCaptor.forClass(String::class.java)
        whenever(jdbcTemplate.update(any<String>(), any<Long>())).thenReturn(3)
        whenever(jdbcTemplate.update(any<String>(), any<Long>(), any<Int>(), any<Long>(), any<Int>(), any<Long>(), any<Int>(), any<Long>()))
            .thenReturn(3)

        service.updateStopPositions(9, listOf(11, 12, 13))

        verify(jdbcTemplate).update(sqlCaptor.capture(), eq(11L), eq(1), eq(12L), eq(2), eq(13L), eq(3), eq(9L))
        assertTrue(sqlCaptor.value.contains("FROM (VALUES (?, ?), (?, ?), (?, ?))"))
    }
}
