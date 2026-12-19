import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';

export type SwapStatus = 'OPEN' | 'CLAIMED' | 'DONE' | 'CANCELLED';

export interface SwapShift {
  shiftId: string;
  day: string;
  start: string;
  end: string;
  post: string;
}

export interface SwapView {
  id: string;
  status: SwapStatus;
  shift: SwapShift;
  offeredBy: string;
  claimedBy: string | null;
  takenBy: string | null;
  mine: boolean;
  canTake: boolean;
  createdAt: number;
  offeredById?: string | null;
  claimedById?: string | null;
}

export interface SwapList {
  requireApproval: boolean;
  swaps: SwapView[];
}

@Injectable({ providedIn: 'root' })
export class ShiftSwapService {
  private readonly http = inject(HttpClient);

  private base(eventId: string): string {
    return `${environment.apiUrl}/v1/events/${encodeURIComponent(eventId)}/shifts/swaps`;
  }

  list(eventId: string): Observable<SwapList> {
    return this.http.get<SwapList>(this.base(eventId));
  }

  offer(eventId: string, shiftId: string): Observable<SwapView> {
    return this.http.post<SwapView>(this.base(eventId), { shiftId });
  }

  take(eventId: string, swapId: string): Observable<SwapView> {
    return this.http.post<SwapView>(`${this.base(eventId)}/${encodeURIComponent(swapId)}/take`, {});
  }

  approve(eventId: string, swapId: string): Observable<SwapView> {
    return this.http.post<SwapView>(`${this.base(eventId)}/${encodeURIComponent(swapId)}/approve`, {});
  }

  reject(eventId: string, swapId: string): Observable<SwapView> {
    return this.http.post<SwapView>(`${this.base(eventId)}/${encodeURIComponent(swapId)}/reject`, {});
  }

  cancel(eventId: string, swapId: string): Observable<unknown> {
    return this.http.delete(`${this.base(eventId)}/${encodeURIComponent(swapId)}`);
  }

  setApproval(eventId: string, requireApproval: boolean): Observable<unknown> {
    return this.http.put(`${this.base(eventId)}/settings`, { requireApproval });
  }
}
