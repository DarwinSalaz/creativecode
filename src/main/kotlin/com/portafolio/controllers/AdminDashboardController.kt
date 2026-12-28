package com.portafolio.controllers

import com.portafolio.dtos.AdminLoginRequest
import com.portafolio.dtos.AdminLoginResponse
import com.portafolio.repositories.ApplicationUserRepository
import com.portafolio.services.*
import org.springframework.http.ResponseEntity
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.web.bind.annotation.*
import org.springframework.stereotype.Controller
import javax.validation.Valid

@RestController
@RequestMapping("/admin/v1")
class AdminDashboardController(
    private val applicationUserService: ApplicationUserService,
    private val applicationUserRepository: ApplicationUserRepository,
    private val access: AdminAccessService,
    private val dashboard: AdminDashboardService,
    private val reports: AdminReportService,
    private val cashControls: AdminCashControlService
) {
    @PostMapping("/auth/login")
    fun login(@RequestBody request: AdminLoginRequest): AdminLoginResponse {
        if (request.username.isBlank() || request.password.isBlank()) throw AdminApiException(400, "Ingresa usuario y contraseña")
        val user = applicationUserRepository.findByUsername(request.username)
            ?: throw AdminApiException(401, "Usuario o contraseña incorrectos")
        if (!user.active || user.userProfileId != 1) throw AdminApiException(403, "Esta consola es exclusiva para administradores")
        val token = try {
            applicationUserService.logIn(request.password, request.username)
        } catch (_: BadCredentialsException) {
            throw AdminApiException(401, "Usuario o contraseña incorrectos")
        } ?: throw AdminApiException(401, "Usuario o contraseña incorrectos")
        return AdminLoginResponse(token.removePrefix("Bearer ").trim(), access.actor(user))
    }

    @GetMapping("/me")
    fun me(@RequestHeader("Authorization") authorization: String) = access.actor(access.authenticate(authorization))

    @GetMapping("/dashboard")
    fun dashboard(
        @RequestHeader("Authorization") authorization: String,
        @RequestParam(defaultValue = "12") months: Int,
        @RequestParam(required = false, name = "wallet_id") walletId: Int?
    ) = access.authenticate(authorization).let { dashboard.dashboard(months, walletId) }

    @PostMapping("/reports/{type}")
    fun report(
        @RequestHeader("Authorization") authorization: String,
        @PathVariable type: String,
        @Valid @RequestBody request: com.portafolio.dtos.ResumeWalletRequest
    ) = access.authenticate(authorization).let { reports.generate(type, request) }

    @GetMapping("/cash-controls")
    fun cashControls(
        @RequestHeader("Authorization") authorization: String,
        @RequestParam(defaultValue = "active") status: String
    ) = access.authenticate(authorization).let { cashControls.list(it.companyId, status) }
}

@ControllerAdvice(assignableTypes = [AdminDashboardController::class])
class AdminDashboardErrors {
    @ExceptionHandler(AdminApiException::class)
    fun api(error: AdminApiException) = ResponseEntity.status(error.status).body(mapOf("message" to error.message))

    @ExceptionHandler(Exception::class)
    fun unexpected(error: Exception): ResponseEntity<Map<String, String>> {
        org.slf4j.LoggerFactory.getLogger(AdminDashboardErrors::class.java).error("Admin API failure", error)
        return ResponseEntity.status(500).body(mapOf("message" to "No fue posible consultar la información administrativa"))
    }
}

@Controller
class AdminWebController {
    @GetMapping("/admin", "/admin/")
    fun index() = "forward:/admin/index.html"
}
