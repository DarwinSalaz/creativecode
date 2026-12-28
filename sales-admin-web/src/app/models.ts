export interface Actor { username: string; name: string; last_name?: string; }
export interface LoginResponse { token: string; actor: Actor; }
export interface Summary {
  total_sales: number; sales_count: number; total_collected: number; payments_count: number;
  active_debt: number; active_customers: number; overdue_accounts: number;
}
export interface MonthlyMetric { month: string; sales: number; sales_count: number; collections: number; payments_count: number; }
export interface WalletMetric {
  wallet_id: number; name: string; customers: number; sales: number; sales_value: number;
  collections: number; active_debt: number; overdue_accounts: number;
}
export interface CashOverview {
  active_cash_controls: number; cash: number; revenues: number; commissions: number;
  down_payments: number; expenses: number;
}
export interface Dashboard {
  generated_at: string;
  period: { months: number; from: string; to: string; };
  summary: Summary;
  monthly: MonthlyMetric[];
  wallets: WalletMetric[];
  cash: CashOverview;
}
export interface AdminCashControl {
  cash_control_id: number; application_user_id: number; username: string; full_name: string; wallets: string;
  starts_date: string; ends_date?: string; active: boolean; cash: number; revenues: number; expenses: number;
  commission: number; down_payments: number; total_liquidated: number; services_count: number;
  closure_value_received?: number; closure_difference?: number;
}
