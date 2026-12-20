import { HttpClient } from '@angular/common/http';
import { Component, inject, input, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { TranslatePipe } from '../../../common/pipes/translate-pipe';
import { TranslationService } from '../../../service/translation.service';

export interface CoordinatedShift {
  shiftId: string;
  day: string;
  start: string;
  end: string;
  post: string;
  min: number;
  max: number;
}

/** Counters only, over the shifts this coordinator may open. Never names or contacts. */
export interface CoverageSummary {
  shifts: number;
  understaffedShifts: number;
  missingPeople: number;
  assigned: number;
  present: number;
  late: number;
  absent: number;
  pending: number;
  expectedStaffing?: number;
  replacements?: number;
}

export interface NextShift {
  shift: CoordinatedShift;
  date: string | null;
  assigned: number;
  missing: number;
}

export interface CoordinatedEvent {
  eventId: string;
  title: string | null;
  allShifts: boolean;
  shiftIds: string[];
  startDate?: string | null;
  location?: string | null;
  planReady?: boolean;
  shiftCount?: number;
  nextShift?: NextShift | null;
  coverage?: CoverageSummary | null;
}

/** Translation key and params for the coordinator's scope on one event. */
export function scopeLabel(event: Pick<CoordinatedEvent, 'allShifts' | 'shiftIds'>): {
  key: string;
  params?: Record<string, number>;
} {
  if (event.allShifts) return { key: 'COORDINATOR.SCOPE.ALL' };
  const count = event.shiftIds.length;
  return count === 1
    ? { key: 'COORDINATOR.SCOPE.ONE' }
    : { key: 'COORDINATOR.SCOPE.MANY', params: { count } };
}

/** Formats a `YYYY-MM-DD` day in the reader's language without moving it across time zones. */
export function formatDay(iso: string | null | undefined, locale: string): string | null {
  const match = iso ? /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso) : null;
  if (!match) return null;
  const date = new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]));
  return date.toLocaleDateString(locale, { weekday: 'short', day: 'numeric', month: 'short' });
}

/**
 * Events the signed-in volunteer coordinates, with what is happening now: the next shift, how many
 * people are missing and how many checked in. Used on /coordinator and, with `embedded`, as the
 * "Coordinating" tab of My Shifts (which passes the list it already loaded as `preset`).
 */
@Component({
  selector: 'app-coordinator-events',
  standalone: true,
  imports: [RouterLink, MatIconModule, TranslatePipe],
  template: `
    <main class="coord-page" [class.embedded]="embedded()">
      @if (!embedded()) {
        <header class="coord-hero">
          <span class="eyebrow">{{ 'COORDINATOR.DASHBOARD.EYEBROW' | translate }}</span>
          <h1>{{ 'COORDINATOR.DASHBOARD.TITLE' | translate }}</h1>
          <p>{{ 'COORDINATOR.DASHBOARD.INTRO' | translate }}</p>
        </header>
      }

      @if (errorMessage()) {
        <div class="coord-banner" role="alert">
          <span>{{ 'COORDINATOR.DASHBOARD.ERROR' | translate }}</span>
          <button type="button" (click)="load()">{{ 'COORDINATOR.DASHBOARD.RETRY' | translate }}</button>
        </div>
      }

      @if (loading()) {
        <div class="coord-empty" aria-busy="true">{{ 'COORDINATOR.DASHBOARD.LOADING' | translate }}</div>
      } @else if (!errorMessage() && events().length === 0) {
        <section class="coord-empty">
          <mat-icon>how_to_reg</mat-icon>
          <h2>{{ 'COORDINATOR.DASHBOARD.EMPTY_TITLE' | translate }}</h2>
          <p>{{ 'COORDINATOR.DASHBOARD.EMPTY_BODY' | translate }}</p>
        </section>
      } @else {
        <ul class="coord-list">
          @for (ev of events(); track ev.eventId) {
            @let s = scope(ev);
            <li class="coord-card">
              <div class="coord-top">
                <div class="coord-title">
                  <h2>{{ ev.title?.trim() || ('COORDINATOR.DASHBOARD.UNTITLED' | translate) }}</h2>
                  <p class="coord-meta">
                    @if (day(ev.startDate); as d) {
                      <span><mat-icon>event</mat-icon>{{ d }}</span>
                    }
                    @if (ev.location) {
                      <span><mat-icon>place</mat-icon>{{ ev.location }}</span>
                    }
                  </p>
                </div>
                <span class="coord-scope">{{ s.key | translate: s.params }}</span>
              </div>

              @if (ev.planReady) {
                <dl class="coord-stats">
                  <div>
                    <dt>{{ 'COORDINATOR.DASHBOARD.MANAGED_SHIFTS' | translate }}</dt>
                    <dd>{{ ev.shiftCount ?? 0 }}</dd>
                  </div>
                  @if (ev.coverage; as c) {
                    <div>
                      <dt>{{ 'COORDINATOR.DASHBOARD.ATTENDANCE' | translate }}</dt>
                      <dd>
                        {{
                          'COORDINATOR.DASHBOARD.CHECKED_IN_OF'
                            | translate: { present: c.present + c.late, total: c.expectedStaffing ?? c.assigned }
                        }}
                      </dd>
                    </div>
                    <div class="coord-staffing" [class.warn]="c.understaffedShifts > 0">
                      <dt>{{ 'COORDINATOR.DASHBOARD.STAFFING_COVERAGE' | translate }}</dt>
                      <dd>
                        @if (c.understaffedShifts > 0) {
                          {{ 'COORDINATOR.DASHBOARD.UNDERSTAFFED' | translate: { count: c.understaffedShifts } }}
                          <small>{{ 'COORDINATOR.DASHBOARD.MISSING' | translate: { count: c.missingPeople } }}</small>
                        } @else {
                          {{ 'COORDINATOR.DASHBOARD.ALL_STAFFED' | translate }}
                        }
                      </dd>
                    </div>
                  }
                </dl>
                <div class="coord-next">
                  <span class="label">{{ 'COORDINATOR.DASHBOARD.NEXT' | translate }}</span>
                  @if (ev.nextShift; as n) {
                    <strong>
                      {{ day(n.date) ?? dayName(n.shift.day) }} · {{ n.shift.start }}–{{ n.shift.end }} ·
                      {{ n.shift.post }}
                    </strong>
                    @if (n.missing > 0) {
                      <span class="pill warn">{{ 'COORDINATOR.DASHBOARD.MISSING' | translate: { count: n.missing } }}</span>
                    }
                  } @else {
                    <span>{{ 'COORDINATOR.DASHBOARD.NONE_LEFT' | translate }}</span>
                  }
                </div>
              } @else {
                <p class="coord-muted">{{ 'COORDINATOR.DASHBOARD.NO_PLAN' | translate }}</p>
              }

              <a class="coord-open" [routerLink]="['/events', ev.eventId, 'check-in']">
                <mat-icon>how_to_reg</mat-icon>
                <span>{{ 'COORDINATOR.DASHBOARD.OPEN' | translate }}</span>
              </a>
            </li>
          }
        </ul>
      }
    </main>
  `,
  styles: `
    .coord-page {
      max-width: 860px;
      margin: 0 auto;
      padding: 2rem 1.25rem 4rem;
      color: var(--color-ink, #0b1641);
    }
    .coord-page.embedded {
      padding: 0;
      max-width: none;
    }
    .eyebrow {
      font-size: 0.75rem;
      font-weight: 700;
      letter-spacing: 0.06em;
      text-transform: uppercase;
      color: var(--color-blue, #0067cc);
    }
    h1 {
      margin: 0.3rem 0 0.4rem;
      font-size: 1.7rem;
    }
    .coord-hero p {
      margin: 0 0 1.4rem;
      color: var(--color-muted, #4b4c52);
    }
    .coord-list {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: 0.9rem;
    }
    .coord-card {
      display: grid;
      gap: 0.9rem;
      padding: 1.1rem 1.2rem;
      border: 1px solid var(--color-subtle-edge, #e0e0e1);
      border-radius: 14px;
      background: #fff;
    }
    .coord-top {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-start;
      justify-content: space-between;
      gap: 0.6rem;
    }
    .coord-title h2 {
      margin: 0 0 0.25rem;
      font-size: 1.15rem;
    }
    .coord-meta {
      display: flex;
      flex-wrap: wrap;
      gap: 0.3rem 1rem;
      margin: 0;
      font-size: 0.85rem;
      color: var(--color-muted, #4b4c52);
    }
    .coord-meta span {
      display: inline-flex;
      align-items: center;
      gap: 0.25rem;
    }
    .coord-meta mat-icon {
      font-size: 16px;
      width: 16px;
      height: 16px;
    }
    .coord-scope {
      padding: 0.2rem 0.6rem;
      border-radius: 999px;
      background: var(--color-blue-tint, #dcecfa);
      color: var(--color-blue-mid, #024589);
      font-size: 0.78rem;
      font-weight: 700;
      white-space: nowrap;
    }
    .coord-stats {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
      gap: 0.6rem;
      margin: 0;
    }
    .coord-stats > div {
      padding: 0.6rem 0.75rem;
      border-radius: 10px;
      background: var(--color-warm-canvas, #f5f7fa);
    }
    .coord-stats > div.warn {
      background: var(--color-warning-soft, #fffbeb);
      color: var(--color-warning, #b45309);
    }
    .coord-stats dt {
      font-size: 0.72rem;
      font-weight: 700;
      letter-spacing: 0.05em;
      text-transform: uppercase;
      opacity: 0.8;
    }
    .coord-stats dd {
      margin: 0.2rem 0 0;
      font-weight: 700;
      display: grid;
    }
    .coord-stats small {
      font-weight: 500;
      opacity: 0.8;
    }
    .coord-next {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.4rem 0.7rem;
      font-size: 0.92rem;
    }
    .coord-next .label {
      font-size: 0.72rem;
      font-weight: 700;
      letter-spacing: 0.05em;
      text-transform: uppercase;
      color: var(--color-muted, #4b4c52);
    }
    .pill.warn {
      padding: 0.15rem 0.55rem;
      border-radius: 999px;
      background: var(--color-warning-soft, #fffbeb);
      border: 1px solid var(--color-warning-border, #fcd34d);
      color: var(--color-warning, #b45309);
      font-size: 0.8rem;
      font-weight: 700;
    }
    .coord-muted {
      margin: 0;
      color: var(--color-muted, #4b4c52);
    }
    .coord-open {
      justify-self: start;
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
      min-height: 48px;
      padding: 0 1.1rem;
      border-radius: 10px;
      background: var(--color-blue, #0067cc);
      color: #fff;
      font-weight: 700;
      text-decoration: none;
    }
    .coord-empty {
      padding: 2rem 1rem;
      text-align: center;
      border: 1px dashed var(--color-subtle-edge, #e0e0e1);
      border-radius: 14px;
      color: var(--color-muted, #4b4c52);
    }
    .coord-banner {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 1rem;
      padding: 0.7rem 1rem;
      margin-bottom: 1rem;
      border-radius: 10px;
      background: var(--color-danger-soft, #fef2f2);
      color: var(--color-danger-hover, #b91c1c);
    }
    .coord-banner button {
      min-height: 44px;
      padding: 0 1rem;
      border-radius: 8px;
      border: 1px solid currentColor;
      background: #fff;
      color: inherit;
      font-weight: 700;
      cursor: pointer;
    }
    @media (max-width: 599px) {
      .coord-open {
        justify-self: stretch;
        justify-content: center;
      }
    }
  `,
})
export class CoordinatorEventsComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly i18n = inject(TranslationService);

  /** Inside another page: no page header, no own padding. */
  readonly embedded = input(false);
  /** A list the host already loaded; skips the request. */
  readonly preset = input<CoordinatedEvent[] | null>(null);

  readonly loading = signal(true);
  readonly errorMessage = signal<string | null>(null);
  readonly events = signal<CoordinatedEvent[]>([]);

  readonly scope = scopeLabel;

  ngOnInit(): void {
    const preset = this.preset();
    if (preset) {
      this.events.set(preset);
      this.loading.set(false);
      return;
    }
    void this.load();
  }

  day(iso: string | null | undefined): string | null {
    return formatDay(iso, this.i18n.currentLocale());
  }

  dayName(day: string): string {
    const key = `COORDINATOR.DAY.${day}`;
    const label = this.i18n.translate(key);
    return label === key ? day : label;
  }

  async load(): Promise<void> {
    this.loading.set(true);
    this.errorMessage.set(null);
    try {
      const data = await firstValueFrom(
        this.http.get<CoordinatedEvent[]>(`${environment.apiUrl}/v1/shifts/coordinated`),
      );
      this.events.set(data ?? []);
    } catch {
      this.errorMessage.set('error');
    } finally {
      this.loading.set(false);
    }
  }
}
