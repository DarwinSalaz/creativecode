import { Injectable } from '@angular/core';
import { HttpClient, HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { Observable, catchError, throwError } from 'rxjs';
import { Actor, AdminCashControl, Dashboard, LoginResponse } from './models';

@Injectable({ providedIn: 'root' })
export class AdminApiService {
  private readonly base = '/api/portfolio/admin/v1';

  constructor(private readonly http: HttpClient) {}

  login(username: string, password: string): Observable<LoginResponse> {
    return this.http.post<LoginResponse>(`${this.base}/auth/login`, { username, password }).pipe(catchError(this.error));
  }

  me(token: string): Observable<Actor> {
    return this.http.get<Actor>(`${this.base}/me`, { headers: this.headers(token) }).pipe(catchError(this.error));
  }

  dashboard(token: string, months: number, walletId?: number): Observable<Dashboard> {
    const wallet = walletId ? `&wallet_id=${walletId}` : '';
    return this.http.get<Dashboard>(`${this.base}/dashboard?months=${months}${wallet}`, { headers: this.headers(token) })
      .pipe(catchError(this.error));
  }

  report(token: string, type: string, walletId: number, from: string, to: string): Observable<unknown> {
    return this.http.post(`${this.base}/reports/${type}`, {
      wallet_id: walletId,
      starts_at: `${from}T00:00:00`,
      ends_at: `${to}T23:59:59`
    }, { headers: this.headers(token) }).pipe(catchError(this.error));
  }

  cashControls(token: string, status: string): Observable<AdminCashControl[]> {
    return this.http.get<AdminCashControl[]>(`${this.base}/cash-controls?status=${status}`, { headers: this.headers(token) })
      .pipe(catchError(this.error));
  }

  private headers(token: string) { return new HttpHeaders({ Authorization: `Bearer ${token}` }); }

  private error(error: HttpErrorResponse) {
    return throwError(() => new Error(error.error?.message || 'No fue posible comunicarse con el servidor'));
  }
}
