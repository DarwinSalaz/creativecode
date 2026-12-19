package com.portafolio.repositories

import com.portafolio.entities.Service
import com.portafolio.models.*
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.time.LocalDateTime

@Repository
interface ServiceRepository: JpaRepository<Service, Long> {

    @Query("SELECT s FROM Service s WHERE s.customerId = ?1 and s.state in ('created', 'paying', 'fully_paid') and s.deletedAt IS NULL")
    fun findAllServicesByUser(customerId : Long) : List<Service>?

    @Query("SELECT s FROM Service s WHERE s.customerId in ?1 AND s.walletId in ?2 and s.state in ('created', 'paying', 'fully_paid') and s.deletedAt IS NULL")
    fun findAllServicesByCustomersAndWallets(customerIds: List<Long>, walletIds: List<Int>): List<Service>?

    @Query("SELECT COUNT(s) FROM Service s WHERE s.customerId = ?1 AND s.serviceId <> ?2")
    fun countOtherServicesByCustomer(customerId: Long, serviceId: Long): Long

    @Modifying
    @Query("UPDATE Service s SET s.walletId = ?2, s.customerId = ?3 WHERE s.serviceId = ?1")
    fun transferToWallet(serviceId: Long, walletId: Int, customerId: Long): Int

    @Modifying
    @Query("UPDATE Service s SET s.debt = s.debt - ?1, s.nextPaymentDate = ?2 where s.serviceId = ?3")
    fun updateDebtService(value : BigDecimal, nextPaymentDate: LocalDateTime?, serviceId: Long)

    @Query("SELECT new com.portafolio.models.ServiceSchedule(c.customerId, c.name, c.lastName, c.icon, s.feeValue, s.nextPaymentDate, s.hasExpiredPayment) FROM Service s INNER JOIN Customer c ON (s.customerId = c.customerId) WHERE c.walletId in ?1 and s.state in ('created', 'paying') and s.deletedAt IS NULL")
    fun findServicesSchedule(walletIds: List<Int>) : List<ServiceSchedule>?

    @Query("SELECT new com.portafolio.models.ServiceSchedule(c.customerId, c.name, c.lastName, c.icon, s.feeValue, s.nextPaymentDate, s.hasExpiredPayment) FROM Service s INNER JOIN Customer c ON (s.customerId = c.customerId) WHERE s.state in ('created', 'paying') and s.deletedAt IS NULL")
    fun findServicesSchedule() : List<ServiceSchedule>?

    @Modifying
    @Query("UPDATE Service s SET s.nextPaymentDate = ?1 where s.serviceId = ?2")
    fun updateNextPaymentDateService(nextPaymentDate: LocalDateTime?, serviceId: Long)

    @Query(nativeQuery = true, value =
    "SELECT s.service_id AS id, \n" +
            "       c.name || ' ' || c.last_name AS client, \n" +
            "       STRING_AGG(p.name || ' x' || sp.quantity, ' \n ') AS products,\n" +
            "       s.service_value AS product_values,\n" +
            "       s.discount AS discount,\n" +
            "       s.total_value AS service_value,\n" +
            "       s.debt AS debt,\n" +
            "       s.quantity_of_fees AS quantity_of_fees,\n" +
            "       s.pending_fees AS pending_fees,\n" +
            "       w.name AS wallet,\n" +
            "       u.username AS username,\n" +
            "       s.created_at AS created_at\n" +
            "  FROM services s\n" +
            "       INNER JOIN service_products sp USING (service_id)\n" +
            "       INNER JOIN customers c USING (customer_id)\n" +
            "       INNER JOIN products p USING (product_id)\n" +
            "       INNER JOIN wallets w ON (s.wallet_id = w.wallet_id)\n" +
            "       INNER JOIN application_users u USING (application_user_id)\n" +
            " WHERE s.created_at BETWEEN ?2 AND ?3\n" +
            "   AND s.state NOT IN ('canceled', 'deleted')\n" +
            "   AND s.wallet_id = ?1\n" +
            "   AND (?4 = 0 OR s.application_user_id = ?4)\n" +
            " GROUP BY s.service_id, client, s.service_value, s.discount, s.total_value, s.debt, s.quantity_of_fees, s.pending_fees, w.name, u.username, s.created_at\n" +
            " ORDER BY s.created_at ASC")
    fun reportService(walletId: Int, startsAt: LocalDateTime, endsAt: LocalDateTime, applicationUserId: Long): List<ServiceReportInt>


    @Query(nativeQuery = true, value =
    "select \n" +
            "p.payment_id as id, \n" +
            "c.name || ' ' || c.last_name as client,\n" +
            "s.service_id as service_id,\n" +
            "p.value as value,\n" +
            "s.debt \n" +
            "  + COALESCE((SELECT SUM(future_payment.value + COALESCE((\n" +
            "                                      SELECT SUM(future_down_payment.value)\n" +
            "                                        FROM service_down_payment_payments future_down_payment\n" +
            "                                       WHERE future_down_payment.payment_id = future_payment.payment_id\n" +
            "                                  ), 0)) \n" +
            "                FROM payments future_payment \n" +
            "               WHERE future_payment.service_id = s.service_id \n" +
            "                 AND future_payment.created_at > ?3 \n" +
            "                 AND future_payment.status != 'canceled'), 0) \n" +
            "  - COALESCE((SELECT SUM(later_canceled_payment.value + COALESCE((\n" +
            "                                      SELECT SUM(canceled_down_payment.value)\n" +
            "                                        FROM service_down_payment_payments canceled_down_payment\n" +
            "                                       WHERE canceled_down_payment.payment_id = later_canceled_payment.payment_id\n" +
            "                                  ), 0)) \n" +
            "                FROM payments later_canceled_payment \n" +
            "               WHERE later_canceled_payment.service_id = s.service_id \n" +
            "                 AND later_canceled_payment.created_at <= ?3 \n" +
            "                 AND later_canceled_payment.status = 'canceled' \n" +
            "                 AND later_canceled_payment.canceled_at > ?3), 0) as debt,\n" +
            "STRING_AGG(DISTINCT pr.name || ' x' || sp.quantity, ' \n ') as products,\n" +
            "s.created_at as service_created_at,\n" +
            "w.name as wallet,\n" +
            "u.username as username,\n" +
            "p.created_at\n" +
            "from payments p \n" +
            "inner join services s using (service_id)\n" +
            "inner join customers c using (customer_id)\n" +
            "left join service_products sp on s.service_id = sp.service_id\n" +
            "left join products pr on sp.product_id = pr.product_id\n" +
            "inner join wallets w on (s.wallet_id = w.wallet_id)\n" +
            "inner join application_users u on (p.application_user_id = u.application_user_id)\n" +
            "where s.wallet_id = ?1 and (p.status != 'canceled' or p.canceled_at > ?3) and s.state NOT IN ('canceled', 'deleted') and\n" +
            "p.created_at between ?2 and ?3 and (?4 = 0 OR p.application_user_id = ?4)\n" +
            "group by p.payment_id, c.name, c.last_name, s.service_id, p.value, s.debt, s.created_at, w.name, u.username, p.created_at")
    fun reportPayments(walletId: Int, startsAt: LocalDateTime, endsAt: LocalDateTime, applicationUserId: Long) : List<PaymentReportInterface>


    @Query(nativeQuery = true, value =
    "select \n" +
            "    c.name || ' ' || c.last_name as client,\n" +
            "    c.cellphone, \n" +
            "    c.address,\n" +
            "    s.total_value, \n" +
            "    s.debt, \n" +
            "    s.pending_fees, \n" +
            "    s.next_payment_date,\n" +
            "    s.created_at,\n" +
            "    (\n" +
            "        select max(p.created_at) \n" +
            "        from payments p \n" +
            "        where p.service_id = s.service_id\n" +
            "    ) as last_payment_date,\n" +
            "    CASE \n" +
            "        WHEN s.next_payment_date < CURRENT_DATE AND s.days_per_fee > 0 THEN \n" +
            "            LEAST(\n" +
            "                s.pending_fees,\n" +
            "                GREATEST(\n" +
            "                    FLOOR(EXTRACT(DAY FROM CURRENT_DATE - s.next_payment_date) / s.days_per_fee),\n" +
            "                    0\n" +
            "                )\n" +
            "            )\n" +
            "        ELSE 0\n" +
            "    END as expired_fees\n" +
            "from services s \n" +
            "inner join customers c on s.customer_id = c.customer_id\n" +
            "where \n" +
            "    s.wallet_id = ?1 \n" +
            "    and s.state NOT IN ('fully_paid', 'canceled', 'deleted') \n" +
            "    and s.next_payment_date < CURRENT_DATE\n" +
            "    and s.created_at between ?2 and ?3\n" +
            "    and (?4 = 0 OR s.application_user_id = ?4)\n")
    fun reportExpiredServices(walletId: Int, startsAt: LocalDateTime, endsAt: LocalDateTime, applicationUserId: Long) : List<ExpiredServiceReportInterface>

    @Query(nativeQuery = true, value =
    "select \n" +
            "    c.name || ' ' || c.last_name as client,\n" +
            "    c.cellphone, \n" +
            "    c.address,\n" +
            "    s.total_value, \n" +
            "    s.debt, \n" +
            "    s.pending_fees, \n" +
            "    s.next_payment_date,\n" +
            "    s.created_at,\n" +
            "    (\n" +
            "        select max(p.created_at) \n" +
            "        from payments p \n" +
            "        where p.service_id = s.service_id\n" +
            "    ) as last_payment_date,\n" +
            "    CASE \n" +
            "        WHEN s.next_payment_date < CURRENT_DATE AND s.days_per_fee > 0 THEN \n" +
            "            LEAST(\n" +
            "                s.pending_fees,\n" +
                "                GREATEST(\n" +
                "                    FLOOR(EXTRACT(DAY FROM CURRENT_DATE - s.next_payment_date) / s.days_per_fee),\n" +
                "                    0\n" +
                "                )\n" +
            "            )\n" +
            "        ELSE 0\n" +
            "    END as expired_fees\n" +
            "from services s \n" +
            "inner join customers c on s.customer_id = c.customer_id\n" +
            "where \n" +
            "    s.wallet_id = ?1 \n" +
            "    and s.state NOT IN ('fully_paid', 'canceled', 'deleted') and marked_for_withdrawal = true \n" +
            "    and s.next_payment_date < CURRENT_DATE\n" +
            "    and s.created_at between ?2 and ?3\n" +
            "    and (?4 = 0 OR s.application_user_id = ?4)\n")
    fun reportMarkedForWithdrawalServices(walletId: Int, startsAt: LocalDateTime, endsAt: LocalDateTime, applicationUserId: Long) : List<ExpiredServiceReportInterface>

    @Query(nativeQuery = true, value =
    "select \n" +
            "    c.name || ' ' || c.last_name as client,\n" +
            "    c.cellphone, \n" +
            "    c.address,\n" +
            "    s.total_value, \n" +
            "    s.debt, \n" +
            "    s.pending_fees, \n" +
            "    s.next_payment_date,\n" +
            "    s.created_at,\n" +
            "    (\n" +
            "        select max(p.created_at) \n" +
            "        from payments p \n" +
            "        where p.service_id = s.service_id\n" +
            "    ) as last_payment_date,\n" +
            "    CASE \n" +
            "        WHEN s.next_payment_date < CURRENT_DATE AND s.days_per_fee > 0 THEN \n" +
            "            LEAST(\n" +
            "                s.pending_fees,\n" +
            "                GREATEST(\n" +
            "                    FLOOR(EXTRACT(DAY FROM CURRENT_DATE - s.next_payment_date) / s.days_per_fee),\n" +
            "                    0\n" +
            "                )\n" +
            "            )\n" +
            "        ELSE 0\n" +
            "    END as expired_fees\n" +
            "from services s \n" +
            "inner join customers c on s.customer_id = c.customer_id\n" +
            "where \n" +
            "    s.wallet_id = ?1 \n" +
            "    and s.state = 'canceled' \n" +
            "    and s.next_payment_date < CURRENT_DATE\n" +
            "    and s.created_at between ?2 and ?3\n" +
            "    and (?4 = 0 OR s.application_user_id = ?4)\n")
    fun reportCanceledServices(walletId: Int, startsAt: LocalDateTime, endsAt: LocalDateTime, applicationUserId: Long) : List<ExpiredServiceReportInterface>

    @Query(
        """
        SELECT CASE WHEN COUNT(s) > 0 THEN TRUE ELSE FALSE END
        FROM Service s
        WHERE s.customerId = :customerId
          AND s.state NOT IN ('canceled', 'finished', 'deleted')
          AND s.deletedAt IS NULL
          AND s.nextPaymentDate < CURRENT_TIMESTAMP
        """
    )
    fun hasOverdueServices(customerId: Long): Boolean

    @Query(
        """
    SELECT p.product_id AS productId,
           p.name AS productName, 
           SUM(sp.quantity) AS totalQuantity,
           SUM(sp.value * sp.quantity) AS totalValue,
           w.name AS walletName
    FROM services s
    JOIN service_products sp ON s.service_id = sp.service_id
    JOIN products p ON p.product_id = sp.product_id
    JOIN wallets w ON s.wallet_id = w.wallet_id
    WHERE s.created_at BETWEEN :start AND :end
      AND s.state NOT IN ('canceled', 'deleted')
      AND s.wallet_id = :walletId
      AND (:applicationUserId = 0 OR s.application_user_id = :applicationUserId)
    GROUP BY p.product_id, p.name, w.name
    ORDER BY totalQuantity DESC
    """,
        nativeQuery = true
    )
    fun findProductsSold(walletId: Int, start: LocalDateTime, end: LocalDateTime, applicationUserId: Long): List<ProductSoldReportInt>

}
