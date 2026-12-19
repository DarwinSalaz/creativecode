WITH valid_services AS (
    SELECT service.*
      FROM services service
     WHERE service.deleted_at IS NULL
       AND service.state NOT IN ('deleted', 'canceled')
),
affected_customers AS (
    SELECT customer.customer_id,
           count(service.service_id) AS service_count,
           count(DISTINCT service.wallet_id) AS service_wallet_count
      FROM customers customer
      JOIN valid_services service ON service.customer_id = customer.customer_id
     GROUP BY customer.customer_id
    HAVING bool_or(service.wallet_id <> customer.wallet_id)
),
payment_totals AS (
    SELECT payment.service_id,
           count(*) FILTER (WHERE payment.status <> 'canceled') AS payment_count,
           coalesce(sum(payment.value) FILTER (WHERE payment.status <> 'canceled'), 0) AS payment_total
      FROM payments payment
     GROUP BY payment.service_id
),
cash_context AS (
    SELECT movement.service_id,
           string_agg(DISTINCT movement.cash_control_id::text, ', ' ORDER BY movement.cash_control_id::text)
               FILTER (WHERE movement.cash_control_id IS NOT NULL) AS cash_control_ids,
           bool_or(control.active) FILTER (WHERE control.cash_control_id IS NOT NULL) AS has_active_cash,
           bool_or(NOT control.active) FILTER (WHERE control.cash_control_id IS NOT NULL) AS has_closed_cash
      FROM cash_movements movement
      LEFT JOIN cash_control control ON control.cash_control_id = movement.cash_control_id
     GROUP BY movement.service_id
)
SELECT customer.customer_id AS "ID cliente actual",
       customer.identification_number AS "DNI",
       trim(concat_ws(' ', customer.name, customer.last_name)) AS "Cliente",
       customer.wallet_id AS "ID cartera del cliente",
       customer_wallet.name AS "Cartera del cliente",
       affected.service_count AS "Ventas activas del cliente",
       affected.service_wallet_count AS "Cantidad de carteras en sus ventas",
       service.service_id AS "ID venta",
       service.created_at AS "Fecha de venta",
       service.state AS "Estado de venta",
       service.wallet_id AS "ID cartera de la venta",
       service_wallet.name AS "Cartera de la venta",
       CASE WHEN service.wallet_id = customer.wallet_id
            THEN 'CORRECTA'
            ELSE 'INCONSISTENTE'
        END AS "Relación cliente-venta",
       target_customer.customer_id AS "ID cliente existente en cartera de venta",
       CASE
           WHEN service.wallet_id = customer.wallet_id
               THEN 'Conservar sin cambios'
           WHEN target_customer.customer_id IS NOT NULL
               THEN 'Reasignar la venta al cliente destino ID ' || target_customer.customer_id
           ELSE 'Crear copia del cliente en ' || service_wallet.name || ' y reasignar esta venta'
        END AS "Acción sugerida",
       service.total_value AS "Valor total venta",
       service.down_payment AS "Seña",
       service.debt AS "Deuda registrada",
       service.quantity_of_fees AS "Número de cuotas",
       service.fee_value AS "Valor cuota",
       service.next_payment_date AS "Próximo pago",
       coalesce(payment.payment_count, 0) AS "Cantidad de abonos",
       coalesce(payment.payment_total, 0) AS "Total abonado",
       seller.application_user_id AS "ID vendedor",
       trim(concat_ws(' ', seller.name, seller.last_name)) AS "Vendedor",
       cash.cash_control_ids AS "Cajas asociadas",
       CASE
           WHEN cash.has_active_cash AND cash.has_closed_cash THEN 'Activa y cerrada'
           WHEN cash.has_active_cash THEN 'Activa'
           WHEN cash.has_closed_cash THEN 'Cerrada'
           ELSE 'Sin caja'
        END AS "Estado de caja",
       CASE
           WHEN affected.service_wallet_count > 1
               THEN 'El mismo ID de cliente tiene ventas en varias carteras'
           ELSE 'La cartera del cliente no coincide con la cartera de su venta'
        END AS "Tipo de inconsistencia"
  FROM affected_customers affected
  JOIN customers customer ON customer.customer_id = affected.customer_id
  JOIN wallets customer_wallet ON customer_wallet.wallet_id = customer.wallet_id
  JOIN valid_services service ON service.customer_id = customer.customer_id
  JOIN wallets service_wallet ON service_wallet.wallet_id = service.wallet_id
  JOIN application_users seller ON seller.application_user_id = service.application_user_id
  LEFT JOIN customers target_customer
    ON target_customer.wallet_id = service.wallet_id
   AND target_customer.customer_id <> customer.customer_id
   AND regexp_replace(trim(coalesce(target_customer.identification_number, '')), '[^0-9A-Za-z]', '', 'g') =
       regexp_replace(trim(coalesce(customer.identification_number, '')), '[^0-9A-Za-z]', '', 'g')
   AND trim(coalesce(customer.identification_number, '')) <> ''
  LEFT JOIN payment_totals payment ON payment.service_id = service.service_id
  LEFT JOIN cash_context cash ON cash.service_id = service.service_id
 ORDER BY customer.customer_id,
          CASE WHEN service.wallet_id <> customer.wallet_id THEN 0 ELSE 1 END,
          service.created_at;
