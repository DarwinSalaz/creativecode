package com.portafolio.dtos

import com.fasterxml.jackson.annotation.JsonProperty
import java.math.BigDecimal
import java.time.LocalDateTime

data class AdminCashControlDto(
    @JsonProperty("cash_control_id") val cashControlId: Long,
    @JsonProperty("application_user_id") val applicationUserId: Long,
    val username: String,
    @JsonProperty("full_name") val fullName: String,
    val wallets: String,
    @JsonProperty("starts_date") val startsDate: LocalDateTime,
    @JsonProperty("ends_date") val endsDate: LocalDateTime?,
    val active: Boolean,
    val cash: BigDecimal,
    val revenues: BigDecimal,
    val expenses: BigDecimal,
    val commission: BigDecimal,
    @JsonProperty("down_payments") val downPayments: BigDecimal,
    @JsonProperty("total_liquidated") val totalLiquidated: BigDecimal,
    @JsonProperty("services_count") val servicesCount: Int,
    @JsonProperty("closure_value_received") val closureValueReceived: BigDecimal?,
    @JsonProperty("closure_difference") val closureDifference: BigDecimal?
)
