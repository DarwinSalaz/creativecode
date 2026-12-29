import { CommonModule } from '@angular/common';
import { ChangeDetectorRef, Component, OnInit } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { finalize } from 'rxjs';
import { AdminApiService } from './admin-api.service';
import { Actor, AdminCashControl, AdminUserOption, AdminWalletOverview, BulkUploadResult, BulkUploadValidation, Dashboard, MonthlyMetric, WalletMetric } from './models';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './app.component.html',
  styleUrl: './app.component.css'
})
export class AppComponent implements OnInit {
  username = '';
  password = '';
  token = sessionStorage.getItem('portfolio_admin_token') || '';
  actor?: Actor;
  data?: Dashboard;
  months = 12;
  walletId = 0;
  walletSearch = '';
  walletSort: 'debt' | 'sales' | 'collections' | 'name' = 'debt';
  activeView: 'dashboard' | 'reports' | 'uploads' | 'cash' = 'dashboard';
  reportType: 'sales' | 'payments' | 'overdue' = 'sales';
  reportWalletId = 0;
  reportUserId = 0;
  adminUsers: AdminUserOption[] = [];
  usersLoading = false;
  usersError = '';
  reportFrom = this.dateInput(new Date(new Date().getFullYear(), new Date().getMonth(), 1));
  reportTo = this.dateInput(new Date());
  reportData?: Record<string, unknown>;
  reportLoading = false;
  reportError = '';
  cashControls: AdminCashControl[] = [];
  cashStatus: 'active' | 'closed' | 'all' = 'active';
  cashSearch = '';
  cashLoading = false;
  cashError = '';
  uploadWalletId = 0;
  uploadFile?: File;
  uploadValidation?: BulkUploadValidation;
  uploadResult?: BulkUploadResult;
  uploadConfirmed = false;
  uploadLoading = false;
  uploadError = '';
  selectedWallet?: AdminWalletOverview;
  walletDetailLoading = false;
  walletDetailError = '';
  loading = false;
  error = '';
  private allWallets: WalletMetric[] = [];
  private walletDetailRequest = 0;

  constructor(private readonly api: AdminApiService, private readonly changeDetector: ChangeDetectorRef) {}

  ngOnInit(): void {
    if (!this.token) return;
    this.api.me(this.token).subscribe({
      next: actor => { this.actor = actor; this.changeDetector.markForCheck(); this.loadDashboard(); },
      error: () => this.logout()
    });
  }

  login(): void {
    if (!this.username.trim() || !this.password) return;
    this.loading = true;
    this.error = '';
    this.api.login(this.username.trim(), this.password).pipe(finalize(() => {
      this.loading = false;
      this.changeDetector.markForCheck();
    })).subscribe({
      next: response => {
        this.token = response.token;
        this.actor = response.actor;
        sessionStorage.setItem('portfolio_admin_token', this.token);
        this.password = '';
        this.changeDetector.markForCheck();
        this.loadDashboard();
      },
      error: error => { this.error = error.message; this.changeDetector.markForCheck(); }
    });
  }

  loadDashboard(): void {
    this.loading = true;
    this.error = '';
    this.changeDetector.markForCheck();
    this.api.dashboard(this.token, this.months, this.walletId || undefined)
      .pipe(finalize(() => {
        this.loading = false;
        this.changeDetector.markForCheck();
      }))
      .subscribe({
        next: data => {
          this.data = data;
          if (!this.walletId) this.allWallets = data.wallets;
          this.changeDetector.markForCheck();
        },
        error: error => {
          this.error = error.message;
          if (error.message.includes('sesión')) this.logout();
          this.changeDetector.markForCheck();
        }
      });
  }

  logout(): void {
    sessionStorage.removeItem('portfolio_admin_token');
    this.token = '';
    this.actor = undefined;
    this.data = undefined;
    this.changeDetector.markForCheck();
  }

  openView(view: 'dashboard' | 'reports' | 'uploads' | 'cash'): void {
    this.activeView = view;
    this.error = '';
    if (view === 'cash' && !this.cashControls.length) this.loadCashControls();
    if (view === 'reports' && !this.adminUsers.length && !this.usersLoading) this.loadAdminUsers();
  }

  loadAdminUsers(): void {
    this.usersLoading = true;
    this.usersError = '';
    this.api.users(this.token).pipe(finalize(() => {
      this.usersLoading = false;
      this.changeDetector.markForCheck();
    })).subscribe({
      next: users => { this.adminUsers = users; this.changeDetector.markForCheck(); },
      error: error => { this.usersError = error.message; this.changeDetector.markForCheck(); }
    });
  }

  openWallet(wallet: WalletMetric): void {
    const requestId = ++this.walletDetailRequest;
    this.selectedWallet = undefined;
    this.walletDetailError = '';
    this.walletDetailLoading = true;
    this.changeDetector.markForCheck();
    this.api.walletOverview(this.token, wallet.wallet_id, this.months).pipe(finalize(() => {
      if (requestId !== this.walletDetailRequest) return;
      this.walletDetailLoading = false;
      this.changeDetector.markForCheck();
    })).subscribe({
      next: overview => {
        if (requestId !== this.walletDetailRequest) return;
        this.selectedWallet = overview;
        this.changeDetector.markForCheck();
      },
      error: error => {
        if (requestId !== this.walletDetailRequest) return;
        this.walletDetailError = error.message;
        this.changeDetector.markForCheck();
      }
    });
  }

  closeWallet(): void {
    this.walletDetailRequest++;
    this.selectedWallet = undefined;
    this.walletDetailError = '';
    this.changeDetector.markForCheck();
  }

  chooseUploadFile(event: Event): void {
    const input = event.target as HTMLInputElement;
    this.uploadFile = input.files?.[0];
    this.resetUploadReview();
    if (this.uploadFile && this.uploadFile.size > 10 * 1024 * 1024) {
      this.uploadError = 'El archivo supera el límite de 10 MB.';
      this.uploadFile = undefined;
      input.value = '';
    }
  }

  uploadWalletChanged(): void { this.resetUploadReview(); }

  validateUpload(): void {
    if (!this.uploadWalletId || !this.uploadFile) {
      this.uploadError = 'Selecciona una cartera y un archivo Excel.';
      return;
    }
    this.uploadLoading = true;
    this.uploadError = '';
    this.uploadResult = undefined;
    this.api.validateBulkUpload(this.token, this.uploadWalletId, this.uploadFile)
      .pipe(finalize(() => {
        this.uploadLoading = false;
        this.changeDetector.markForCheck();
      }))
      .subscribe({
        next: response => { this.uploadValidation = response; this.changeDetector.markForCheck(); },
        error: error => { this.uploadError = error.message; this.changeDetector.markForCheck(); }
      });
  }

  processUpload(): void {
    const validationToken = this.uploadValidation?.token;
    if (!validationToken || !this.uploadConfirmed) return;
    this.uploadLoading = true;
    this.uploadError = '';
    this.api.processBulkUpload(this.token, validationToken).pipe(finalize(() => {
      this.uploadLoading = false;
      this.changeDetector.markForCheck();
    })).subscribe({
      next: result => {
        this.uploadResult = result;
        this.uploadValidation = undefined;
        this.uploadConfirmed = false;
        this.changeDetector.markForCheck();
      },
      error: error => { this.uploadError = error.message; this.changeDetector.markForCheck(); }
    });
  }

  downloadUploadTemplate(): void {
    this.uploadError = '';
    this.api.bulkUploadTemplate(this.token).subscribe({
      next: blob => {
        const link = document.createElement('a');
        link.href = URL.createObjectURL(blob);
        link.download = 'plantilla-cargue-masivo.xlsx';
        link.click();
        URL.revokeObjectURL(link.href);
        this.changeDetector.markForCheck();
      },
      error: error => { this.uploadError = error.message; this.changeDetector.markForCheck(); }
    });
  }

  private resetUploadReview(): void {
    this.uploadValidation = undefined;
    this.uploadResult = undefined;
    this.uploadConfirmed = false;
    this.uploadError = '';
  }

  loadCashControls(): void {
    this.cashLoading = true;
    this.cashError = '';
    this.api.cashControls(this.token, this.cashStatus).pipe(finalize(() => {
      this.cashLoading = false;
      this.changeDetector.markForCheck();
    })).subscribe({
      next: controls => { this.cashControls = controls; this.changeDetector.markForCheck(); },
      error: error => { this.cashError = error.message; this.changeDetector.markForCheck(); }
    });
  }

  get visibleCashControls(): AdminCashControl[] {
    const term = this.cashSearch.trim().toLocaleLowerCase('es');
    return this.cashControls.filter(control => !term || [control.full_name, control.username, control.wallets, control.cash_control_id]
      .some(value => String(value || '').toLocaleLowerCase('es').includes(term)));
  }

  get cashControlTotals(): { cash: number; revenues: number; expenses: number; liquidated: number } {
    return this.visibleCashControls.reduce((total, control) => ({
      cash: total.cash + Number(control.cash || 0),
      revenues: total.revenues + Number(control.revenues || 0),
      expenses: total.expenses + Number(control.expenses || 0),
      liquidated: total.liquidated + Number(control.total_liquidated || 0)
    }), { cash: 0, revenues: 0, expenses: 0, liquidated: 0 });
  }

  generateReport(): void {
    if (!this.reportWalletId) {
      this.reportError = 'Selecciona una cartera para generar el informe.';
      return;
    }
    if (!this.reportFrom || !this.reportTo || this.reportFrom > this.reportTo) {
      this.reportError = 'El rango de fechas no es válido.';
      return;
    }
    this.reportLoading = true;
    this.reportError = '';
    this.reportData = undefined;
    this.api.report(this.token, this.reportType, this.reportWalletId, this.reportFrom, this.reportTo, this.reportUserId)
      .pipe(finalize(() => {
        this.reportLoading = false;
        this.changeDetector.markForCheck();
      }))
      .subscribe({
        next: response => { this.reportData = response as Record<string, unknown>; this.changeDetector.markForCheck(); },
        error: error => { this.reportError = error.message; this.changeDetector.markForCheck(); }
      });
  }

  get reportRows(): Record<string, unknown>[] {
    if (!this.reportData) return [];
    const key = this.reportType === 'sales' ? 'services_data' : this.reportType === 'payments' ? 'payments_data' : 'expired_services';
    return (this.reportData[key] as Record<string, unknown>[]) || [];
  }

  get reportColumns(): { key: string; label: string }[] {
    if (this.reportType === 'sales') return [
      { key: 'id', label: 'Cuenta' }, { key: 'created_at', label: 'Fecha' }, { key: 'client', label: 'Cliente' },
      { key: 'products', label: 'Productos' }, { key: 'service_value', label: 'Valor' }, { key: 'debt', label: 'Saldo' },
      { key: 'quantity_of_fees', label: 'Cuotas' }, { key: 'username', label: 'Usuario' }
    ];
    if (this.reportType === 'payments') return [
      { key: 'id', label: 'Abono' }, { key: 'created_at', label: 'Fecha' }, { key: 'client', label: 'Cliente' },
      { key: 'service_id', label: 'Cuenta' }, { key: 'value', label: 'Valor' }, { key: 'debt', label: 'Saldo a la fecha' },
      { key: 'username', label: 'Usuario' }
    ];
    return [
      { key: 'client', label: 'Cliente' }, { key: 'cellphone', label: 'Teléfono' }, { key: 'address', label: 'Dirección' },
      { key: 'debt', label: 'Saldo' }, { key: 'pending_fees', label: 'Cuotas pendientes' },
      { key: 'expired_fees', label: 'Cuotas vencidas' }, { key: 'next_payment_date', label: 'Próximo pago' }
    ];
  }

  get reportTotal(): string {
    if (!this.reportData) return '$0';
    const key = this.reportType === 'sales' ? 'total_service_value' : 'total_value';
    return String(this.reportData[key] || '$0');
  }

  get reportTitle(): string {
    return this.reportType === 'sales' ? 'Ventas' : this.reportType === 'payments' ? 'Pagos' : 'Cuentas vencidas';
  }

  downloadReport(): void {
    if (!this.reportRows.length) return;
    const values = [this.reportColumns.map(column => column.label), ...this.reportRows.map(row => this.reportColumns.map(column => row[column.key]))];
    const csv = values.map(row => row.map(value => this.csvCell(value)).join(',')).join('\r\n');
    const link = document.createElement('a');
    link.href = URL.createObjectURL(new Blob(['\ufeff', csv], { type: 'text/csv;charset=utf-8' }));
    link.download = `informe-${this.reportType}-${this.reportFrom}-${this.reportTo}.csv`;
    link.click();
    URL.revokeObjectURL(link.href);
  }

  downloadUploadResult(): void {
    if (!this.uploadResult) return;
    const columns = ['Fila', 'Estado', 'ID cliente', 'ID cuenta', 'Detalle'];
    const rows = this.uploadResult.results.map(result => [
      result.rowNumber, result.success ? 'Registrado' : 'Error', result.customerId || '', result.serviceId || '', result.message
    ]);
    const csv = [columns, ...rows].map(row => row.map(value => this.csvCell(value)).join(',')).join('\r\n');
    const link = document.createElement('a');
    link.href = URL.createObjectURL(new Blob(['\ufeff', csv], { type: 'text/csv;charset=utf-8' }));
    link.download = `resultado-cargue-${new Date().toISOString().slice(0, 10)}.csv`;
    link.click();
    URL.revokeObjectURL(link.href);
  }

  get walletOptions(): WalletMetric[] { return this.allWallets.length ? this.allWallets : (this.data?.wallets || []); }
  get visibleWallets(): WalletMetric[] {
    const term = this.walletSearch.trim().toLocaleLowerCase('es');
    const wallets = (this.data?.wallets || []).filter(wallet => !term || wallet.name.toLocaleLowerCase('es').includes(term));
    return [...wallets].sort((left, right) => {
      if (this.walletSort === 'name') return left.name.localeCompare(right.name, 'es');
      if (this.walletSort === 'sales') return right.sales_value - left.sales_value;
      if (this.walletSort === 'collections') return right.collections - left.collections;
      return right.active_debt - left.active_debt;
    });
  }
  get topDebtWallet(): WalletMetric | undefined {
    return [...(this.data?.wallets || [])].sort((left, right) => right.active_debt - left.active_debt)[0];
  }
  get collectionRate(): number {
    const sales = this.data?.summary.total_sales || 0;
    return sales > 0 ? (this.data!.summary.total_collected / sales) * 100 : 0;
  }
  get averageSale(): number {
    const summary = this.data?.summary;
    return summary?.sales_count ? summary.total_sales / summary.sales_count : 0;
  }
  get debtPerCustomer(): number {
    const summary = this.data?.summary;
    return summary?.active_customers ? summary.active_debt / summary.active_customers : 0;
  }
  get maxWalletDebt(): number { return Math.max(...(this.data?.wallets.map(wallet => wallet.active_debt) || [1]), 1); }
  get chartMax(): number {
    return Math.max(...(this.data?.monthly.flatMap(item => [item.sales, item.collections]) || [1]), 1);
  }

  chartPoints(key: 'sales' | 'collections'): string {
    const values = this.data?.monthly || [];
    if (!values.length) return '';
    return values.map((item, index) => `${this.chartX(index, values.length)},${this.chartY(item[key])}`).join(' ');
  }

  walletDetailPoints(key: 'sales' | 'collections'): string {
    const values = this.selectedWallet?.dashboard.monthly || [];
    const max = Math.max(...values.map(item => Number(item[key] || 0)), 1);
    return values.map((item, index) => `${this.chartX(index, values.length)},${220 - (Number(item[key] || 0) / max) * 184}`).join(' ');
  }

  areaPoints(key: 'sales' | 'collections'): string {
    const line = this.chartPoints(key);
    return line ? `24,220 ${line} 676,220` : '';
  }

  chartX(index: number, count: number): number { return count <= 1 ? 350 : 24 + (index * 652 / (count - 1)); }
  chartY(value: number): number { return 220 - (Number(value || 0) / this.chartMax * 184); }
  monthLabel(metric: MonthlyMetric): string {
    return new Intl.DateTimeFormat('es', { month: 'short', year: '2-digit', timeZone: 'UTC' })
      .format(new Date(`${metric.month}-01T00:00:00Z`)).replace('.', '');
  }
  money(value: number): string { return new Intl.NumberFormat('es-CO', { style: 'currency', currency: 'COP', maximumFractionDigits: 0 }).format(value || 0); }
  compactMoney(value: number): string { return new Intl.NumberFormat('es-CO', { notation: 'compact', style: 'currency', currency: 'COP', maximumFractionDigits: 1 }).format(value || 0); }
  number(value: number, digits = 0): string { return new Intl.NumberFormat('es-CO', { maximumFractionDigits: digits }).format(value || 0); }
  percent(value: number, max: number): number { return Math.max(2, Math.round((value / max) * 100)); }

  private dateInput(date: Date): string {
    const offset = date.getTimezoneOffset();
    return new Date(date.getTime() - offset * 60000).toISOString().slice(0, 10);
  }

  private csvCell(value: unknown): string {
    let text = value == null ? '' : String(value);
    if (/^[=+\-@]/.test(text)) text = `'${text}`;
    return `"${text.replace(/"/g, '""')}"`;
  }
}
