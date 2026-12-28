package com.portafolio.services

import com.portafolio.dtos.ResumeWalletRequest
import com.portafolio.mappers.ServiceMapper
import com.portafolio.repositories.ServiceRepository
import com.portafolio.repositories.WalletRepository
import org.springframework.stereotype.Service
import java.time.temporal.ChronoUnit

@Service
class AdminReportService(
    private val repository: ServiceRepository,
    private val mapper: ServiceMapper,
    private val walletRepository: WalletRepository
) {
    fun generate(type: String, request: ResumeWalletRequest, companyId: Int): Any {
        val wallet = walletRepository.findById(request.walletId).orElse(null)
        if (wallet == null || !wallet.active || wallet.company.companyId != companyId) {
            throw AdminApiException(404, "No se encontró la cartera solicitada")
        }
        val start = request.startsAt.truncatedTo(ChronoUnit.DAYS)
        val end = request.endsAt.withHour(23).withMinute(59).withSecond(59)
        val userId = request.applicationUserId ?: 0L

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
