package com.portafolio.services

import com.portafolio.entities.*
import com.portafolio.dtos.PaymentReceiptResponse
import com.portafolio.repositories.*
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import javax.transaction.Transactional

@Service
class PaymentService {

    private val log = LoggerFactory.getLogger(this::class.java)

    @Autowired
    private lateinit var repository: PaymentRepository

    @Autowired
    private lateinit var customerRepository: CustomerRepository

    @Autowired
    private lateinit var cashControlService: CashControlService

    @Autowired
    private lateinit var servicesService: ServicesService

    @Autowired
    private lateinit var cashMovementRepository: CashMovementRepository

    @Autowired
    private lateinit var serviceDownPaymentPaymentRepository: ServiceDownPaymentPaymentRepository

    @Autowired
    private lateinit var collectionRouteService: CollectionRouteService

    @Transactional
    fun savePayment(serviceId: Long, value: BigDecimal, applicationUser: ApplicationUser): Payment {
        val payment = Payment(
            applicationUser = applicationUser,
            serviceId = serviceId,
            value = value,
            createdAt = LocalDateTime.now()
        )

        return repository.save(payment)
    }

    @Transactional
    fun save(payment: Payment, nextPaymentDate: LocalDateTime?, depositPayment: BigDecimal?) : PaymentReceiptResponse {

        require(payment.paymentMethod in setOf("CASH", "TRANSFER")) {
            "Método de pago inválido. Seleccione efectivo o transferencia."
        }

        //validate if the user has an active cash control
        val activeCashControl : CashControl = cashControlService.findActiveCashControlByUser(payment.applicationUser.applicationUserId)
        val commission = payment.value.multiply(0.12.toBigDecimal())
        val transactionValue = payment.value.add(depositPayment ?: BigDecimal.ZERO)

        cashControlService.updateValueForInputCash(activeCashControl, transactionValue, commission, depositPayment ?: BigDecimal.ZERO, false)

        val cashControlId: Long = activeCashControl.cashControlId

        val service = servicesService.updateServiceForPayment(payment.serviceId, transactionValue, nextPaymentDate, depositPayment)
        val customer = customerRepository.findById(service.customerId).get()
        val customerName = customer.name + if (customer.lastName != null) " " + customer.lastName else ""

        val paymentSaved = repository.save(payment)

        if (service.payDownInInstallments && depositPayment != null && depositPayment > BigDecimal.ZERO) {
            val dpPayment = ServiceDownPaymentPayment(
                service = service,
                payment = payment,
                value = depositPayment
            )
            serviceDownPaymentPaymentRepository.save(dpPayment)
        }

        val cashMovement = CashMovement(
            cashMovementType = "fee_payment",
            movementType = "IN",
            applicationUserId = payment.applicationUser.applicationUserId,
            paymentId = paymentSaved.paymentId,
            serviceId = paymentSaved.serviceId,
            value = payment.value.subtract(commission),
            description = customerName,
            cashControlId = cashControlId,
            commission = commission,
            downPayments = depositPayment,
            paymentMethod = payment.paymentMethod,
            walletId = service.walletId,
            expenseId = null,
            revenueId = null
        )

        cashMovementRepository.save(cashMovement)

        collectionRouteService.markServiceAsPaid(
            payment.applicationUser.applicationUserId,
            payment.serviceId
        )

        return PaymentReceiptResponse(
            paymentId = paymentSaved.paymentId,
            serviceId = paymentSaved.serviceId,
            customerName = customerName.trim(),
            paymentValue = transactionValue,
            balance = service.debt,
            paymentDate = paymentSaved.createdAt,
            nextPaymentDate = service.nextPaymentDate,
            companyName = customer.company.name,
            companyNit = customer.company.nit,
            paymentMethod = payment.paymentMethod
        )
    }

    @Transactional
    fun cancelPayment(paymentId: Long, user: ApplicationUser) : Payment {
        val payment = repository.findById(paymentId).get()
        if (payment.status == "canceled") {
            throw IllegalArgumentException("payment already canceled")
        }
        if (payment.value.compareTo(BigDecimal.ZERO) == 0) {
            payment.status = "canceled"
            payment.canceledAt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
            payment.canceledBy = user.username
            return repository.save(payment)
        }
        val cashMovementP = cashMovementRepository.findCashMovementsByPaymentId(paymentId).first()
        val cashControlId = cashMovementP.cashControlId
            ?: throw IllegalArgumentException("No se encontró CashMovement para el serviceId dado")
        val cashControl = cashControlService.findCashControlById(cashControlId)
            ?: throw IllegalArgumentException("No se encontró CashControl para el id dado")

        //val activeCashControl : CashControl = cashControlService.findActiveCashControlByUser(payment.applicationUser.applicationUserId)
        val commission = cashMovementP.commission

        val downPayment = serviceDownPaymentPaymentRepository.findByPaymentPaymentId(paymentId)
        val downPaymentValue = downPayment.firstOrNull()?.value ?: BigDecimal.ZERO

        val transactionValue = payment.value.add(downPaymentValue)

        cashControlService.updateValueForInputCash(cashControl, transactionValue.multiply((-1).toBigDecimal()), commission.multiply((-1).toBigDecimal()), downPaymentValue.multiply((-1).toBigDecimal()), false)

        //val cashControlId = activeCashControl.cashControlId

        val service = servicesService.updateServiceForPayment(payment.serviceId, transactionValue.multiply((-1).toBigDecimal()), null, downPaymentValue.multiply((-1).toBigDecimal()))
        val customer = customerRepository.findById(service.customerId).get()
        val customerName = customer.name + if (customer.lastName != null) " " + customer.lastName else ""

        payment.status = "canceled"
        payment.canceledAt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
        payment.canceledBy = user.username
        repository.save(payment)

        val cashMovement = CashMovement(
            cashMovementType = "cancel_payment",
            movementType = "OUT",
            applicationUserId = user.applicationUserId,
            paymentId = payment.paymentId,
            serviceId = payment.serviceId,
            value = payment.value.subtract(commission),
            description = customerName,
            cashControlId = cashControlId,
            commission = commission,
            downPayments = downPaymentValue,
            paymentMethod = payment.paymentMethod,
            walletId = service.walletId,
            expenseId = null,
            revenueId = null
        )

        cashMovementRepository.save(cashMovement)

        return payment
    }

    fun findById(paymentId: Long): Payment {
        return repository.findById(paymentId).get()
    }

}
