package com.portafolio.controllers

import com.portafolio.dtos.AdminLoginRequest
import com.portafolio.dtos.AdminLoginResponse
import com.portafolio.repositories.ApplicationUserRepository
import com.portafolio.services.*
import org.springframework.http.ResponseEntity
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.web.bind.annotation.*
import org.springframework.stereotype.Controller
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.web.multipart.MultipartFile
import javax.validation.Valid

@RestController
@RequestMapping("/admin/v1")
class AdminDashboardController(
    private val applicationUserService: ApplicationUserService,
    private val applicationUserRepository: ApplicationUserRepository,
    private val access: AdminAccessService,
    private val dashboard: AdminDashboardService,
    private val reports: AdminReportService,
    private val cashControls: AdminCashControlService,
    private val bulkUploads: AdminBulkUploadService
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
    ) = access.authenticate(authorization).let {
        dashboard.dashboard(months, walletId, it.companyId, it.applicationUserId)
    }

    @GetMapping("/wallets/{walletId}/overview")
    fun walletOverview(
        @RequestHeader("Authorization") authorization: String,
        @PathVariable walletId: Int,
        @RequestParam(defaultValue = "12") months: Int
    ) = access.authenticate(authorization).let {
        dashboard.walletOverview(months, walletId, it.companyId, it.applicationUserId)
    }

    @GetMapping("/users")
    fun users(@RequestHeader("Authorization") authorization: String) =
        access.authenticate(authorization).let { user ->
            applicationUserRepository.findAllByCompanyIdOrderByNameAsc(user.companyId).map {
                com.portafolio.dtos.AdminUserOptionDto(it.applicationUserId, it.username, it.name, it.lastName, it.userProfileId, it.active)
            }
        }

    @PostMapping("/reports/{type}")
    fun report(
        @RequestHeader("Authorization") authorization: String,
        @PathVariable type: String,
        @Valid @RequestBody request: com.portafolio.dtos.ResumeWalletRequest
    ) = access.authenticate(authorization).let { reports.generate(type, request, it) }

    @GetMapping("/cash-controls")
    fun cashControls(
        @RequestHeader("Authorization") authorization: String,
        @RequestParam(defaultValue = "active") status: String
    ) = access.authenticate(authorization).let {
        cashControls.list(it.companyId, status, it.applicationUserId)
    }

    @GetMapping("/bulk-uploads/template")
    fun bulkUploadTemplate(@RequestHeader("Authorization") authorization: String): ResponseEntity<ByteArray> {
        access.authenticate(authorization)
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=plantilla-cargue-masivo.xlsx")
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(bulkUploads.template())
    }

    @PostMapping("/bulk-uploads/validate", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun validateBulkUpload(
        @RequestHeader("Authorization") authorization: String,
        @RequestParam("file") file: MultipartFile,
        @RequestParam("wallet_id") walletId: Int
    ) = access.authenticate(authorization).let { bulkUploads.validate(file, walletId, it) }

    @PostMapping("/bulk-uploads/process")
    fun processBulkUpload(
        @RequestHeader("Authorization") authorization: String,
        @RequestBody request: AdminBulkUploadProcessRequest
    ) = access.authenticate(authorization).let { bulkUploads.process(request.token, authorization, it) }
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
