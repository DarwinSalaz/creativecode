package com.portafolio.services

import com.portafolio.entities.CashMovement
import java.math.BigDecimal

object PaymentMethodTotalCalculator {
    fun total(movements: List<CashMovement>, method: String): BigDecimal =
        movements
            .filter { (it.paymentMethod ?: "CASH") == method }
            .fold(BigDecimal.ZERO) { total, movement ->
                val amount = movement.value
                    .add(movement.commission)
                    .add(downPaymentAmount(movement))
                if (movement.cashMovementType == "cancel_payment") total.subtract(amount) else total.add(amount)
            }

    private fun downPaymentAmount(movement: CashMovement): BigDecimal =
        if (movement.cashMovementType == "new_service") BigDecimal.ZERO
        else movement.downPayments ?: BigDecimal.ZERO
}
