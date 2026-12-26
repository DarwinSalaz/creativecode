import { CommonModule } from '@angular/common';
import { Component, OnInit } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { finalize } from 'rxjs';
import { AdminApiService } from './admin-api.service';
import { Actor, Dashboard, MonthlyMetric, WalletMetric } from './models';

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
  loading = false;
  error = '';
  private allWallets: WalletMetric[] = [];

  constructor(private readonly api: AdminApiService) {}

  ngOnInit(): void {
    if (!this.token) return;
    this.api.me(this.token).subscribe({
      next: actor => { this.actor = actor; this.loadDashboard(); },
      error: () => this.logout()
    });
  }

  login(): void {
    if (!this.username.trim() || !this.password) return;
    this.loading = true;
    this.error = '';
    this.api.login(this.username.trim(), this.password).pipe(finalize(() => this.loading = false)).subscribe({
      next: response => {
        this.token = response.token;
        this.actor = response.actor;
        sessionStorage.setItem('portfolio_admin_token', this.token);
        this.password = '';
        this.loadDashboard();
      },
      error: error => this.error = error.message
    });
  }

  loadDashboard(): void {
    this.loading = true;
    this.error = '';
    this.api.dashboard(this.token, this.months, this.walletId || undefined)
      .pipe(finalize(() => this.loading = false))
      .subscribe({
        next: data => {
          this.data = data;
          if (!this.walletId) this.allWallets = data.wallets;
        },
        error: error => {
          this.error = error.message;
          if (error.message.includes('sesión')) this.logout();
        }
      });
  }

  logout(): void {
    sessionStorage.removeItem('portfolio_admin_token');
    this.token = '';
    this.actor = undefined;
    this.data = undefined;
  }

  get walletOptions(): WalletMetric[] { return this.allWallets.length ? this.allWallets : (this.data?.wallets || []); }
  get maxWalletDebt(): number { return Math.max(...(this.data?.wallets.map(wallet => wallet.active_debt) || [1]), 1); }
  get chartMax(): number {
    return Math.max(...(this.data?.monthly.flatMap(item => [item.sales, item.collections]) || [1]), 1);
  }

  chartPoints(key: 'sales' | 'collections'): string {
    const values = this.data?.monthly || [];
    if (!values.length) return '';
    return values.map((item, index) => `${this.chartX(index, values.length)},${this.chartY(item[key])}`).join(' ');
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
  percent(value: number, max: number): number { return Math.max(2, Math.round((value / max) * 100)); }
}
