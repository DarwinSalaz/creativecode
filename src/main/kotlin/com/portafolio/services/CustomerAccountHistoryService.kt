package com.portafolio.services

import com.portafolio.dtos.CustomerAccountHistoryCustomer
import com.portafolio.dtos.CustomerAccountHistoryResponse
import com.portafolio.dtos.CustomerAccountHistorySale
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service

@Service
class CustomerAccountHistoryService(private val jdbcTemplate: JdbcTemplate) {
    fun findByIdentificationNumber(identificationNumber: String, companyId: Int): CustomerAccountHistoryResponse {
        val document = identificationNumber.trim()
        require(document.isNotEmpty()) { "Debe ingresar el documento del cliente" }

        val customers = jdbcTemplate.query(CUSTOMERS_SQL, arrayOf(companyId, document)) { rs, _ ->
            CustomerAccountHistoryCustomer(
                customerId = rs.getLong("customer_id"),
                walletId = rs.getInt("wallet_id"),
                walletName = rs.getString("wallet_name"),
                fullName = rs.getString("full_name"),
                cellphone = rs.getString("cellphone"),
                address = rs.getString("address"),
                active = rs.getBoolean("active")
            )
        }

        val sales = jdbcTemplate.query(SALES_SQL, arrayOf(companyId, document)) { rs, _ ->
            CustomerAccountHistorySale(
                serviceId = rs.getLong("service_id"),
                customerId = rs.getLong("customer_id"),
                walletId = rs.getInt("wallet_id"),
                walletName = rs.getString("wallet_name"),
                customerName = rs.getString("customer_name"),
                createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                status = rs.getString("functional_status"),
                rawState = rs.getString("raw_state"),
                totalValue = rs.getBigDecimal("total_value"),
                debt = rs.getBigDecimal("debt"),
                downPayment = rs.getBigDecimal("down_payment"),
                activePayments = rs.getBigDecimal("active_payments"),
                canceledPayments = rs.getBigDecimal("canceled_payments"),
                feeValue = rs.getBigDecimal("fee_value"),
                quantityOfFees = rs.getInt("quantity_of_fees"),
                products = rs.getString("products"),
                observations = rs.getString("observations"),
                deletedAt = rs.getTimestamp("deleted_at")?.toLocalDateTime(),
                deletedBy = rs.getString("deleted_by")
            )
        }

        return CustomerAccountHistoryResponse(document, customers, sales)
    }

    companion object {
        private const val NORMALIZED_DOCUMENT =
            "regexp_replace(upper(trim(coalesce(c.identification_number, ''))), '[^0-9A-Z]', '', 'g') = " +
                "regexp_replace(upper(trim(?)), '[^0-9A-Z]', '', 'g')"

        private val CUSTOMERS_SQL = """
            SELECT c.customer_id, c.wallet_id, w.name AS wallet_name,
                   trim(concat(coalesce(c.name, ''), ' ', coalesce(c.last_name, ''))) AS full_name,
                   c.cellphone, c.address, c.active
              FROM customers c
              JOIN wallets w ON w.wallet_id = c.wallet_id
             WHERE c.company_id = ? AND $NORMALIZED_DOCUMENT
             ORDER BY w.name, c.customer_id
        """.trimIndent()

        private val SALES_SQL = """
            SELECT s.service_id, s.customer_id, s.wallet_id, w.name AS wallet_name,
                   trim(concat(coalesce(c.name, ''), ' ', coalesce(c.last_name, ''))) AS customer_name,
                   s.created_at,
                   CASE
                       WHEN s.deleted_at IS NOT NULL OR lower(coalesce(s.state, '')) = 'deleted' THEN 'DELETED'
                       WHEN lower(coalesce(s.state, '')) IN ('canceled', 'cancelled') THEN 'CANCELED'
                       WHEN lower(coalesce(s.state, '')) = 'fully_paid' OR coalesce(s.debt, 0) <= 0 THEN 'PAID'
                       ELSE 'ACTIVE'
                   END AS functional_status,
                   coalesce(s.state, '') AS raw_state,
                   coalesce(s.total_value, 0) AS total_value,
                   coalesce(s.debt, 0) AS debt,
                   coalesce(s.down_payment, 0) AS down_payment,
                   coalesce((SELECT sum(p.value) FROM payments p
                              WHERE p.service_id = s.service_id AND coalesce(p.status, '') <> 'canceled'), 0) AS active_payments,
                   coalesce((SELECT sum(p.value) FROM payments p
                              WHERE p.service_id = s.service_id AND p.status = 'canceled'), 0) AS canceled_payments,
                   coalesce(s.fee_value, 0) AS fee_value,
                   coalesce(s.quantity_of_fees, 0) AS quantity_of_fees,
                   (SELECT string_agg(concat(p.name, ' x', sp.quantity), ', ' ORDER BY p.name)
                      FROM service_products sp
                      JOIN products p ON p.product_id = sp.product_id
                     WHERE sp.service_id = s.service_id) AS products,
                   s.observations, s.deleted_at, s.deleted_by
              FROM customers c
              JOIN services s ON s.customer_id = c.customer_id
              JOIN wallets w ON w.wallet_id = s.wallet_id
             WHERE c.company_id = ? AND $NORMALIZED_DOCUMENT
             ORDER BY s.created_at DESC, s.service_id DESC
        """.trimIndent()
    }
}
