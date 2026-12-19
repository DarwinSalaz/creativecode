package com.portafolio.services

import com.portafolio.dtos.*
import com.portafolio.entities.*
import com.portafolio.models.ServiceSchedule
import com.portafolio.repositories.*
import com.portafolio.services.InventoryMovementService
import com.portafolio.entities.MovementType
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.annotation.Propagation
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import org.springframework.transaction.annotation.Transactional

@org.springframework.stereotype.Service
class ServicesService(
    val expenseRepository: ExpenseRepository,
    val revenueRepository: RevenueRepository
) {
    private val log = LoggerFactory.getLogger(this::class.java)

    @Autowired
    private lateinit var repository: ServiceRepository

    @Autowired
    private lateinit var cashControlService: CashControlService

    @Autowired
    private lateinit var productRepository: ProductRepository

    @Autowired
    private lateinit var cashMovementRepository: CashMovementRepository

    @Autowired
    private lateinit var customerRepository: CustomerRepository

    @Autowired
    private lateinit var walletRepository: WalletRepository

    @Autowired
    private lateinit var logCancelServiceRepository: LogCancelServiceRepository

    @Autowired
    private lateinit var serviceDownPaymentPaymentRepository: ServiceDownPaymentPaymentRepository

    @Autowired
    private lateinit var paymentService: PaymentService

    @Autowired
    private lateinit var paymentRepository: PaymentRepository

    @Autowired
    private lateinit var inventoryMovementService: InventoryMovementService

    //@Autowired
    //private lateinit var paymentScheduleRepository: PaymentScheduleRepository

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun save(service: Service, applicationUser: ApplicationUser, initialPayment: BigDecimal?) : Service {

        //validate if the user has an active cash control
        val activeCashControl : CashControl = cashControlService.findActiveCashControlByUser(service.applicationUserId)

        var commission = initialPayment?.multiply(0.12.toBigDecimal())?.setScale(2) ?: BigDecimal.ZERO

        // Esto pasa cuando es una compra de contado
        if (service.debt.compareTo(BigDecimal.ZERO) == 0) {
            commission = BigDecimal.ZERO
            service.state = "fully_paid"
            service.pendingFees = 0
        }

        val deposit = initialPayment?.subtract(commission)?.setScale(2) ?: BigDecimal.ZERO
        val transactionValue = service.downPayment.add(initialPayment ?: BigDecimal.ZERO)

        cashControlService.updateValueForInputCash(activeCashControl, transactionValue, commission, service.downPayment, true)

        val cashControlId: Long = activeCashControl.cashControlId

        // Update product left quantity using inventory movements
        service.serviceProducts.forEach { p ->
            val product = productRepository.findById(p.productId).orElse(null)
            if (product != null && p.quantity > 0) {
                try {
                    val movementRequest = InventoryMovementRequest(
                        productId = p.productId,
                        movementType = MovementType.SALIDA,
                        quantity = p.quantity,
                        description = "Venta de servicio #${service.serviceId}",
                        walletId = service.walletId
                    )
                    
                    inventoryMovementService.registerMovement(
                        movementRequest, 
                        service.applicationUserId, 
                        applicationUser.username
                    )
                } catch (e: Exception) {
                    log.error("Error registering inventory movement for product ${p.productId}: ${e.message}")
                    // Fallback to direct update if movement fails
                    val leftQuantity = product.leftQuantity ?: 0
                    if (leftQuantity >= p.quantity) {
                        product.leftQuantity = leftQuantity - p.quantity
                        productRepository.save(product)
                    }
                }
            }
        }

        val serviceSaved = repository.save(service)

        val payment = if (initialPayment != null && initialPayment > BigDecimal.ZERO) {
            paymentService.savePayment(serviceSaved.serviceId, initialPayment, applicationUser)
        } else null

        val customer = customerRepository.findById(serviceSaved.customerId).get()

        val cashMovement = CashMovement(
            cashMovementType = "new_service",
            movementType = "IN",
            applicationUserId = service.applicationUserId,
            paymentId = payment?.paymentId,
            serviceId = serviceSaved.serviceId,
            value = deposit ?: BigDecimal.ZERO,
            description = customer.name + if (customer.lastName != null) " " + customer.lastName else "",
            cashControlId = cashControlId,
            commission = commission,
            downPayments = service.downPayment,
            walletId = service.walletId,
            expenseId = null,
            revenueId = null
        )

        cashMovementRepository.save(cashMovement)


        if (service.payDownInInstallments && service.downPayment > BigDecimal.ZERO && payment != null) {
            val dpPayment = ServiceDownPaymentPayment(
                service = serviceSaved,
                payment = payment,
                value = service.downPayment
            )
            serviceDownPaymentPaymentRepository.save(dpPayment)
        }


        /*if (service.nextPaymentDate != null) {
            val paymentSchedule = PaymentSchedule (
                serviceId = serviceSaved.serviceId,
                paymentDate = service.nextPaymentDate,
                value = service.feeValue,
                status = "pending",
                paymentNum = 1,
                note = null,
                associatedPaymentId = null,
                customerId = service.customerId
            )

            paymentScheduleRepository.save(paymentSchedule)
        }*/

        return serviceSaved
    }

    fun findAllServicesByUser(customerId: Long?) : List<Service> {
        if(customerId == null) return listOf()
        log.info("[findAllServicesByUser] Consultando informacion de los servicios del usuario, customerId: $customerId");
        val services : List<Service>? = repository.findAllServicesByUser(customerId)
        log.info("[findAllServicesByUser] Los servicios encontrados para cliente $customerId, tamaño: ${services?.size} servicios: $services");

        return if( services.isNullOrEmpty() ) listOf() else services
    }

    fun findAllServicesByCustomerIdentity(customerId: Long, walletIds: List<Int>): List<Service> {
        if (walletIds.isEmpty()) return emptyList()

        val customer = customerRepository.findById(customerId).orElse(null) ?: return emptyList()
        val identificationNumber = customer.identificationNumber?.trim()
        val customerIds = if (identificationNumber.isNullOrEmpty()) {
            listOf(customer.customerId)
        } else {
            customerRepository.findAllByNormalizedIdentificationNumber(identificationNumber)
                .map { it.customerId }
                .distinct()
        }

        return repository.findAllServicesByCustomersAndWallets(customerIds, walletIds).orEmpty()
    }

    fun findServiceSchedule(walletIds: List<Int>) : List<ServiceSchedule>? {
        return if (walletIds.isNotEmpty())
            repository.findServicesSchedule(walletIds)
        else {
            val services = repository.findServicesSchedule()

            /*services?.groupBy { it.customerId }?.map {
                    ServiceSchedule(
                        customerId = it.key,
                        name = it.value[0].name,
                        lastName = it.value[0].lastName,
                        icon = it.value[0].icon,
                        feeValue = it.value.map { s -> s.feeValue }.fold (BigDecimal.ZERO) { a, b -> a.add(b) },
                        nextPaymentDate = it.value[0].nextPaymentDate
                    )
                }*/
            services

        }

    }

    @Transactional
    fun updateService(updateServiceDto: ServiceUpdateDto) {
        val service = repository.findById(updateServiceDto.serviceId).get()

        service.quantityOfFees = updateServiceDto.quantityOfFees
        service.feeValue = updateServiceDto.feeValue
        service.pendingFees = service.debt.divide(service.feeValue, 0, RoundingMode.CEILING).toInt()

        repository.save(service)
    }

    @Transactional
    fun cancelService(cancelServiceRequest: CancelServiceRequest, applicationUserId: Long) {
        val service = repository.findById(cancelServiceRequest.serviceId).get()
        val serviceProducts = service.serviceProducts
        val productIdsToCancel = cancelServiceRequest.productIds

        serviceProducts.filter { productIdsToCancel.contains(it.productId) }
            .forEach { it.enabled = false }

        // Update product left quantity using inventory movements
        productIdsToCancel.forEach { productId ->
            val product = productRepository.findById(productId).orElse(null)
            if (product != null) {
                try {
                    // Find the service product to get the quantity
                    val serviceProduct = serviceProducts.find { it.productId == productId }
                    if (serviceProduct != null && serviceProduct.quantity > 0) {
                        val movementRequest = InventoryMovementRequest(
                            productId = productId,
                            movementType = MovementType.ENTRADA,
                            quantity = serviceProduct.quantity,
                            description = "Cancelación de servicio #${service.serviceId}",
                            walletId = service.walletId
                        )
                        
                        inventoryMovementService.registerMovement(
                            movementRequest, 
                            applicationUserId, 
                            "Sistema" // Usuario del sistema para cancelaciones
                        )
                    }
                } catch (e: Exception) {
                    log.error("Error registering inventory movement for product ${productId}: ${e.message}")
                    // Fallback to direct update if movement fails
                    var leftQuantity = product.leftQuantity ?: 0
                    product.leftQuantity = ++leftQuantity
                    productRepository.save(product)
                }
            }
        }

        service.debt = service.debt.subtract(cancelServiceRequest.discount)
        service.discount = service.discount.add(cancelServiceRequest.discount)
        service.totalValue = service.totalValue.subtract(cancelServiceRequest.discount)
        service.observations = if(service.observations != null)
            service.observations + "\n - Proceso de cancelación de productos aplicado a este servicio"
        else null

        if (serviceProducts.none { it.enabled } || service.debt.compareTo(BigDecimal.ZERO) == 0) {
            service.state = "canceled"
        }

        repository.save(service)

        saveLogCancelService(cancelServiceRequest, applicationUserId, service.state == "canceled")
    }

    fun saveLogCancelService(cancelServiceRequest: CancelServiceRequest, applicationUserId: Long, completeCancellation: Boolean) {
        val logCancelService = LogCancelService(
            applicationUserId = applicationUserId,
            serviceId = cancelServiceRequest.serviceId,
            productIds = cancelServiceRequest.productIds.toString(),
            completeCancellation = completeCancellation
        )

        logCancelServiceRepository.save(logCancelService)
    }

    @Transactional
    fun updateServiceForPayment(serviceId: Long, value: BigDecimal, nextPaymentDate: LocalDateTime?, depositPayment: BigDecimal?) : Service {
        val service = repository.findById(serviceId).get()

        service.debt = service.debt - value
        service.pendingFees = if (service.feeValue.compareTo(BigDecimal.ZERO) > 0) {
            service.debt.divide(service.feeValue, 0, RoundingMode.CEILING).toInt()
        } else {
            0
        }
        service.nextPaymentDate = nextPaymentDate ?: service.nextPaymentDate
        if (depositPayment != null && depositPayment !== BigDecimal.ZERO) {
            service.downPayment = service.downPayment.add(depositPayment)
        }
        service.state = if (service.debt.compareTo(BigDecimal.ZERO) == 0) "fully_paid" else "paying"

        service.pendingValue = if (service.feeValue.compareTo(BigDecimal.ZERO) > 0) {
            getPendingValue(value, service.pendingValue, service.feeValue, service.state)
        } else {
            service.debt
        }


        if (service.hasExpiredPayment == true && value.compareTo(service.feeValue) >= 0) {
            service.hasExpiredPayment = false
        } else if (service.hasExpiredPayment != true && value.compareTo(BigDecimal.ZERO) == 0) {
            service.hasExpiredPayment = true
        }

        return repository.save(service)
    }

    fun generateWalletReportData(dto: ResumeWalletRequest): WalletResumeResponse {
        val expenses = expenseRepository
            .findByWalletAndDateRange(dto.walletId, dto.startsAt, dto.endsAt)
            .filter { dto.applicationUserId == null || it.applicationUserId == dto.applicationUserId }

        val revenues = revenueRepository
            .findByWalletAndDateRange(dto.walletId, dto.startsAt, dto.endsAt)
            .filter { dto.applicationUserId == null || it.applicationUserId == dto.applicationUserId }

        val wallet = walletRepository.findById(dto.walletId)
            .orElseThrow { IllegalArgumentException("Wallet not found: ${dto.walletId}") }

        val incomeData = revenues.map {
            WalletTransactionSummary(
                type = "income",
                date = it.revenueDate,
                category = it.revenueType,
                value = it.value,
                justification = it.justification
            )
        }

        val expenseData = expenses.map {
            WalletTransactionSummary(
                type = "expense",
                date = it.expenseDate,
                category = it.expenseType,
                value = it.value,
                justification = it.justification
            )
        }

        val totalIncome = incomeData.fold(BigDecimal.ZERO) { acc, it -> acc + it.value }
        val totalExpense = expenseData.fold(BigDecimal.ZERO) { acc, it -> acc + it.value }
        val finalBalance = totalIncome - totalExpense

        return WalletResumeResponse(
            walletName = wallet.name,
            startsAt = dto.startsAt,
            endsAt = dto.endsAt,
            incomes = incomeData,
            expenses = expenseData,
            totalIncome = totalIncome,
            totalExpense = totalExpense,
            finalBalance = finalBalance
        )
    }

    @Transactional
    fun updateNextPaymentDate(nextPaymentDate: LocalDateTime?, serviceId: Long) {
        repository.updateNextPaymentDateService(nextPaymentDate, serviceId)
    }

    @Transactional
    fun rescheduleNextPayment(serviceId: Long, nextPaymentDate: LocalDate): LocalDate {
        if (nextPaymentDate.isBefore(LocalDate.now())) {
            throw IllegalArgumentException("La fecha del próximo pago no puede ser anterior a hoy")
        }

        val service = repository.findById(serviceId)
            .orElseThrow { IllegalArgumentException("Cuenta no encontrada") }
        if (service.deletedAt != null || service.state in listOf("canceled", "deleted")) {
            throw IllegalArgumentException("No se puede cambiar la fecha de una cuenta cancelada o eliminada")
        }
        if (service.state == "fully_paid" || service.debt.compareTo(BigDecimal.ZERO) == 0) {
            throw IllegalArgumentException("No se puede cambiar la fecha de una cuenta pagada")
        }

        service.nextPaymentDate = nextPaymentDate.atStartOfDay()
        service.hasExpiredPayment = false
        repository.save(service)
        return nextPaymentDate
    }

    fun getPendingValue(value: BigDecimal, pendingValue: BigDecimal?, feeValue: BigDecimal, state: String): BigDecimal? {
        val hasPendingValue = pendingValue != null
        val isPendingValue = hasPendingValue && ( value.compareTo(pendingValue) == 0 || pendingValue!!.add(feeValue).compareTo(value) == 0 )

        return if (!hasPendingValue && value < feeValue) {
            feeValue - value
        } else if (state == "fully_paid" || isPendingValue) {
            null
        } else if (hasPendingValue && value < pendingValue) {
            pendingValue!!.subtract(value)
        } else if (hasPendingValue && value > pendingValue && value < feeValue) {
            feeValue.subtract(value.subtract(pendingValue))
        } else if (hasPendingValue && value > feeValue && value < feeValue.add(pendingValue)) {
            feeValue.add(pendingValue).subtract(value)
        } else if (hasPendingValue && value > feeValue.add(pendingValue)) {
            null
        } else {
            pendingValue
        }
    }

    @Transactional
    fun markForWithdrawal(serviceId: Long, customerId: Long) {
        val service = repository.findById(serviceId).orElseThrow {
            IllegalArgumentException("Servicio no encontrado")
        }

        if (service.customerId != customerId) {
            throw IllegalArgumentException("El cliente no corresponde al servicio indicado")
        }

        val customer = customerRepository.findById(customerId).orElseThrow {
            IllegalArgumentException("Cliente no encontrado")
        }

        service.markedForWithdrawal = true
        customer.blocked = true

        repository.save(service)
        customerRepository.save(customer)
    }

    @Transactional
    fun markAsLost(serviceId: Long, customerId: Long) {
        val service = repository.findById(serviceId).orElseThrow {
            IllegalArgumentException("Servicio no encontrado")
        }

        val customer = customerRepository.findById(customerId).orElseThrow {
            IllegalArgumentException("Cliente no encontrado")
        }

        service.markedAsLost = true
        customer.blocked = true

        repository.save(service)
        customerRepository.save(customer)
    }

    fun isCustomerInDebit(customerId: Long): Any {
        return repository.hasOverdueServices(customerId)
    }

    @Transactional
    fun deleteService(deleteServiceRequest: DeleteServiceRequest, user: ApplicationUser) {

        val service = repository.findById(deleteServiceRequest.serviceId).orElseThrow {
            IllegalArgumentException("Servicio no encontrado")
        }

        val activePayments = paymentRepository.findAllPaymentsByServiceId(service.serviceId)?.
                filter { it.status != "canceled" }

        if (activePayments != null && activePayments.isNotEmpty()) {
            throw IllegalArgumentException("No se puede eliminar el servicio porque tiene uno o más pagos activos asociados. Cancele los pagos antes de eliminarlo.")
        }

        val cashMovementService = cashMovementRepository.findCashMovementsByServiceId(service.serviceId).first()

        val cashControlId = cashMovementService.cashControlId
            ?: throw IllegalArgumentException("No se encontró CashMovement para el serviceId dado")
        val cashControl = cashControlService.findCashControlById(cashControlId)
            ?: throw IllegalArgumentException("No se encontró CashControl para el id dado")

        cashControlService.updateValueForInputCash(
            cashControl,
            service.downPayment.multiply((-1).toBigDecimal()),
            BigDecimal.ZERO,
            service.downPayment.multiply((-1).toBigDecimal()),
            false,
            true
        )

        // Update product left quantity using inventory movements
        service.serviceProducts.forEach { p ->
            val product = productRepository.findById(p.productId).orElse(null)
            if (product != null && p.quantity > 0) {
                try {
                    val movementRequest = InventoryMovementRequest(
                        productId = p.productId,
                        movementType = MovementType.ENTRADA,
                        quantity = p.quantity,
                        description = "Eliminación de servicio #${service.serviceId}",
                        walletId = service.walletId
                    )
                    
                    inventoryMovementService.registerMovement(
                        movementRequest, 
                        user.applicationUserId, 
                        user.username
                    )
                } catch (e: Exception) {
                    log.error("Error registering inventory movement for product ${p.productId}: ${e.message}")
                    // Fallback to direct update if movement fails
                    val leftQuantity = product.leftQuantity ?: 0
                    product.leftQuantity = leftQuantity + p.quantity
                    productRepository.save(product)
                }
            }
        }

        val customer = customerRepository.findById(service.customerId).get()
        val customerName = customer.name + if (customer.lastName != null) " " + customer.lastName else ""

        val cashMovement = CashMovement(
            cashMovementType = "delete_service",
            movementType = "OUT",
            applicationUserId = user.applicationUserId,
            paymentId = null,
            serviceId = service.serviceId,
            value = BigDecimal.ZERO,
            description = customerName,
            cashControlId = cashControlId,
            commission = BigDecimal.ZERO,
            downPayments = service.downPayment,
            walletId = service.walletId,
            expenseId = null,
            revenueId = null
        )

        cashMovementRepository.save(cashMovement)

        service.state = "deleted"
        service.deletedAt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
        service.deletedBy = user.username
        repository.save(service)
    }
}
