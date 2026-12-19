package com.portafolio.controllers

import com.portafolio.repositories.ApplicationUserRepository
import com.portafolio.services.ApplicationUserService
import com.portafolio.services.CustomerAccountHistoryService
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.CrossOrigin
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@CrossOrigin(origins = ["*"], methods = [RequestMethod.GET, RequestMethod.OPTIONS], allowedHeaders = ["*"])
class CustomerAccountHistoryController(
    private val historyService: CustomerAccountHistoryService,
    private val applicationUserService: ApplicationUserService,
    private val applicationUserRepository: ApplicationUserRepository
) {
    private val log = LoggerFactory.getLogger(this::class.java)

    @GetMapping("/reports/customer-account-history")
    fun report(
        @RequestParam("identification_number") identificationNumber: String,
        @RequestHeader("Authorization") authorization: String
    ): ResponseEntity<Any> {
        val token = if (authorization.startsWith("Bearer ")) authorization.substring(7) else authorization
        val username = applicationUserService.verifyToken(token)
        val user = applicationUserRepository.findByUsername(username)

        if (user == null || user.userProfileId != 1) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(mapOf("message" to "Operación exclusiva para administradores"))
        }

        return try {
            ResponseEntity.ok(historyService.findByIdentificationNumber(identificationNumber, user.companyId))
        } catch (error: IllegalArgumentException) {
            ResponseEntity.badRequest().body(mapOf("message" to (error.message ?: "Solicitud inválida")))
        } catch (error: DataAccessException) {
            log.error("[customer-account-history] Database error", error)
            ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(mapOf("message" to "No fue posible consultar el historial en este momento."))
        } catch (error: Exception) {
            log.error("[customer-account-history] Unexpected error", error)
            ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(mapOf("message" to "Ocurrió un error consultando el historial."))
        }
    }
}
