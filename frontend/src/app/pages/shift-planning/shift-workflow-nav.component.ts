import { Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '../../common/pipes/translate-pipe';

export type ShiftWorkflowStep = 'volunteers' | 'import' | 'shifts' | 'check-in';

@Component({
  selector: 'app-shift-workflow-nav',
  standalone: true,
  imports: [RouterLink, TranslatePipe],
  template: `
    @if (eventId()) {
      <nav class="workflow-bar" [attr.aria-label]="'SHIFT_UI.WORKFLOW_ARIA' | translate">
        <a class="workflow-back" routerLink="/administrare-eveniment">
          ← {{ 'NAV.MANAGE_PROJECTS_NGO' | translate }}
        </a>
        <div class="workflow-nav">
          <a
            class="workflow-tab"
            [class.active]="active() === 'volunteers'"
            [attr.aria-current]="active() === 'volunteers' ? 'page' : null"
            [routerLink]="['/events', eventId(), 'volunteers']"
          >
            {{ 'SHIFT_UI.VOLUNTEERS' | translate }}
          </a>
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
        </div>
      </nav>
    }
  `,
  styles: `
    .workflow-bar {
      position: sticky;
      top: 0;
      z-index: 20;
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 0.75rem;
      padding: 0.55rem 0.75rem;
      margin-bottom: 1.25rem;
      background: rgba(255, 255, 255, 0.96);
      backdrop-filter: blur(8px);
      border: 1px solid var(--border-color, #e0e0e1);
      border-radius: 8px;
    }

    .workflow-back {
      display: inline-flex;
      align-items: center;
      gap: 0.25rem;
      min-height: 36px;
      padding: 0 0.65rem;
      border-radius: 6px;
      font-family: var(--font-family-base, 'Inter', sans-serif);
      font-size: 0.84rem;
      font-weight: 600;
      color: var(--text-primary, #0b1641);
      text-decoration: none;
      white-space: nowrap;
      transition: background-color 0.15s ease, color 0.15s ease;

      &:hover {
        background: var(--surface-subtle, #f5f7fa);
        color: var(--primary-color, #0067cc);
      }
    }

    .workflow-nav {
      display: inline-flex;
      flex-wrap: wrap;
      gap: 0.25rem;
    }

    .workflow-tab {
      display: inline-flex;
      align-items: center;
      min-height: 36px;
      padding: 0 0.9rem;
      border-radius: 6px;
      font-family: var(--font-family-base, 'Inter', sans-serif);
      font-size: 0.84rem;
      font-weight: 600;
      color: var(--text-muted, #4b4c52);
      text-decoration: none;
      white-space: nowrap;
      transition: background-color 0.15s ease, color 0.15s ease;

      &:hover {
        color: var(--text-primary, #0b1641);
        background: var(--surface-subtle, #f5f7fa);
      }

      &.active {
        background: var(--primary-color, #0067cc);
        color: #ffffff;
      }
    }

    @media (max-width: 640px) {
      .workflow-bar {
        flex-direction: column;
        align-items: stretch;
        gap: 0.5rem;
      }

      .workflow-nav {
        display: flex;
        flex-wrap: nowrap;
        overflow-x: auto;
        -webkit-overflow-scrolling: touch;
        gap: 0.2rem;
      }

      .workflow-tab {
        flex: 0 0 auto;
        justify-content: center;
        padding: 0.4rem 0.7rem;
        font-size: 0.8rem;
      }
    }
  `,
})
export class ShiftWorkflowNavComponent {
  readonly eventId = input.required<string>();
  readonly active = input.required<ShiftWorkflowStep>();
}
