package com.portafolio.services

import com.portafolio.dtos.ResumeWalletRequest
import com.portafolio.mappers.ServiceMapper
import com.portafolio.entities.ApplicationUser
import com.portafolio.repositories.RelUserWalletRepository
import com.portafolio.repositories.ServiceRepository
import com.portafolio.repositories.WalletRepository
import com.portafolio.repositories.ApplicationUserRepository
import org.springframework.stereotype.Service
import java.time.temporal.ChronoUnit

@Service
class AdminReportService(
    private val repository: ServiceRepository,
    private val mapper: ServiceMapper,
    private val walletRepository: WalletRepository,
    private val applicationUserRepository: ApplicationUserRepository,
    private val relUserWalletRepository: RelUserWalletRepository
) {
    fun generate(type: String, request: ResumeWalletRequest, actor: ApplicationUser): Any {
        val wallet = walletRepository.findById(request.walletId).orElse(null)
        if (wallet == null || !wallet.active || wallet.company.companyId != actor.companyId ||
            !relUserWalletRepository.existsByWalletIdAndApplicationUserId(request.walletId, actor.applicationUserId)) {
            throw AdminApiException(404, "La cartera no existe o no está asociada a tu usuario")
        }
        val requestedUserId = request.applicationUserId ?: 0L
        if (requestedUserId != 0L) {
            val user = applicationUserRepository.findById(requestedUserId).orElse(null)
            if (user == null || user.companyId != actor.companyId) throw AdminApiException(404, "No se encontró el usuario solicitado")
        }
        val start = request.startsAt.truncatedTo(ChronoUnit.DAYS)
        val end = request.endsAt.withHour(23).withMinute(59).withSecond(59)
        val userId = requestedUserId

        return when (type.toLowerCase()) {
            "sales" -> mapper.mapReport(
                repository.reportService(request.walletId, start, end, userId),
                repository.findProductsSold(request.walletId, start, end, userId)
            )
            "payments" -> mapper.mapPaymentReport(
                repository.reportPayments(request.walletId, start, end, userId)
            )
            "overdue" -> mapper.mapExpiredServicesReport(
                repository.reportExpiredServices(request.walletId, start, end, userId)
            )
            else -> throw AdminApiException(400, "Tipo de informe no soportado")
        }
    }
}
