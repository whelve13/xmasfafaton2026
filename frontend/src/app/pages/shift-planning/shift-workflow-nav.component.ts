import { Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '../../common/pipes/translate-pipe';

export type ShiftWorkflowStep = 'import' | 'shifts' | 'check-in';

@Component({
  selector: 'app-shift-workflow-nav',
  standalone: true,
  imports: [RouterLink, TranslatePipe],
  template: `
    @if (eventId()) {
      <nav class="workflow-nav" aria-label="Event shift workflow">
        <a
          class="workflow-tab"
          [class.active]="active() === 'import'"
          [attr.aria-current]="active() === 'import' ? 'page' : null"
          [routerLink]="['/events', eventId(), 'shifts', 'import']"
        >
          {{ 'SHIFT_UI.TAB_IMPORT' | translate }}
        </a>
        <a
          class="workflow-tab"
          [class.active]="active() === 'shifts'"
          [attr.aria-current]="active() === 'shifts' ? 'page' : null"
          [routerLink]="['/events', eventId(), 'shifts']"
        >
          {{ 'SHIFT_UI.TAB_SHIFTS' | translate }}
        </a>
        <a
          class="workflow-tab"
          [class.active]="active() === 'check-in'"
          [attr.aria-current]="active() === 'check-in' ? 'page' : null"
          [routerLink]="['/events', eventId(), 'check-in']"
        >
          {{ 'SHIFT_UI.TAB_CHECK_IN' | translate }}
        </a>
      </nav>
    }
  `,
  styles: `
    .workflow-nav {
      display: inline-flex;
      flex-wrap: wrap;
      gap: 0.35rem;
      padding: 0.35rem;
      margin-bottom: 1.5rem;
      background: var(--color-warm-canvas, #f5f7fa);
      border: 1px solid var(--color-subtle-edge, #e0e0e1);
      border-radius: 12px;
    }

    .workflow-tab {
      display: inline-flex;
      align-items: center;
      min-height: 40px;
      padding: 0.45rem 1.05rem;
      border-radius: 9px;
      font-size: 0.88rem;
      font-weight: 700;
      color: var(--color-muted, #4b4c52);
      text-decoration: none;
      transition: background 0.15s ease, color 0.15s ease, box-shadow 0.15s ease;

      &:hover {
        color: var(--color-ink, #0b1641);
        background: rgba(255, 255, 255, 0.85);
      }

      &.active {
        background: var(--color-blue, #0067cc);
        color: #ffffff;
        box-shadow: 0 3px 10px rgba(0, 103, 204, 0.24);
      }
    }

    @media (max-width: 480px) {
      .workflow-nav {
        display: flex;
        flex-wrap: nowrap;
        overflow-x: auto;
        gap: 0.2rem;
      }

      .workflow-tab {
        flex: 1 0 auto;
        justify-content: center;
        padding: 0.45rem 0.6rem;
        font-size: 0.8rem;
        white-space: nowrap;
      }
    }
  `,
})
export class ShiftWorkflowNavComponent {
  readonly eventId = input.required<string>();
  readonly active = input.required<ShiftWorkflowStep>();
}
