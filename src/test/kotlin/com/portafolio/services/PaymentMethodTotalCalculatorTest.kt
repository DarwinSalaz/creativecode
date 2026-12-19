package com.portafolio.services

import com.portafolio.entities.CashMovement
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class PaymentMethodTotalCalculatorTest {
    @Test
    fun `includes initial payments and excludes separately reported down payment`() {
        val movements = listOf(
            movement("new_service", "7629468", "1040382", "4044440", paymentId = 1),
            movement("cancel_payment", "7629468", "1040382", "0", paymentId = 1),
            movement("new_service", "749760", "102240", "173000", paymentId = 2)
        )

        assertEquals(BigDecimal("852000"), PaymentMethodTotalCalculator.total(movements, "CASH"))
    }

    @Test
    fun `includes financed down payment in regular payment and its cancellation`() {
        val movements = listOf(
            movement("fee_payment", "880", "120", "200", paymentId = 3),
            movement("cancel_payment", "880", "120", "200", paymentId = 3)
        )

        assertEquals(BigDecimal.ZERO, PaymentMethodTotalCalculator.total(movements, "CASH"))
    }

    @Test
    fun `keeps transfer payments separate and treats legacy null method as cash`() {
        val movements = listOf(
            movement("fee_payment", "88", "12", "0", paymentId = 4, method = "TRANSFER"),
            movement("new_service", "176", "24", "50", paymentId = 5)
        )

        assertEquals(BigDecimal("200"), PaymentMethodTotalCalculator.total(movements, "CASH"))
        assertEquals(BigDecimal("100"), PaymentMethodTotalCalculator.total(movements, "TRANSFER"))
    }

    private fun movement(
        type: String,
        value: String,
        commission: String,
        downPayment: String,
        paymentId: Long,
        method: String? = null
    ) = CashMovement(
        cashMovementType = type,
        movementType = if (type == "cancel_payment") "OUT" else "IN",
        applicationUserId = 1,
        paymentId = paymentId,
        serviceId = 1,
        value = BigDecimal(value),
        description = null,
        cashControlId = 1,
        commission = BigDecimal(commission),
        downPayments = BigDecimal(downPayment),
        paymentMethod = method,
        walletId = 1,
        expenseId = null,
        revenueId = null
    )
}
