package com.portafolio.dtos

import com.fasterxml.jackson.annotation.JsonProperty
import java.math.BigDecimal
import java.time.LocalDateTime

data class CustomerAccountHistoryResponse(
    @JsonProperty("identification_number") val identificationNumber: String,
    val customers: List<CustomerAccountHistoryCustomer>,
    val sales: List<CustomerAccountHistorySale>
)

data class CustomerAccountHistoryCustomer(
    @JsonProperty("customer_id") val customerId: Long,
    @JsonProperty("wallet_id") val walletId: Int,
    @JsonProperty("wallet_name") val walletName: String,
    @JsonProperty("full_name") val fullName: String,
    val cellphone: String?,
    val address: String?,
    val active: Boolean
)

data class CustomerAccountHistorySale(
    @JsonProperty("service_id") val serviceId: Long,
    @JsonProperty("customer_id") val customerId: Long,
    @JsonProperty("wallet_id") val walletId: Int,
    @JsonProperty("wallet_name") val walletName: String,
    @JsonProperty("customer_name") val customerName: String,
    @JsonProperty("created_at") val createdAt: LocalDateTime,
    val status: String,
    @JsonProperty("raw_state") val rawState: String,
    @JsonProperty("total_value") val totalValue: BigDecimal,
    val debt: BigDecimal,
    @JsonProperty("down_payment") val downPayment: BigDecimal,
    @JsonProperty("active_payments") val activePayments: BigDecimal,
    @JsonProperty("canceled_payments") val canceledPayments: BigDecimal,
    @JsonProperty("fee_value") val feeValue: BigDecimal,
    @JsonProperty("quantity_of_fees") val quantityOfFees: Int,
    val products: String?,
    val observations: String?,
    @JsonProperty("deleted_at") val deletedAt: LocalDateTime?,
    @JsonProperty("deleted_by") val deletedBy: String?
)
