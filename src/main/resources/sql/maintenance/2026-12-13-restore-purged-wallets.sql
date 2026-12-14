\set ON_ERROR_STOP on

-- Emergency restoration for 2026-12-13-archive-and-purge-wallets.sql.
-- It intentionally fails on ID conflicts instead of overwriting newer data.
BEGIN;

SET LOCAL lock_timeout = '10s';
SET LOCAL statement_timeout = '10min';

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_namespace WHERE nspname = 'archive_wallet_purge_20261213') THEN
        RAISE EXCEPTION 'Archive schema archive_wallet_purge_20261213 does not exist';
    END IF;
    IF EXISTS (SELECT 1 FROM wallets WHERE wallet_id IN (19, 44, 54)) THEN
        RAISE EXCEPTION 'One or more target wallets already exist; restoration aborted';
    END IF;
END $$;

INSERT INTO wallets SELECT * FROM archive_wallet_purge_20261213.wallets;
INSERT INTO customers SELECT * FROM archive_wallet_purge_20261213.customers;
INSERT INTO products SELECT * FROM archive_wallet_purge_20261213.products;

-- Shared controls such as 39 still exist; restore their archived snapshot.
INSERT INTO cash_control
SELECT * FROM archive_wallet_purge_20261213.cash_control WHERE true
ON CONFLICT (cash_control_id) DO UPDATE
SET application_user_id = EXCLUDED.application_user_id,
    starts_date = EXCLUDED.starts_date,
    ends_date = EXCLUDED.ends_date,
    cash = EXCLUDED.cash,
    revenues = EXCLUDED.revenues,
    expenses = EXCLUDED.expenses,
    active = EXCLUDED.active,
    services_count = EXCLUDED.services_count,
    commission = EXCLUDED.commission,
    closure_user = EXCLUDED.closure_user,
    closure_value_received = EXCLUDED.closure_value_received,
    closure_date = EXCLUDED.closure_date,
    closure_notes = EXCLUDED.closure_notes,
    down_payments = EXCLUDED.down_payments,
    partial_liquidations_total = EXCLUDED.partial_liquidations_total,
    final_liquidations_total = EXCLUDED.final_liquidations_total;

INSERT INTO services SELECT * FROM archive_wallet_purge_20261213.services;
INSERT INTO payments SELECT * FROM archive_wallet_purge_20261213.payments;
INSERT INTO expenses SELECT * FROM archive_wallet_purge_20261213.expenses;
INSERT INTO revenues SELECT * FROM archive_wallet_purge_20261213.revenues;
INSERT INTO collection_routes SELECT * FROM archive_wallet_purge_20261213.collection_routes;
INSERT INTO rel_user_wallets SELECT * FROM archive_wallet_purge_20261213.rel_user_wallets;
INSERT INTO wallet_groups SELECT * FROM archive_wallet_purge_20261213.wallet_groups;
INSERT INTO service_products SELECT * FROM archive_wallet_purge_20261213.service_products;
INSERT INTO payment_schedule SELECT * FROM archive_wallet_purge_20261213.payment_schedule;
INSERT INTO service_down_payment_payments SELECT * FROM archive_wallet_purge_20261213.service_down_payment_payments;
INSERT INTO inventory_movements SELECT * FROM archive_wallet_purge_20261213.inventory_movements;
INSERT INTO collection_route_stops SELECT * FROM archive_wallet_purge_20261213.collection_route_stops;
INSERT INTO cash_movements SELECT * FROM archive_wallet_purge_20261213.cash_movements;
INSERT INTO service_wallet_transfers SELECT * FROM archive_wallet_purge_20261213.service_wallet_transfers;
INSERT INTO log_cancel_service SELECT * FROM archive_wallet_purge_20261213.log_cancel_service;

COMMIT;

SELECT wallet_id, name, active FROM wallets WHERE wallet_id IN (19, 44, 54) ORDER BY wallet_id;
