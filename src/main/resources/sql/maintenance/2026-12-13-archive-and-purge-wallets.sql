\set ON_ERROR_STOP on

-- One-off maintenance operation for wallets 19, 44 and 54.
-- Run only after taking a Neon snapshot/branch. The whole operation is atomic.
BEGIN;

SET LOCAL lock_timeout = '10s';
SET LOCAL statement_timeout = '10min';

CREATE TEMP TABLE purge_wallet_ids (wallet_id integer PRIMARY KEY) ON COMMIT DROP;
INSERT INTO purge_wallet_ids VALUES (19), (44), (54);

DO $$
DECLARE
    actual_names text[];
BEGIN
    SELECT array_agg(lower(trim(name)) ORDER BY wallet_id)
      INTO actual_names
      FROM wallets
     WHERE wallet_id IN (19, 44, 54);

    IF actual_names IS DISTINCT FROM ARRAY['antigua bandera', 'bandera', 'bandera bazar']::text[] THEN
        RAISE EXCEPTION 'The target wallet IDs or names changed. Found: %', actual_names;
    END IF;
END $$;

CREATE TEMP TABLE purge_service_ids AS
SELECT service_id FROM services WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids);

CREATE TEMP TABLE purge_customer_ids AS
SELECT customer_id FROM customers WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids);

CREATE TEMP TABLE purge_product_ids AS
SELECT product_id FROM products WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids);

CREATE TEMP TABLE purge_payment_ids AS
SELECT payment_id FROM payments WHERE service_id IN (SELECT service_id FROM purge_service_ids);

CREATE TEMP TABLE purge_expense_ids AS
SELECT expense_id FROM expenses WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids);

CREATE TEMP TABLE purge_revenue_ids AS
SELECT revenue_id FROM revenues WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids);

CREATE TEMP TABLE purge_route_ids AS
SELECT route_id FROM collection_routes WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids);

CREATE TEMP TABLE affected_cash_control_ids AS
SELECT DISTINCT cash_control_id
  FROM cash_movements
 WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids)
   AND cash_control_id IS NOT NULL;

-- A control is exclusive when every movement belongs to a target wallet or is
-- a wallet-less liquidation generated from those same wallets.
CREATE TEMP TABLE exclusive_cash_control_ids AS
SELECT affected.cash_control_id
  FROM affected_cash_control_ids affected
 WHERE NOT EXISTS (
       SELECT 1
         FROM cash_movements movement
        WHERE movement.cash_control_id = affected.cash_control_id
          AND NOT (
              (movement.wallet_id IS NOT NULL
               AND movement.wallet_id IN (SELECT wallet_id FROM purge_wallet_ids))
              OR (movement.wallet_id IS NULL AND movement.cash_movement_type IN ('partial_liquidation', 'final_liquidation'))
          )
 );

CREATE TEMP TABLE mixed_cash_control_ids AS
SELECT cash_control_id FROM affected_cash_control_ids
EXCEPT
SELECT cash_control_id FROM exclusive_cash_control_ids;

-- Abort instead of silently deleting data that became shared after analysis.
DO $$
DECLARE
    cross_service_count bigint;
    cross_product_count bigint;
    cross_route_count bigint;
BEGIN
    SELECT count(*) INTO cross_service_count
      FROM services service
     WHERE service.customer_id IN (SELECT customer_id FROM purge_customer_ids)
       AND service.wallet_id NOT IN (SELECT wallet_id FROM purge_wallet_ids);

    SELECT count(*) INTO cross_product_count
      FROM service_products relation
      JOIN services service ON service.service_id = relation.service_id
     WHERE relation.product_id IN (SELECT product_id FROM purge_product_ids)
       AND service.wallet_id NOT IN (SELECT wallet_id FROM purge_wallet_ids);

    SELECT count(*) INTO cross_route_count
      FROM collection_route_stops stop
      JOIN collection_routes route ON route.route_id = stop.route_id
     WHERE route.wallet_id NOT IN (SELECT wallet_id FROM purge_wallet_ids)
       AND (stop.customer_id IN (SELECT customer_id FROM purge_customer_ids)
            OR stop.service_id IN (SELECT service_id FROM purge_service_ids));

    IF cross_service_count + cross_product_count + cross_route_count > 0 THEN
        RAISE EXCEPTION 'Cross-wallet references detected: services=%, products=%, route stops=%',
            cross_service_count, cross_product_count, cross_route_count;
    END IF;
END $$;

CREATE SCHEMA archive_wallet_purge_20261213;

CREATE TABLE archive_wallet_purge_20261213.metadata (
    archive_name text PRIMARY KEY,
    archived_at timestamptz NOT NULL,
    target_wallet_ids integer[] NOT NULL,
    notes text NOT NULL
);
INSERT INTO archive_wallet_purge_20261213.metadata VALUES (
    'wallet-purge-2026-12-13',
    clock_timestamp(),
    ARRAY[19, 44, 54],
    'Antigua bandera, BANDERA and BANDERA BAZAR before controlled purge'
);

CREATE TABLE archive_wallet_purge_20261213.wallets AS
SELECT * FROM wallets WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids);

CREATE TABLE archive_wallet_purge_20261213.customers AS
SELECT * FROM customers WHERE customer_id IN (SELECT customer_id FROM purge_customer_ids);

CREATE TABLE archive_wallet_purge_20261213.services AS
SELECT * FROM services WHERE service_id IN (SELECT service_id FROM purge_service_ids);

CREATE TABLE archive_wallet_purge_20261213.payments AS
SELECT * FROM payments WHERE payment_id IN (SELECT payment_id FROM purge_payment_ids);

CREATE TABLE archive_wallet_purge_20261213.payment_schedule AS
SELECT * FROM payment_schedule
 WHERE service_id IN (SELECT service_id FROM purge_service_ids)
    OR customer_id IN (SELECT customer_id FROM purge_customer_ids)
    OR associated_payment_id IN (SELECT payment_id FROM purge_payment_ids);

CREATE TABLE archive_wallet_purge_20261213.service_down_payment_payments AS
SELECT * FROM service_down_payment_payments
 WHERE service_id IN (SELECT service_id FROM purge_service_ids)
    OR payment_id IN (SELECT payment_id FROM purge_payment_ids);

CREATE TABLE archive_wallet_purge_20261213.service_products AS
SELECT * FROM service_products
 WHERE service_id IN (SELECT service_id FROM purge_service_ids)
    OR product_id IN (SELECT product_id FROM purge_product_ids);

CREATE TABLE archive_wallet_purge_20261213.products AS
SELECT * FROM products WHERE product_id IN (SELECT product_id FROM purge_product_ids);

CREATE TABLE archive_wallet_purge_20261213.inventory_movements AS
SELECT * FROM inventory_movements
 WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids)
    OR product_id IN (SELECT product_id FROM purge_product_ids);

CREATE TABLE archive_wallet_purge_20261213.expenses AS
SELECT * FROM expenses WHERE expense_id IN (SELECT expense_id FROM purge_expense_ids);

CREATE TABLE archive_wallet_purge_20261213.revenues AS
SELECT * FROM revenues WHERE revenue_id IN (SELECT revenue_id FROM purge_revenue_ids);

CREATE TABLE archive_wallet_purge_20261213.cash_control AS
SELECT * FROM cash_control WHERE cash_control_id IN (SELECT cash_control_id FROM affected_cash_control_ids);

CREATE TABLE archive_wallet_purge_20261213.cash_movements AS
SELECT * FROM cash_movements
 WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids)
    OR cash_control_id IN (SELECT cash_control_id FROM exclusive_cash_control_ids)
    OR service_id IN (SELECT service_id FROM purge_service_ids)
    OR payment_id IN (SELECT payment_id FROM purge_payment_ids)
    OR expense_id IN (SELECT expense_id FROM purge_expense_ids)
    OR revenue_id IN (SELECT revenue_id FROM purge_revenue_ids);

CREATE TABLE archive_wallet_purge_20261213.collection_routes AS
SELECT * FROM collection_routes WHERE route_id IN (SELECT route_id FROM purge_route_ids);

CREATE TABLE archive_wallet_purge_20261213.collection_route_stops AS
SELECT * FROM collection_route_stops
 WHERE route_id IN (SELECT route_id FROM purge_route_ids)
    OR service_id IN (SELECT service_id FROM purge_service_ids)
    OR customer_id IN (SELECT customer_id FROM purge_customer_ids);

CREATE TABLE archive_wallet_purge_20261213.service_wallet_transfers AS
SELECT * FROM service_wallet_transfers
 WHERE service_id IN (SELECT service_id FROM purge_service_ids)
    OR source_wallet_id IN (SELECT wallet_id FROM purge_wallet_ids)
    OR target_wallet_id IN (SELECT wallet_id FROM purge_wallet_ids)
    OR source_customer_id IN (SELECT customer_id FROM purge_customer_ids)
    OR target_customer_id IN (SELECT customer_id FROM purge_customer_ids);

CREATE TABLE archive_wallet_purge_20261213.log_cancel_service AS
SELECT * FROM log_cancel_service WHERE service_id IN (SELECT service_id FROM purge_service_ids);

CREATE TABLE archive_wallet_purge_20261213.rel_user_wallets AS
SELECT * FROM rel_user_wallets WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids);

CREATE TABLE archive_wallet_purge_20261213.wallet_groups AS
SELECT * FROM wallet_groups WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids);

CREATE TABLE archive_wallet_purge_20261213.manifest AS
SELECT table_name, row_count
FROM (VALUES
    ('wallets', (SELECT count(*) FROM archive_wallet_purge_20261213.wallets)),
    ('customers', (SELECT count(*) FROM archive_wallet_purge_20261213.customers)),
    ('services', (SELECT count(*) FROM archive_wallet_purge_20261213.services)),
    ('payments', (SELECT count(*) FROM archive_wallet_purge_20261213.payments)),
    ('payment_schedule', (SELECT count(*) FROM archive_wallet_purge_20261213.payment_schedule)),
    ('service_down_payment_payments', (SELECT count(*) FROM archive_wallet_purge_20261213.service_down_payment_payments)),
    ('service_products', (SELECT count(*) FROM archive_wallet_purge_20261213.service_products)),
    ('products', (SELECT count(*) FROM archive_wallet_purge_20261213.products)),
    ('inventory_movements', (SELECT count(*) FROM archive_wallet_purge_20261213.inventory_movements)),
    ('expenses', (SELECT count(*) FROM archive_wallet_purge_20261213.expenses)),
    ('revenues', (SELECT count(*) FROM archive_wallet_purge_20261213.revenues)),
    ('cash_control', (SELECT count(*) FROM archive_wallet_purge_20261213.cash_control)),
    ('cash_movements', (SELECT count(*) FROM archive_wallet_purge_20261213.cash_movements)),
    ('collection_routes', (SELECT count(*) FROM archive_wallet_purge_20261213.collection_routes)),
    ('collection_route_stops', (SELECT count(*) FROM archive_wallet_purge_20261213.collection_route_stops)),
    ('service_wallet_transfers', (SELECT count(*) FROM archive_wallet_purge_20261213.service_wallet_transfers)),
    ('log_cancel_service', (SELECT count(*) FROM archive_wallet_purge_20261213.log_cancel_service)),
    ('rel_user_wallets', (SELECT count(*) FROM archive_wallet_purge_20261213.rel_user_wallets)),
    ('wallet_groups', (SELECT count(*) FROM archive_wallet_purge_20261213.wallet_groups))
) AS archived(table_name, row_count);

-- Children and audit records must be deleted before their parents.
DELETE FROM collection_route_stops
 WHERE route_id IN (SELECT route_id FROM purge_route_ids)
    OR service_id IN (SELECT service_id FROM purge_service_ids)
    OR customer_id IN (SELECT customer_id FROM purge_customer_ids);

DELETE FROM service_wallet_transfers
 WHERE service_id IN (SELECT service_id FROM purge_service_ids)
    OR source_wallet_id IN (SELECT wallet_id FROM purge_wallet_ids)
    OR target_wallet_id IN (SELECT wallet_id FROM purge_wallet_ids)
    OR source_customer_id IN (SELECT customer_id FROM purge_customer_ids)
    OR target_customer_id IN (SELECT customer_id FROM purge_customer_ids);

DELETE FROM log_cancel_service WHERE service_id IN (SELECT service_id FROM purge_service_ids);

DELETE FROM cash_movements
 WHERE cash_movement_id IN (SELECT cash_movement_id FROM archive_wallet_purge_20261213.cash_movements);

DELETE FROM payment_schedule
 WHERE payment_schedule_id IN (SELECT payment_schedule_id FROM archive_wallet_purge_20261213.payment_schedule);

DELETE FROM service_down_payment_payments
 WHERE service_id IN (SELECT service_id FROM purge_service_ids)
    OR payment_id IN (SELECT payment_id FROM purge_payment_ids);

DELETE FROM payments WHERE payment_id IN (SELECT payment_id FROM purge_payment_ids);

DELETE FROM service_products
 WHERE service_id IN (SELECT service_id FROM purge_service_ids)
    OR product_id IN (SELECT product_id FROM purge_product_ids);

DELETE FROM services WHERE service_id IN (SELECT service_id FROM purge_service_ids);
DELETE FROM inventory_movements
 WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids)
    OR product_id IN (SELECT product_id FROM purge_product_ids);
DELETE FROM products WHERE product_id IN (SELECT product_id FROM purge_product_ids);
DELETE FROM expenses WHERE expense_id IN (SELECT expense_id FROM purge_expense_ids);
DELETE FROM revenues WHERE revenue_id IN (SELECT revenue_id FROM purge_revenue_ids);
DELETE FROM collection_routes WHERE route_id IN (SELECT route_id FROM purge_route_ids);
DELETE FROM rel_user_wallets WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids);
DELETE FROM wallet_groups WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids);
DELETE FROM customers WHERE customer_id IN (SELECT customer_id FROM purge_customer_ids);

-- Remove controls whose complete movement history was exclusive to the purge.
DELETE FROM cash_control WHERE cash_control_id IN (SELECT cash_control_id FROM exclusive_cash_control_ids);

-- Rebuild every mixed control from its remaining movements.
WITH totals AS (
    SELECT control.cash_control_id,
           COALESCE(sum(CASE WHEN movement.movement_type = 'IN' THEN movement.value
                             WHEN movement.movement_type = 'OUT' THEN -movement.value ELSE 0 END), 0) cash,
           COALESCE(sum(CASE WHEN movement.movement_type = 'IN'
                             THEN movement.value + COALESCE(movement.commission, 0) + COALESCE(movement.down_payments, 0)
                             WHEN movement.movement_type = 'OUT' AND movement.cash_movement_type IN ('cancel_payment', 'delete_service')
                             THEN -(movement.value + COALESCE(movement.commission, 0) + COALESCE(movement.down_payments, 0))
                             ELSE 0 END), 0) revenues,
           COALESCE(sum(CASE WHEN movement.movement_type = 'OUT'
                                  AND movement.cash_movement_type NOT IN ('cancel_payment', 'delete_service', 'partial_liquidation', 'final_liquidation')
                             THEN movement.value ELSE 0 END), 0) expenses,
           COALESCE(sum(CASE WHEN movement.movement_type = 'IN' THEN COALESCE(movement.commission, 0)
                             WHEN movement.movement_type = 'OUT' AND movement.cash_movement_type IN ('cancel_payment', 'delete_service')
                             THEN -COALESCE(movement.commission, 0) ELSE 0 END), 0) commission,
           COALESCE(sum(CASE WHEN movement.movement_type = 'IN' THEN COALESCE(movement.down_payments, 0)
                             WHEN movement.movement_type = 'OUT' AND movement.cash_movement_type IN ('cancel_payment', 'delete_service')
                             THEN -COALESCE(movement.down_payments, 0) ELSE 0 END), 0) down_payments,
           count(*) FILTER (WHERE movement.movement_type = 'IN' AND movement.cash_movement_type = 'new_service') services_count,
           COALESCE(sum(movement.value) FILTER (WHERE movement.cash_movement_type = 'partial_liquidation'), 0) partial_liquidations,
           COALESCE(sum(movement.value) FILTER (WHERE movement.cash_movement_type = 'final_liquidation'), 0) final_liquidations
      FROM mixed_cash_control_ids control
      LEFT JOIN cash_movements movement ON movement.cash_control_id = control.cash_control_id
     GROUP BY control.cash_control_id
)
UPDATE cash_control control
   SET cash = totals.cash,
       revenues = totals.revenues,
       expenses = totals.expenses,
       commission = totals.commission,
       down_payments = totals.down_payments,
       services_count = totals.services_count,
       partial_liquidations_total = totals.partial_liquidations,
       final_liquidations_total = totals.final_liquidations,
       active = false,
       ends_date = COALESCE(control.ends_date, clock_timestamp()),
       closure_date = COALESCE(control.closure_date, clock_timestamp()),
       closure_user = COALESCE(control.closure_user, 'wallet-purge-2026-12-13'),
       closure_notes = concat_ws(' | ', NULLIF(control.closure_notes, ''), 'Cerrada por depuración de carteras 19, 44 y 54')
  FROM totals
 WHERE control.cash_control_id = totals.cash_control_id;

DELETE FROM wallets WHERE wallet_id IN (SELECT wallet_id FROM purge_wallet_ids);

DO $$
DECLARE
    remaining bigint;
BEGIN
    SELECT count(*) INTO remaining FROM wallets WHERE wallet_id IN (19, 44, 54);
    IF remaining <> 0 THEN
        RAISE EXCEPTION 'Wallet purge validation failed: % target wallets remain', remaining;
    END IF;
END $$;

COMMIT;

SELECT * FROM archive_wallet_purge_20261213.manifest ORDER BY table_name;
