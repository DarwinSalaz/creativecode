package com.portafolio.services

import com.portafolio.dtos.ResumeWalletRequest
import com.portafolio.mappers.ServiceMapper
import com.portafolio.repositories.ServiceRepository
import org.springframework.stereotype.Service
import java.time.temporal.ChronoUnit

@Service
class AdminReportService(
    private val repository: ServiceRepository,
    private val mapper: ServiceMapper
) {
    fun generate(type: String, request: ResumeWalletRequest): Any {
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
