package com.portafolio.services

import com.portafolio.dtos.AdminCashControlDto
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service

@Service
class AdminCashControlService(private val jdbc: JdbcTemplate) {
    fun list(companyId: Int, status: String, administratorId: Long): List<AdminCashControlDto> {
        val normalizedStatus = status.toLowerCase()
        val activeFilter = when (normalizedStatus) {
            "active" -> " AND cc.active=TRUE"
            "closed" -> " AND cc.active=FALSE"
            "all" -> ""
            else -> throw AdminApiException(400, "Estado de caja no soportado")
        }

        return jdbc.query(SQL + activeFilter + " ORDER BY cc.active DESC, cc.starts_date DESC LIMIT 150", arrayOf(administratorId, companyId, administratorId)) { rs, _ ->
            val cash = rs.getBigDecimal("cash")
            val closureValue = rs.getBigDecimal("closure_value_received")
            AdminCashControlDto(
                cashControlId = rs.getLong("cash_control_id"),
                applicationUserId = rs.getLong("application_user_id"),
                username = rs.getString("username"),
                fullName = rs.getString("full_name"),
                wallets = rs.getString("wallets"),
                startsDate = rs.getTimestamp("starts_date").toLocalDateTime(),
                endsDate = rs.getTimestamp("ends_date")?.toLocalDateTime(),
                active = rs.getBoolean("active"),
                cash = cash,
                revenues = rs.getBigDecimal("revenues"),
                expenses = rs.getBigDecimal("expenses"),
                commission = rs.getBigDecimal("commission"),
                downPayments = rs.getBigDecimal("down_payments"),
                totalLiquidated = rs.getBigDecimal("total_liquidated"),
                servicesCount = rs.getInt("services_count"),
                closureValueReceived = closureValue,
                closureDifference = if (closureValue == null) null else closureValue.subtract(cash)
            )
        }
    }

    companion object {
        private val SQL = """
            SELECT cc.cash_control_id, cc.application_user_id, u.username,
                   trim(concat(coalesce(u.name,''),' ',coalesce(u.last_name,''))) full_name,
                   coalesce((SELECT string_agg(w.name, ', ' ORDER BY w.name)
                               FROM rel_user_wallets ruw JOIN wallets w ON w.wallet_id=ruw.wallet_id
                               JOIN rel_user_wallets admin_wallet ON admin_wallet.wallet_id=ruw.wallet_id
                              WHERE ruw.application_user_id=cc.application_user_id AND admin_wallet.application_user_id=?
                                AND w.active=TRUE),'') wallets,
                   cc.starts_date, cc.ends_date, cc.active,
                   coalesce(cc.cash,0) cash, coalesce(cc.revenues,0) revenues,
                   coalesce(cc.expenses,0) expenses, coalesce(cc.commission,0) commission,
                   coalesce(cc.down_payments,0) down_payments,
                   coalesce(cc.partial_liquidations_total,0)+coalesce(cc.final_liquidations_total,0) total_liquidated,
                   coalesce(cc.services_count,0) services_count, cc.closure_value_received
              FROM cash_control cc JOIN application_users u ON u.application_user_id=cc.application_user_id
             WHERE u.company_id=?
               AND EXISTS (SELECT 1 FROM rel_user_wallets admin_scope
                            JOIN rel_user_wallets operator_scope ON operator_scope.wallet_id=admin_scope.wallet_id
                            JOIN wallets scoped_wallet ON scoped_wallet.wallet_id=admin_scope.wallet_id AND scoped_wallet.active=TRUE
                           WHERE admin_scope.application_user_id=? AND operator_scope.application_user_id=cc.application_user_id)
        """.trimIndent()
    }
}
