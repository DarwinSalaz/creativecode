package com.portafolio.controllers

import com.portafolio.dtos.*
import com.portafolio.mappers.ServiceMapper
import com.portafolio.models.*
import com.portafolio.repositories.ApplicationUserRepository
import com.portafolio.repositories.CustomerRepository
import com.portafolio.repositories.ServiceRepository
import com.portafolio.repositories.RelUserWalletRepository
import com.portafolio.repositories.WalletRepository
import com.portafolio.services.ApplicationUserService
import com.portafolio.services.ServicesService
import com.portafolio.services.ServiceWalletTransferService
import com.portafolio.services.Utilities
import io.jsonwebtoken.JwtException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.*
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import javax.validation.Valid

@Validated
@RestController
@CrossOrigin(origins = ["*"], methods= [RequestMethod.GET, RequestMethod.POST, RequestMethod.PUT])
class ServiceController {

    private val log = LoggerFactory.getLogger(this::class.java)

    @Autowired
    lateinit var service: ServicesService

    @Autowired
    lateinit var mapper: ServiceMapper

    @Autowired
    lateinit var applicationUserService: ApplicationUserService

    @Autowired
    lateinit var applicationUserRepository: ApplicationUserRepository

    @Autowired
    lateinit var repository: ServiceRepository

    @Autowired
    lateinit var relUserWalletRepository: RelUserWalletRepository

    @Autowired
    lateinit var customerRepository: CustomerRepository

    @Autowired
    lateinit var walletRepository: WalletRepository

    @Autowired
    lateinit var utilities: Utilities

    @Autowired
    lateinit var serviceWalletTransferService: ServiceWalletTransferService

    @PostMapping("/service/create")
    fun createService(@Valid @RequestBody serviceDto: ServiceDto,
                      @RequestHeader("Authorization") authorization: String) : ResponseEntity<Any> {

        val token = if (authorization.contains("Bearer")) authorization.split(" ")[1] else authorization
        val applicationUsername : String = applicationUserService.verifyToken(token)
        val user = applicationUserRepository.findByUsername(applicationUsername)

        user ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("UNAUTHORIZED")

        val initialPayment = if (serviceDto.directPurchase) serviceDto.totalValue else serviceDto.initialPayment
        val serviceCreated = service.save(mapper.map(serviceDto, user.applicationUserId), user, initialPayment)

        return ResponseEntity.status(HttpStatus.OK).body(serviceCreated)
    }

    @PutMapping("/service/update")
    fun updateService(@Valid @RequestBody serviceDto: ServiceUpdateDto,
                      @RequestHeader("Authorization") authorization: String) : ResponseEntity<Any> {
        val token = if (authorization.contains("Bearer")) authorization.split(" ")[1] else authorization
        val applicationUsername : String = applicationUserService.verifyToken(token)
        val user = applicationUserRepository.findByUsername(applicationUsername)

        user ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("UNAUTHORIZED")

        service.updateService(serviceDto)

        return ResponseEntity(mapOf("code" to "ok", "message" to "success"), HttpStatus.OK)
    }

    @PutMapping("/service/next-payment-date")
    fun updateNextPaymentDate(
        @Valid @RequestBody request: NextPaymentDateRequest,
        @RequestHeader("Authorization") authorization: String
    ): ResponseEntity<Any> {
        return try {
            val token = if (authorization.contains("Bearer")) authorization.split(" ")[1] else authorization
            val applicationUsername = applicationUserService.verifyToken(token)
            applicationUserRepository.findByUsername(applicationUsername)
                ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("UNAUTHORIZED")

            val updatedDate = service.rescheduleNextPayment(request.serviceId, request.nextPaymentDate)
            ResponseEntity.ok(NextPaymentDateResponse(request.serviceId, updatedDate))
        } catch (error: IllegalArgumentException) {
            ResponseEntity.badRequest().body(mapOf("message" to (error.message ?: "Fecha inválida")))
        }
    }

    @ExceptionHandler(JwtException::class)
    fun handleConstraintViolation(ex: JwtException): ResponseEntity<Map<String, String>> {

        return ResponseEntity(mapOf("code" to "invalid_input", "message" to ex.message!!), HttpStatus.BAD_REQUEST)
    }

    @GetMapping("/service/services_by_customer")
    fun findAllServicesByUser(
        @RequestHeader("customerid") customerId: Long?
    ) : List<ServicesByCustomerResponse> {
        log.info("[findAllServicesByUser] Controller - se consultan los servicios del usuario, customerId: $customerId")

        val services = service.findAllServicesByUser(customerId)

        return services.map { mapper.mapServicesByUser(it) }.toMutableList()
    }

    @GetMapping("/service/accounts_by_customer_identity")
    fun findAccountsByCustomerIdentity(
        @RequestHeader("customerid") customerId: Long,
        @RequestHeader("Authorization") authorization: String
    ): ResponseEntity<Any> {
        val token = if (authorization.contains("Bearer")) authorization.split(" ")[1] else authorization
        val username = applicationUserService.verifyToken(token)
        val user = applicationUserRepository.findByUsername(username)
            ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("UNAUTHORIZED")
        val selectedCustomer = customerRepository.findById(customerId).orElse(null)
            ?: return ResponseEntity.notFound().build()
        val assignedWalletIds = relUserWalletRepository.findAllWalletsByUser(user.applicationUserId)
            ?.map { it.walletId }
            ?.distinct()
            ?: emptyList()

        if (!assignedWalletIds.contains(selectedCustomer.walletId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("La cartera del cliente no está asignada al usuario.")
        }

        val accounts = service.findAllServicesByCustomerIdentity(customerId, assignedWalletIds).map { account ->
            mapper.mapServicesByUser(account).also { response ->
                response.walletName = walletRepository.findById(account.walletId).orElse(null)?.name
            }
        }

        return ResponseEntity.ok(accounts)
    }

    @PostMapping("/service/services_schedule")
    fun findServicesSchedule(
        @Valid @RequestBody walletRequest: WalletRequest
    ) : List<ServiceScheduleResponse>? {

        /*try {
            date = if (dateStr != null) LocalDateTime.parse(dateStr, formatter) else null
        } catch (e: Exception) {
            log.error("Invalid date format for {}", dateStr, e)
        }*/

        var services = service.findServiceSchedule(walletRequest.walletIds ?: listOf())

        if (services != null) {
            services = if (walletRequest.expiredServices == true)
                getExpiredServicesByDate(services, walletRequest.date ?: LocalDateTime.now())
            else
                getServicesByDate(services, walletRequest.date ?: LocalDateTime.now())
        }

        return if (services != null) mapper.map(services) else listOf()
    }

    @PostMapping("/service/expired_services")
    fun getExpiredServices(
        @Valid @RequestBody walletRequest: WalletRequest
    ) : List<ServiceScheduleResponse>? {
        var services = service.findServiceSchedule(walletRequest.walletIds ?: listOf())

        if (services != null) {
            services = getExpiredServicesByDate(services, walletRequest.date ?: LocalDateTime.now())
        }

        return if (services != null) mapper.map(services) else listOf()
    }

    fun getServicesByDate(services: List<ServiceSchedule>, date: LocalDateTime) = services
        .filter { it.nextPaymentDate != null }
        .filter {
            it.nextPaymentDate!!.truncatedTo(ChronoUnit.DAYS) == date.truncatedTo(ChronoUnit.DAYS)
        }

    fun getExpiredServicesByDate(services: List<ServiceSchedule>, date: LocalDateTime) = services
        .filter { it.nextPaymentDate != null }
        .filter {
            it.hasExpiredPayment == true || it.nextPaymentDate!!.truncatedTo(ChronoUnit.DAYS) < date.truncatedTo(ChronoUnit.DAYS)
        }

    @PostMapping("/service/cancel_service")
    fun cancelService(
        @Valid @RequestBody cancelServiceRequest: CancelServiceRequest,
        @RequestHeader("Authorization") authorization: String): ResponseEntity<Map<String, String>>
    {
        val token = if (authorization.contains("Bearer")) authorization.split(" ")[1] else authorization
        val applicationUsername : String = applicationUserService.verifyToken(token)
        val user = applicationUserRepository.findByUsername(applicationUsername)

        user ?: return ResponseEntity(mapOf("code" to "error", "message" to "fail"), HttpStatus.BAD_REQUEST)
        if (user.userProfileId != 1) {
            return ResponseEntity(mapOf("code" to "forbidden", "message" to "Solo un administrador puede cancelar ventas."), HttpStatus.FORBIDDEN)
        }

        service.cancelService(cancelServiceRequest, user.applicationUserId)

        return ResponseEntity(mapOf("code" to "ok", "message" to "success"), HttpStatus.OK)
    }

    @PostMapping("service/report")
    fun reportService(@Valid @RequestBody request: ResumeWalletRequest): ServiceReportResponse {
        val start = request.startsAt.truncatedTo(ChronoUnit.DAYS)
        val end = request.endsAt.withHour(23).withMinute(59).withSecond(59)
        val applicationUserId = request.applicationUserId ?: 0L

        val data = repository.reportService(request.walletId, start, end, applicationUserId)
        val products = repository.findProductsSold(request.walletId, start, end, applicationUserId)

        return mapper.mapReport(data, products)
    }

    @PostMapping("payment/report")
    fun reportPayments(@Valid @RequestBody request: ResumeWalletRequest): PaymentReportResponse {

        val data = repository.reportPayments(request.walletId, request.startsAt.truncatedTo(ChronoUnit.DAYS), request.endsAt.withHour(23).withMinute(59).withSecond(59), request.applicationUserId ?: 0L)

        return mapper.mapPaymentReport(data)
    }

    @PostMapping("expired/report")
    fun reportExpiredServices(@Valid @RequestBody request: ResumeWalletRequest): ExpiredServiceReportResponse {
        val data = repository.reportExpiredServices(request.walletId, request.startsAt.truncatedTo(ChronoUnit.DAYS), request.endsAt.withHour(23).withMinute(59).withSecond(59), request.applicationUserId ?: 0L)

        return mapper.mapExpiredServicesReport(data)
    }

    @PostMapping("withdrawal/report")
    fun reportWithdrawalServices(@Valid @RequestBody request: ResumeWalletRequest): ExpiredServiceReportResponse {
        val data = repository.reportMarkedForWithdrawalServices(request.walletId, request.startsAt.truncatedTo(ChronoUnit.DAYS), request.endsAt.withHour(23).withMinute(59).withSecond(59), request.applicationUserId ?: 0L)

        return mapper.mapExpiredServicesReport(data)
    }

    @PostMapping("canceled/report")
    fun reportCanceledServices(@Valid @RequestBody request: ResumeWalletRequest): ExpiredServiceReportResponse {
        val data = repository.reportCanceledServices(request.walletId, request.startsAt.truncatedTo(ChronoUnit.DAYS), request.endsAt.withHour(23).withMinute(59).withSecond(59), request.applicationUserId ?: 0L)

        return mapper.mapExpiredServicesReport(data)
    }

    @PostMapping("/wallet-resume", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun getWalletResume(@RequestBody request: ResumeWalletRequest): ResponseEntity<WalletResumeResponse> {
        val response = service.generateWalletReportData(request)
        return ResponseEntity.ok(response)
    }

    @PostMapping("/mark-for-withdrawal")
    fun markForWithdrawal(
        @RequestBody request: markServiceDTO,
        @RequestHeader("Authorization") authorization: String
    ): ResponseEntity<Map<String, String>> {
        val user = getAuthenticatedUser(authorization)
            ?: return ResponseEntity(mapOf("status" to "unauthorized"), HttpStatus.UNAUTHORIZED)
        if (user.userProfileId !in listOf(1, 3, 4)) {
            return ResponseEntity(mapOf("status" to "forbidden"), HttpStatus.FORBIDDEN)
        }
        if (user.userProfileId == 4) {
            val account = repository.findById(request.serviceId).orElse(null)
                ?: return ResponseEntity(mapOf("status" to "not_found"), HttpStatus.NOT_FOUND)
            val assignedWalletIds = relUserWalletRepository.findAllWalletsByUser(user.applicationUserId)
                ?.map { it.walletId }
                ?: emptyList()
            if (!assignedWalletIds.contains(account.walletId)) {
                return ResponseEntity(mapOf("status" to "forbidden"), HttpStatus.FORBIDDEN)
            }
        }
        service.markForWithdrawal(request.serviceId, request.customerId)
        return ResponseEntity.ok(mapOf("status" to "ok"))
    }

    @PostMapping("/mark-as-lost")
    fun markAsLost(
        @RequestBody request: markServiceDTO,
        @RequestHeader("Authorization") authorization: String
    ): ResponseEntity<Map<String, String>> {
        val user = getAuthenticatedUser(authorization)
            ?: return ResponseEntity(mapOf("status" to "unauthorized"), HttpStatus.UNAUTHORIZED)
        if (user.userProfileId != 1) {
            return ResponseEntity(mapOf("status" to "forbidden"), HttpStatus.FORBIDDEN)
        }
        service.markAsLost(request.serviceId, request.customerId)
        return ResponseEntity.ok(mapOf("status" to "ok"))
    }

    @PostMapping("/service/delete")
    fun deleteService(
        @Valid @RequestBody deleteServiceRequest: DeleteServiceRequest,
        @RequestHeader("Authorization") authorization: String
    ): ResponseEntity<Any> {
        val token = if (authorization.contains("Bearer")) authorization.split(" ")[1] else authorization
        val applicationUsername: String = applicationUserService.verifyToken(token)
        val user = applicationUserRepository.findByUsername(applicationUsername)

        user ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("UNAUTHORIZED")
        if (user.userProfileId != 1) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(mapOf("code" to "forbidden", "message" to "Solo un administrador puede eliminar ventas."))
        }

        try {
            service.deleteService(deleteServiceRequest, user)
            return ResponseEntity.ok(mapOf("code" to "ok", "message" to "Servicio eliminado exitosamente"))
        } catch (e: IllegalArgumentException) {
            return ResponseEntity.badRequest().body(mapOf("code" to "error", "message" to e.message))
        } catch (e: Exception) {
            log.error("Error eliminando servicio", e)
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(mapOf("code" to "error", "message" to (e.message ?: "Error interno del servidor")))
        }
    }

    @PostMapping("/service/wallet-transfer/preview")
    fun previewWalletTransfer(
        @Valid @RequestBody request: ServiceWalletTransferRequest,
        @RequestHeader("Authorization") authorization: String
    ): ResponseEntity<Any> {
        val user = getAuthenticatedUser(authorization)
            ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("message" to "UNAUTHORIZED"))

        return try {
            ResponseEntity.ok(serviceWalletTransferService.preview(request, user))
        } catch (e: SecurityException) {
            ResponseEntity.status(HttpStatus.FORBIDDEN).body(mapOf("message" to e.message))
        } catch (e: IllegalArgumentException) {
            ResponseEntity.badRequest().body(mapOf("message" to e.message))
        }
    }

    @PostMapping("/service/wallet-transfer")
    fun transferWallet(
        @Valid @RequestBody request: ServiceWalletTransferRequest,
        @RequestHeader("Authorization") authorization: String
    ): ResponseEntity<Any> {
        val user = getAuthenticatedUser(authorization)
            ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("message" to "UNAUTHORIZED"))

        return try {
            ResponseEntity.ok(serviceWalletTransferService.transfer(request, user))
        } catch (e: SecurityException) {
            ResponseEntity.status(HttpStatus.FORBIDDEN).body(mapOf("message" to e.message))
        } catch (e: IllegalArgumentException) {
            ResponseEntity.badRequest().body(mapOf("message" to e.message))
        } catch (e: Exception) {
            log.error("Error trasladando venta de cartera", e)
            ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(mapOf("message" to (e.message ?: "Error interno del servidor")))
        }
    }

    private fun getAuthenticatedUser(authorization: String): com.portafolio.entities.ApplicationUser? {
        val token = if (authorization.contains("Bearer")) authorization.split(" ")[1] else authorization
        val applicationUsername = applicationUserService.verifyToken(token)
        return applicationUserRepository.findByUsername(applicationUsername)
    }

}
