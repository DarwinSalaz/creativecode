package com.portafolio.services

import com.nhaarman.mockitokotlin2.mock
import com.nhaarman.mockitokotlin2.verify
import com.nhaarman.mockitokotlin2.whenever
import com.portafolio.entities.Company
import com.portafolio.entities.Customer
import com.portafolio.entities.Service
import com.portafolio.repositories.CustomerRepository
import com.portafolio.repositories.ExpenseRepository
import com.portafolio.repositories.RevenueRepository
import com.portafolio.repositories.ServiceRepository
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.springframework.test.util.ReflectionTestUtils
import java.math.BigDecimal
import java.util.Optional

class ServicesServiceTest {
    private val expenseRepository = mock<ExpenseRepository>()
    private val revenueRepository = mock<RevenueRepository>()
    private val serviceRepository = mock<ServiceRepository>()
    private val customerRepository = mock<CustomerRepository>()
    private lateinit var service: ServicesService

    @Before
    fun setUp() {
        service = ServicesService(expenseRepository, revenueRepository)
        ReflectionTestUtils.setField(service, "repository", serviceRepository)
        ReflectionTestUtils.setField(service, "customerRepository", customerRepository)
    }

    @Test
    fun `reverting a cash sale payment does not divide by zero`() {
        val cashSale = Service(
            serviceId = 4725,
            totalValue = BigDecimal("90000"),
            debt = BigDecimal.ZERO,
            feeValue = BigDecimal.ZERO,
            pendingFees = 0,
            state = "fully_paid"
        )
        whenever(serviceRepository.findById(4725)).thenReturn(Optional.of(cashSale))
        whenever(serviceRepository.save(cashSale)).thenReturn(cashSale)

        val updated = service.updateServiceForPayment(
            serviceId = 4725,
            value = BigDecimal("-90000"),
            nextPaymentDate = null,
            depositPayment = BigDecimal.ZERO
        )

        assertEquals(BigDecimal("90000"), updated.debt)
        assertEquals(BigDecimal("90000"), updated.pendingValue)
        assertEquals(0, updated.pendingFees)
        assertEquals("paying", updated.state)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `marking for withdrawal rejects a customer unrelated to the service`() {
        val account = Service(serviceId = 88, customerId = 10)
        whenever(serviceRepository.findById(88)).thenReturn(Optional.of(account))

        service.markForWithdrawal(serviceId = 88, customerId = 11)
    }

    @Test
    fun `finds identity accounts across only the assigned wallets`() {
        val company = Company(1, "Empresa", "123", true)
        val sourceCustomer = Customer(customerId = 10, company = company, name = "Ana",
            identificationNumber = "12.345", walletId = 1)
        val secondCustomer = sourceCustomer.copy(customerId = 20, walletId = 2)
        val accounts = listOf(
            Service(serviceId = 100, customerId = 10, walletId = 1, debt = BigDecimal("100")),
            Service(serviceId = 200, customerId = 20, walletId = 2, debt = BigDecimal("200"))
        )
        whenever(customerRepository.findById(10)).thenReturn(Optional.of(sourceCustomer))
        whenever(customerRepository.findAllByNormalizedIdentificationNumber("12.345"))
            .thenReturn(listOf(sourceCustomer, secondCustomer))
        whenever(serviceRepository.findAllServicesByCustomersAndWallets(listOf(10, 20), listOf(1, 2)))
            .thenReturn(accounts)

        val result = service.findAllServicesByCustomerIdentity(10, listOf(1, 2))

        assertEquals(listOf(100L, 200L), result.map { it.serviceId })
        verify(serviceRepository).findAllServicesByCustomersAndWallets(listOf(10, 20), listOf(1, 2))
    }

    @Test
    fun `does not query identity accounts without assigned wallets`() {
        assertEquals(emptyList<Service>(), service.findAllServicesByCustomerIdentity(10, emptyList()))
    }
}
