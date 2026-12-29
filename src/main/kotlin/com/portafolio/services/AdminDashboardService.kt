package com.portafolio.services

import com.portafolio.dtos.*
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

@Service
class AdminDashboardService(private val jdbc: JdbcTemplate) {
    private val zone = ZoneId.of("America/Bogota")

    fun dashboard(requestedMonths: Int, walletId: Int?, companyId: Int, applicationUserId: Long): AdminDashboardResponse {
        if (walletId != null) assertWalletAccess(walletId, companyId, applicationUserId)
        val months = requestedMonths.coerceIn(3, 24)
        val currentMonth = YearMonth.now(zone)
        val firstMonth = currentMonth.minusMonths((months - 1).toLong())
        val from = firstMonth.atDay(1).atStartOfDay()
        val until = currentMonth.plusMonths(1).atDay(1).atStartOfDay()
        val walletFilter = (if (walletId == null) "" else " AND wallet_id = ?") +
            " AND wallet_id IN (SELECT wallet_id FROM rel_user_wallets WHERE application_user_id = ?)" +
            " AND wallet_id IN (SELECT wallet_id FROM wallets WHERE company_id = ? AND active=TRUE)"
        val walletArgs = (if (walletId == null) emptyList() else listOf<Any>(walletId)) +
            listOf<Any>(applicationUserId, companyId)

        val sales = aggregate(
            """SELECT COALESCE(SUM(total_value),0) total, COUNT(*) quantity
                 FROM services
                WHERE created_at >= ? AND created_at < ? AND deleted_at IS NULL$walletFilter""",
            (listOf<Any>(Timestamp.valueOf(from), Timestamp.valueOf(until)) + walletArgs).toTypedArray()
        )
        val collections = aggregate(
            """SELECT COALESCE(SUM(p.value),0) total, COUNT(*) quantity
                 FROM payments p JOIN services s ON s.service_id=p.service_id
                WHERE p.created_at >= ? AND p.created_at < ? AND p.status='created'
                  AND s.deleted_at IS NULL${if (walletId == null) "" else " AND s.wallet_id = ?"}
                  AND s.wallet_id IN (SELECT wallet_id FROM rel_user_wallets WHERE application_user_id = ?)
                  AND s.wallet_id IN (SELECT wallet_id FROM wallets WHERE company_id = ? AND active=TRUE)""",
            (listOf<Any>(Timestamp.valueOf(from), Timestamp.valueOf(until)) + walletArgs).toTypedArray()
        )
        val downPayments = scalar(
            """SELECT COALESCE(SUM(down_payment),0) FROM services
                WHERE created_at >= ? AND created_at < ? AND deleted_at IS NULL$walletFilter""",
            (listOf<Any>(Timestamp.valueOf(from), Timestamp.valueOf(until)) + walletArgs).toTypedArray()
        )
        val current = jdbc.queryForMap(
            """SELECT COALESCE(SUM(debt),0) active_debt,
                      COUNT(DISTINCT customer_id) active_customers,
                      COUNT(*) FILTER (WHERE has_expired_payment=TRUE) overdue_accounts
                 FROM services
                WHERE deleted_at IS NULL AND state <> 'canceled'$walletFilter""",
            *walletArgs.toTypedArray()
        )

        return AdminDashboardResponse(
            generatedAt = LocalDateTime.now(zone).toString(),
            period = AdminDashboardPeriodDto(months, from.toLocalDate().toString(), until.minusDays(1).toLocalDate().toString()),
            summary = AdminDashboardSummaryDto(
                totalSales = decimal(sales["total"]),
                salesCount = long(sales["quantity"]),
                totalCollected = decimal(collections["total"]).add(downPayments),
                paymentsCount = long(collections["quantity"]),
                activeDebt = decimal(current["active_debt"]),
                activeCustomers = long(current["active_customers"]),
                overdueAccounts = long(current["overdue_accounts"])
            ),
            monthly = monthly(firstMonth, currentMonth, from, until, walletId, companyId, applicationUserId),
            wallets = walletMetrics(from, until, walletId, companyId, applicationUserId),
            cash = cashOverview(walletId, applicationUserId)
        )
    }

    fun walletOverview(requestedMonths: Int, walletId: Int, companyId: Int, applicationUserId: Long): AdminWalletOverviewResponse {
        assertWalletAccess(walletId, companyId, applicationUserId)
        val overview = dashboard(requestedMonths, walletId, companyId, applicationUserId)
        val customers = jdbc.queryForList(
            """SELECT c.customer_id, c.name, c.last_name, c.identification_number,
                      COUNT(s.service_id) accounts, COALESCE(SUM(s.debt),0) debt,
                      COUNT(s.service_id) FILTER (WHERE s.has_expired_payment=TRUE) overdue_accounts
                 FROM customers c JOIN services s ON s.customer_id=c.customer_id
                WHERE c.wallet_id=? AND c.active=TRUE AND s.deleted_at IS NULL AND s.state<>'canceled'
                GROUP BY c.customer_id,c.name,c.last_name,c.identification_number
                ORDER BY debt DESC,c.name LIMIT 12""", walletId
        ).map { row -> AdminWalletCustomerDto(
            customerId = long(row["customer_id"]),
            name = listOfNotNull(row["name"]?.toString(), row["last_name"]?.toString()).joinToString(" "),
            identificationNumber = row["identification_number"]?.toString(),
            accounts = long(row["accounts"]), debt = decimal(row["debt"]), overdueAccounts = long(row["overdue_accounts"])
        ) }
        val recentSales = jdbc.queryForList(
            """SELECT s.service_id, s.created_at, s.total_value, s.debt, c.name, c.last_name
                 FROM services s JOIN customers c ON c.customer_id=s.customer_id
                WHERE s.wallet_id=? AND s.deleted_at IS NULL
                ORDER BY s.created_at DESC LIMIT 10""", walletId
        ).map { row -> AdminWalletRecentSaleDto(
            serviceId = long(row["service_id"]), createdAt = row["created_at"]?.toString().orEmpty(),
            customer = listOfNotNull(row["name"]?.toString(), row["last_name"]?.toString()).joinToString(" "),
            totalValue = decimal(row["total_value"]), debt = decimal(row["debt"])
        ) }
        return AdminWalletOverviewResponse(overview, customers, recentSales)
    }

    private fun assertWalletAccess(walletId: Int, companyId: Int, applicationUserId: Long) {
        val count = jdbc.queryForObject(
            """SELECT COUNT(*) FROM wallets w
                WHERE w.wallet_id=? AND w.company_id=? AND w.active=TRUE
                  AND EXISTS (SELECT 1 FROM rel_user_wallets ruw
                               WHERE ruw.wallet_id=w.wallet_id AND ruw.application_user_id=?)""",
            Int::class.java, walletId, companyId, applicationUserId
        ) ?: 0
        if (count == 0) throw AdminApiException(404, "La cartera no existe o no está asociada a tu usuario")
    }

    private fun monthly(first: YearMonth, last: YearMonth, from: LocalDateTime, until: LocalDateTime, walletId: Int?, companyId: Int, applicationUserId: Long): List<AdminMonthlyMetricDto> {
        val filter = (if (walletId == null) "" else " AND wallet_id = ?") +
            " AND wallet_id IN (SELECT wallet_id FROM rel_user_wallets WHERE application_user_id = ?)" +
            " AND wallet_id IN (SELECT wallet_id FROM wallets WHERE company_id = ? AND active=TRUE)"
        val scopeArgs = (if (walletId == null) emptyList() else listOf<Any>(walletId)) +
            listOf<Any>(applicationUserId, companyId)
        val args = (listOf<Any>(Timestamp.valueOf(from), Timestamp.valueOf(until)) + scopeArgs).toTypedArray()
        val sales = jdbc.queryForList(
            """SELECT TO_CHAR(DATE_TRUNC('month',created_at),'YYYY-MM') AS month_key,
                      COALESCE(SUM(total_value),0) total, COUNT(*) quantity
                 FROM services WHERE created_at >= ? AND created_at < ? AND deleted_at IS NULL$filter
                GROUP BY DATE_TRUNC('month',created_at)""", *args
        ).associateBy { it["month_key"].toString() }
        val paymentFilter = (if (walletId == null) "" else " AND s.wallet_id = ?") +
            " AND s.wallet_id IN (SELECT wallet_id FROM rel_user_wallets WHERE application_user_id = ?)" +
            " AND s.wallet_id IN (SELECT wallet_id FROM wallets WHERE company_id = ? AND active=TRUE)"
        val payments = jdbc.queryForList(
            """SELECT TO_CHAR(DATE_TRUNC('month',p.created_at),'YYYY-MM') AS month_key,
                      COALESCE(SUM(p.value),0) total, COUNT(*) quantity
                 FROM payments p JOIN services s ON s.service_id=p.service_id
                WHERE p.created_at >= ? AND p.created_at < ? AND p.status='created'
                  AND s.deleted_at IS NULL$paymentFilter
                GROUP BY DATE_TRUNC('month',p.created_at)""", *(listOf<Any>(Timestamp.valueOf(from), Timestamp.valueOf(until)) + scopeArgs).toTypedArray()
        ).associateBy { it["month_key"].toString() }
        val down = jdbc.queryForList(
            """SELECT TO_CHAR(DATE_TRUNC('month',created_at),'YYYY-MM') AS month_key,
                      COALESCE(SUM(down_payment),0) total
                 FROM services WHERE created_at >= ? AND created_at < ? AND deleted_at IS NULL$filter
                GROUP BY DATE_TRUNC('month',created_at)""", *args
        ).associateBy { it["month_key"].toString() }

        val result = mutableListOf<AdminMonthlyMetricDto>()
        var month = first
        while (!month.isAfter(last)) {
            val key = month.toString()
            result.add(AdminMonthlyMetricDto(
                month = key,
                sales = decimal(sales[key]?.get("total")),
                salesCount = long(sales[key]?.get("quantity")),
                collections = decimal(payments[key]?.get("total")).add(decimal(down[key]?.get("total"))),
                paymentsCount = long(payments[key]?.get("quantity"))
            ))
            month = month.plusMonths(1)
        }
        return result
    }

    private fun walletMetrics(from: LocalDateTime, until: LocalDateTime, walletId: Int?, companyId: Int, applicationUserId: Long): List<AdminWalletMetricDto> {
        val filter = (if (walletId == null) "" else " AND w.wallet_id = ?") +
            " AND w.wallet_id IN (SELECT wallet_id FROM rel_user_wallets WHERE application_user_id = ?) AND w.company_id = ? AND w.active=TRUE"
        val args = mutableListOf<Any>(
            Timestamp.valueOf(from), Timestamp.valueOf(until),
            Timestamp.valueOf(from), Timestamp.valueOf(until),
            Timestamp.valueOf(from), Timestamp.valueOf(until),
            Timestamp.valueOf(from), Timestamp.valueOf(until)
        )
        if (walletId != null) args.add(walletId)
        args.add(applicationUserId)
        args.add(companyId)
        return jdbc.queryForList(
            """SELECT w.wallet_id,w.name,
                      COALESCE((SELECT COUNT(*) FROM customers c WHERE c.wallet_id=w.wallet_id AND c.active=TRUE),0) customers,
                      COALESCE((SELECT COUNT(*) FROM services ss WHERE ss.wallet_id=w.wallet_id AND ss.deleted_at IS NULL
                                AND ss.created_at>=? AND ss.created_at<?),0) sales,
                      COALESCE((SELECT SUM(ss.total_value) FROM services ss WHERE ss.wallet_id=w.wallet_id AND ss.deleted_at IS NULL
                                AND ss.created_at>=? AND ss.created_at<?),0) sales_value,
                      COALESCE((SELECT SUM(p.value) FROM payments p JOIN services ps ON ps.service_id=p.service_id
                                WHERE ps.wallet_id=w.wallet_id AND p.status='created' AND p.created_at>=? AND p.created_at<?),0)
                        + COALESCE((SELECT SUM(ds.down_payment) FROM services ds WHERE ds.wallet_id=w.wallet_id
                                    AND ds.deleted_at IS NULL AND ds.created_at>=? AND ds.created_at<?),0) collections,
                      COALESCE((SELECT SUM(ds.debt) FROM services ds WHERE ds.wallet_id=w.wallet_id
                                AND ds.deleted_at IS NULL AND ds.state<>'canceled'),0) active_debt,
                      COALESCE((SELECT COUNT(*) FROM services os WHERE os.wallet_id=w.wallet_id
                                AND os.deleted_at IS NULL AND os.state<>'canceled' AND os.has_expired_payment=TRUE),0) overdue_accounts
                 FROM wallets w
                WHERE w.active=TRUE$filter
                ORDER BY active_debt DESC,w.name""",
            *args.toTypedArray()
        ).map { row ->
            AdminWalletMetricDto(
                walletId = (row["wallet_id"] as Number).toInt(), name = row["name"].toString(),
                customers = long(row["customers"]), sales = long(row["sales"]),
                salesValue = decimal(row["sales_value"]), collections = decimal(row["collections"]),
                activeDebt = decimal(row["active_debt"]), overdueAccounts = long(row["overdue_accounts"])
            )
        }
    }

    private fun cashOverview(walletId: Int?, applicationUserId: Long): AdminCashOverviewDto {
        val walletFilter = if (walletId == null) "cm.wallet_id IN (SELECT ruw.wallet_id FROM rel_user_wallets ruw JOIN wallets w ON w.wallet_id=ruw.wallet_id WHERE ruw.application_user_id=? AND w.active=TRUE)" else "cm.wallet_id=? AND cm.wallet_id IN (SELECT ruw.wallet_id FROM rel_user_wallets ruw JOIN wallets w ON w.wallet_id=ruw.wallet_id WHERE ruw.application_user_id=? AND w.active=TRUE)"
        val args = if (walletId == null) arrayOf<Any>(applicationUserId) else arrayOf<Any>(walletId, applicationUserId)
        val row = jdbc.queryForMap(
                """SELECT COUNT(DISTINCT cc.cash_control_id) controls,
                          COALESCE(SUM(CASE WHEN cm.movement_type='IN' THEN cm.value ELSE -cm.value END),0) cash,
                          COALESCE(SUM(CASE WHEN cm.movement_type='IN' THEN cm.value+COALESCE(cm.commission,0)+COALESCE(cm.down_payments,0)
                                            WHEN cm.cash_movement_type IN ('cancel_payment','delete_service')
                                            THEN -(cm.value+COALESCE(cm.commission,0)+COALESCE(cm.down_payments,0)) ELSE 0 END),0) revenues,
                          COALESCE(SUM(CASE WHEN cm.movement_type='IN' THEN COALESCE(cm.commission,0)
                                            WHEN cm.cash_movement_type IN ('cancel_payment','delete_service') THEN -COALESCE(cm.commission,0) ELSE 0 END),0) commissions,
                          COALESCE(SUM(CASE WHEN cm.movement_type='IN' THEN COALESCE(cm.down_payments,0)
                                            WHEN cm.cash_movement_type IN ('cancel_payment','delete_service') THEN -COALESCE(cm.down_payments,0) ELSE 0 END),0) down_payments,
                          COALESCE(SUM(CASE WHEN cm.movement_type='OUT' AND cm.cash_movement_type NOT IN
                                            ('cancel_payment','delete_service','partial_liquidation','final_liquidation') THEN cm.value ELSE 0 END),0) expenses
                     FROM cash_control cc JOIN cash_movements cm ON cm.cash_control_id=cc.cash_control_id
                    WHERE cc.active=TRUE AND $walletFilter""", *args
            )
        return AdminCashOverviewDto(long(row["controls"]), decimal(row["cash"]), decimal(row["revenues"]), decimal(row["commissions"]), decimal(row["down_payments"]), decimal(row["expenses"]))
    }

    private fun aggregate(sql: String, args: Array<Any>) = jdbc.queryForMap(sql, *args)
    private fun scalar(sql: String, args: Array<Any>) = jdbc.queryForObject(sql, BigDecimal::class.java, *args) ?: BigDecimal.ZERO
    private fun decimal(value: Any?) = when (value) { is BigDecimal -> value; is Number -> BigDecimal(value.toString()); else -> BigDecimal.ZERO }
    private fun long(value: Any?) = (value as? Number)?.toLong() ?: 0L
}
