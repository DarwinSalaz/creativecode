package com.portafolio.dtos

import com.fasterxml.jackson.annotation.JsonProperty
import java.math.BigDecimal

data class AdminLoginRequest(
    val username: String = "",
    val password: String = ""
)

data class AdminActorDto(
    val username: String,
    val name: String,
    @JsonProperty("last_name") val lastName: String?
)

data class AdminLoginResponse(
    val token: String,
    val actor: AdminActorDto
)

data class AdminDashboardPeriodDto(
    val months: Int,
    val from: String,
    val to: String
)

data class AdminDashboardSummaryDto(
    @JsonProperty("total_sales") val totalSales: BigDecimal,
    @JsonProperty("sales_count") val salesCount: Long,
    @JsonProperty("total_collected") val totalCollected: BigDecimal,
    @JsonProperty("payments_count") val paymentsCount: Long,
    @JsonProperty("active_debt") val activeDebt: BigDecimal,
    @JsonProperty("active_customers") val activeCustomers: Long,
    @JsonProperty("overdue_accounts") val overdueAccounts: Long
)

data class AdminMonthlyMetricDto(
    val month: String,
    val sales: BigDecimal,
    @JsonProperty("sales_count") val salesCount: Long,
    val collections: BigDecimal,
    @JsonProperty("payments_count") val paymentsCount: Long
)

data class AdminWalletMetricDto(
    @JsonProperty("wallet_id") val walletId: Int,
    val name: String,
    val customers: Long,
    val sales: Long,
    @JsonProperty("sales_value") val salesValue: BigDecimal,
    val collections: BigDecimal,
    @JsonProperty("active_debt") val activeDebt: BigDecimal,
    @JsonProperty("overdue_accounts") val overdueAccounts: Long
)

data class AdminCashOverviewDto(
    @JsonProperty("active_cash_controls") val activeCashControls: Long,
    val cash: BigDecimal,
    val revenues: BigDecimal,
    val commissions: BigDecimal,
    @JsonProperty("down_payments") val downPayments: BigDecimal,
    val expenses: BigDecimal
)

data class AdminDashboardResponse(
    @JsonProperty("generated_at") val generatedAt: String,
    val period: AdminDashboardPeriodDto,
    val summary: AdminDashboardSummaryDto,
    val monthly: List<AdminMonthlyMetricDto>,
    val wallets: List<AdminWalletMetricDto>,
    val cash: AdminCashOverviewDto
)

data class AdminWalletCustomerDto(
    @JsonProperty("customer_id") val customerId: Long,
    val name: String,
    @JsonProperty("identification_number") val identificationNumber: String?,
    val accounts: Long,
    val debt: BigDecimal,
    @JsonProperty("overdue_accounts") val overdueAccounts: Long
)

data class AdminWalletRecentSaleDto(
    @JsonProperty("service_id") val serviceId: Long,
    @JsonProperty("created_at") val createdAt: String,
    val customer: String,
    @JsonProperty("total_value") val totalValue: BigDecimal,
    val debt: BigDecimal
)

data class AdminWalletOverviewResponse(
    val dashboard: AdminDashboardResponse,
    val customers: List<AdminWalletCustomerDto>,
    @JsonProperty("recent_sales") val recentSales: List<AdminWalletRecentSaleDto>
)

data class AdminUserOptionDto(
    @JsonProperty("application_user_id") val applicationUserId: Long,
    val username: String,
    val name: String,
    @JsonProperty("last_name") val lastName: String?,
    @JsonProperty("user_profile_id") val userProfileId: Int,
    val active: Boolean
)
