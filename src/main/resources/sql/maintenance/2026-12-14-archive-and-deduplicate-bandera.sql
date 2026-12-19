\set ON_ERROR_STOP on

BEGIN;

SET LOCAL lock_timeout = '10s';
SET LOCAL statement_timeout = '10min';

LOCK TABLE services, payments, service_products, cash_movements, inventory_movements,
    cash_control, products IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE bandera_service_candidates ON COMMIT DROP AS
WITH ranked AS (
    SELECT s.service_id,
           count(*) OVER signature AS copies,
           row_number() OVER (signature ORDER BY s.service_id) AS copy_number
      FROM services s
     WHERE s.wallet_id = 57
       AND s.deleted_at IS NULL
    WINDOW signature AS (
        PARTITION BY customer_id, application_user_id, total_value, debt,
                     down_payment, discount, service_value, days_per_fee,
                     quantity_of_fees, fee_value, coalesce(observations, ''), state
    )
)
SELECT service_id
  FROM ranked
 WHERE copies > 1
   AND copy_number > copies / 2;

CREATE TEMP TABLE bandera_payment_candidates ON COMMIT DROP AS
SELECT payment_id
  FROM payments
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);

CREATE TEMP TABLE bandera_inventory_candidates ON COMMIT DROP AS
WITH service_bounds AS (
    SELECT min(created_at) AS start_at, max(created_at) AS end_at
      FROM services
     WHERE wallet_id = 57
), ranked AS (
    SELECT movement.id,
           count(*) OVER signature AS copies,
           row_number() OVER (signature ORDER BY movement.id) AS copy_number
      FROM inventory_movements movement
      CROSS JOIN service_bounds bounds
     WHERE movement.wallet_id = 57
       AND movement.movement_type = 'SALIDA'
       AND movement.description = 'Venta de servicio #0'
       AND movement.movement_date BETWEEN bounds.start_at - interval '5 seconds'
                                      AND bounds.end_at + interval '5 seconds'
    WINDOW signature AS (PARTITION BY movement.product_id, movement.quantity)
)
SELECT id
  FROM ranked
 WHERE copies % 2 = 0
   AND copy_number > copies / 2;

CREATE TEMP TABLE bandera_cash_adjustment ON COMMIT DROP AS
SELECT count(*)::integer AS services_count,
       coalesce(sum(value), 0) AS cash,
       coalesce(sum(value), 0) + coalesce(sum(commission), 0)
           + coalesce(sum(down_payments), 0) AS revenues,
       coalesce(sum(commission), 0) AS commission,
       coalesce(sum(down_payments), 0) AS down_payments
  FROM cash_movements
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates)
   AND cash_control_id = 247
   AND cash_movement_type = 'new_service';

DO $$
DECLARE
    candidate_services bigint;
    candidate_payments bigint;
    candidate_product_lines bigint;
    candidate_product_units bigint;
    candidate_cash_movements bigint;
    candidate_inventory_movements bigint;
    candidate_inventory_units bigint;
    later_payments bigint;
    changed_services bigint;
    invalid_inventory_groups bigint;
BEGIN
    SELECT count(*) INTO candidate_services FROM bandera_service_candidates;
    SELECT count(*) INTO candidate_payments FROM bandera_payment_candidates;
    SELECT count(*), coalesce(sum(quantity), 0)
      INTO candidate_product_lines, candidate_product_units
      FROM service_products
     WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);
    SELECT count(*) INTO candidate_cash_movements
      FROM cash_movements
     WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);
    SELECT count(*), coalesce(sum(quantity), 0)
      INTO candidate_inventory_movements, candidate_inventory_units
      FROM inventory_movements
     WHERE id IN (SELECT id FROM bandera_inventory_candidates);

    SELECT count(*) INTO later_payments
      FROM payments payment
      JOIN services service ON service.service_id = payment.service_id
     WHERE service.wallet_id = 57
       AND payment.created_at > (SELECT max(created_at) + interval '5 minutes'
                                   FROM services WHERE wallet_id = 57);

    SELECT count(*) INTO changed_services
      FROM services
     WHERE wallet_id = 57
       AND (state <> 'created' OR marked_for_withdrawal OR marked_as_lost
            OR deleted_at IS NOT NULL);

    WITH service_bounds AS (
        SELECT min(created_at) start_at, max(created_at) end_at
          FROM services WHERE wallet_id = 57
    ), grouped AS (
        SELECT product_id, quantity, count(*) copies
          FROM inventory_movements, service_bounds
         WHERE wallet_id = 57
           AND movement_type = 'SALIDA'
           AND description = 'Venta de servicio #0'
           AND movement_date BETWEEN start_at - interval '5 seconds'
                                  AND end_at + interval '5 seconds'
         GROUP BY product_id, quantity
    )
    SELECT count(*) INTO invalid_inventory_groups FROM grouped WHERE copies % 2 <> 0;

    IF candidate_services <> 301
       OR candidate_payments <> 282
       OR candidate_product_lines <> 322
       OR candidate_product_units <> 328
       OR candidate_cash_movements <> 301
       OR candidate_inventory_movements <> 322
       OR candidate_inventory_units <> 328
       OR later_payments <> 0
       OR changed_services <> 0
       OR invalid_inventory_groups <> 0 THEN
        RAISE EXCEPTION 'Safety validation failed: services=%, payments=%, product_lines=%, product_units=%, cash_movements=%, inventory_movements=%, inventory_units=%, later_payments=%, changed_services=%, invalid_inventory_groups=%',
            candidate_services, candidate_payments, candidate_product_lines,
            candidate_product_units, candidate_cash_movements,
            candidate_inventory_movements, candidate_inventory_units,
            later_payments, changed_services, invalid_inventory_groups;
    END IF;
END $$;

CREATE SCHEMA archive_bandera_dedup_20261214;

CREATE TABLE archive_bandera_dedup_20261214.metadata AS
SELECT clock_timestamp() AS archived_at,
       57::integer AS wallet_id,
       'BANDERA'::text AS wallet_name,
       'Second concurrent execution of the 301-row bulk upload'::text AS reason;

CREATE TABLE archive_bandera_dedup_20261214.services AS
SELECT * FROM services
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);

CREATE TABLE archive_bandera_dedup_20261214.payments AS
SELECT * FROM payments
 WHERE payment_id IN (SELECT payment_id FROM bandera_payment_candidates);

CREATE TABLE archive_bandera_dedup_20261214.service_products AS
SELECT * FROM service_products
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);

CREATE TABLE archive_bandera_dedup_20261214.payment_schedule AS
SELECT * FROM payment_schedule
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates)
    OR associated_payment_id IN (SELECT payment_id FROM bandera_payment_candidates);

CREATE TABLE archive_bandera_dedup_20261214.service_down_payment_payments AS
SELECT * FROM service_down_payment_payments
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates)
    OR payment_id IN (SELECT payment_id FROM bandera_payment_candidates);

CREATE TABLE archive_bandera_dedup_20261214.cash_movements AS
SELECT * FROM cash_movements
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates)
    OR payment_id IN (SELECT payment_id FROM bandera_payment_candidates);

CREATE TABLE archive_bandera_dedup_20261214.collection_route_stops AS
SELECT * FROM collection_route_stops
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);

CREATE TABLE archive_bandera_dedup_20261214.service_wallet_transfers AS
SELECT * FROM service_wallet_transfers
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);

CREATE TABLE archive_bandera_dedup_20261214.log_cancel_service AS
SELECT * FROM log_cancel_service
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);

CREATE TABLE archive_bandera_dedup_20261214.inventory_movements AS
SELECT * FROM inventory_movements
 WHERE id IN (SELECT id FROM bandera_inventory_candidates);

CREATE TABLE archive_bandera_dedup_20261214.products AS
SELECT * FROM products
 WHERE product_id IN (
     SELECT DISTINCT product_id
       FROM archive_bandera_dedup_20261214.inventory_movements
 );

CREATE TABLE archive_bandera_dedup_20261214.cash_control AS
SELECT * FROM cash_control WHERE cash_control_id = 247;

CREATE TABLE archive_bandera_dedup_20261214.manifest AS
SELECT 'services'::text table_name, count(*) row_count FROM archive_bandera_dedup_20261214.services
UNION ALL SELECT 'payments', count(*) FROM archive_bandera_dedup_20261214.payments
UNION ALL SELECT 'service_products', count(*) FROM archive_bandera_dedup_20261214.service_products
UNION ALL SELECT 'cash_movements', count(*) FROM archive_bandera_dedup_20261214.cash_movements
UNION ALL SELECT 'inventory_movements', count(*) FROM archive_bandera_dedup_20261214.inventory_movements;

UPDATE products product
   SET left_quantity = coalesce(product.left_quantity, 0) + restored.quantity
  FROM (
      SELECT product_id, sum(quantity)::integer quantity
        FROM inventory_movements
       WHERE id IN (SELECT id FROM bandera_inventory_candidates)
       GROUP BY product_id
  ) restored
 WHERE product.product_id = restored.product_id;

UPDATE cash_control control
   SET cash = control.cash - adjustment.cash,
       revenues = control.revenues - adjustment.revenues,
       commission = control.commission - adjustment.commission,
       services_count = control.services_count - adjustment.services_count,
       down_payments = coalesce(control.down_payments, 0) - adjustment.down_payments
  FROM bandera_cash_adjustment adjustment
 WHERE control.cash_control_id = 247;

DELETE FROM collection_route_stops
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);
DELETE FROM service_wallet_transfers
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);
DELETE FROM payment_schedule
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates)
    OR associated_payment_id IN (SELECT payment_id FROM bandera_payment_candidates);
DELETE FROM service_down_payment_payments
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates)
    OR payment_id IN (SELECT payment_id FROM bandera_payment_candidates);
DELETE FROM cash_movements
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates)
    OR payment_id IN (SELECT payment_id FROM bandera_payment_candidates);
DELETE FROM log_cancel_service
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);
DELETE FROM payments
 WHERE payment_id IN (SELECT payment_id FROM bandera_payment_candidates);
DELETE FROM service_products
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);
DELETE FROM services
 WHERE service_id IN (SELECT service_id FROM bandera_service_candidates);
DELETE FROM inventory_movements
 WHERE id IN (SELECT id FROM bandera_inventory_candidates);

DO $$
DECLARE
    remaining_services bigint;
    remaining_payments bigint;
    remaining_inventory_movements bigint;
    remaining_inventory_units bigint;
    corrected_services_count integer;
BEGIN
    SELECT count(*) INTO remaining_services FROM services WHERE wallet_id = 57;
    SELECT count(*) INTO remaining_payments
      FROM payments payment JOIN services service ON service.service_id = payment.service_id
     WHERE service.wallet_id = 57;
    SELECT count(*), coalesce(sum(quantity), 0)
      INTO remaining_inventory_movements, remaining_inventory_units
      FROM inventory_movements
     WHERE wallet_id = 57
       AND movement_type = 'SALIDA'
       AND description = 'Venta de servicio #0';
    SELECT services_count INTO corrected_services_count
      FROM cash_control WHERE cash_control_id = 247;

    IF remaining_services <> 301
       OR remaining_payments <> 282
       OR remaining_inventory_movements <> 322
       OR remaining_inventory_units <> 328
       OR corrected_services_count <> 27 THEN
        RAISE EXCEPTION 'Post-cleanup validation failed: services=%, payments=%, inventory_movements=%, inventory_units=%, cash_services_count=%',
            remaining_services, remaining_payments, remaining_inventory_movements,
            remaining_inventory_units, corrected_services_count;
    END IF;
END $$;

COMMIT;
