\set ON_ERROR_STOP on

BEGIN;

LOCK TABLE cash_control, cash_movements IN SHARE ROW EXCLUSIVE MODE;

DO $$
DECLARE
    control_count bigint;
    movement_count bigint;
    current_cash numeric;
    current_revenues numeric;
    current_commission numeric;
    current_down_payments numeric;
    current_services_count integer;
BEGIN
    SELECT count(*) INTO control_count
      FROM cash_control
     WHERE cash_control_id = 247
       AND application_user_id = 83
       AND active;

    SELECT count(*) INTO movement_count
      FROM cash_movements
     WHERE cash_control_id = 247;

    SELECT cash, revenues, commission, down_payments, services_count
      INTO current_cash, current_revenues, current_commission,
           current_down_payments, current_services_count
      FROM cash_control
     WHERE cash_control_id = 247;

    IF control_count <> 1
       OR movement_count <> 301
       OR abs(current_cash - 5218136) > 0.01
       OR current_revenues <> 7060100
       OR current_commission <> 711564
       OR current_down_payments <> 1130400
       OR current_services_count <> 27 THEN
        RAISE EXCEPTION 'Safety validation failed: controls=%, movements=%, cash=%, revenues=%, commission=%, down_payments=%, services=%',
            control_count, movement_count, current_cash, current_revenues,
            current_commission, current_down_payments, current_services_count;
    END IF;
END $$;

CREATE TABLE archive_bandera_dedup_20261214.cash_control_before_reconciliation AS
SELECT clock_timestamp() reconciled_at, control.*
  FROM cash_control control
 WHERE cash_control_id = 247;

WITH totals AS (
    SELECT coalesce(sum(CASE
               WHEN movement_type = 'IN' THEN value
               WHEN movement_type = 'OUT' AND cash_movement_type IN ('cancel_payment', 'delete_service') THEN -value
               ELSE 0
           END), 0) inputs,
           coalesce(sum(CASE
               WHEN movement_type = 'OUT'
                AND cash_movement_type NOT IN ('cancel_payment', 'delete_service', 'partial_liquidation', 'final_liquidation')
               THEN value ELSE 0
           END), 0) expenses,
           coalesce(sum(CASE
               WHEN movement_type = 'OUT'
                AND cash_movement_type IN ('partial_liquidation', 'final_liquidation')
               THEN value ELSE 0
           END), 0) liquidations,
           coalesce(sum(CASE
               WHEN movement_type = 'IN' THEN commission
               WHEN movement_type = 'OUT' AND cash_movement_type IN ('cancel_payment', 'delete_service') THEN -commission
               ELSE 0
           END), 0) commission,
           coalesce(sum(CASE
               WHEN movement_type = 'IN' THEN down_payments
               WHEN movement_type = 'OUT' AND cash_movement_type IN ('cancel_payment', 'delete_service') THEN -down_payments
               ELSE 0
           END), 0) down_payments,
           count(*) FILTER (
               WHERE movement_type = 'IN' AND cash_movement_type = 'new_service'
           )::integer services_count
      FROM cash_movements
     WHERE cash_control_id = 247
)
UPDATE cash_control control
   SET cash = totals.inputs - totals.expenses - totals.liquidations,
       revenues = totals.inputs + totals.commission + totals.down_payments,
       expenses = totals.expenses,
       commission = totals.commission,
       down_payments = totals.down_payments,
       services_count = totals.services_count
  FROM totals
 WHERE control.cash_control_id = 247;

DO $$
DECLARE
    corrected cash_control%ROWTYPE;
BEGIN
    SELECT * INTO corrected FROM cash_control WHERE cash_control_id = 247;

    IF corrected.cash <> 65387889.6
       OR corrected.revenues <> 88626300
       OR corrected.expenses <> 0
       OR corrected.commission <> 8916530.4
       OR corrected.down_payments <> 14321880
       OR corrected.services_count <> 301 THEN
        RAISE EXCEPTION 'Post-reconciliation validation failed: cash=%, revenues=%, expenses=%, commission=%, down_payments=%, services=%',
            corrected.cash, corrected.revenues, corrected.expenses,
            corrected.commission, corrected.down_payments,
            corrected.services_count;
    END IF;
END $$;

COMMIT;
