import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { finalize } from 'rxjs';
import { GetEventByIdGQL } from '../../../core/graphql/services.private';
import { AccessPanelComponent } from '../organizer-console/access-panel';
import { OrganizerConsoleService } from '../organizer-console/organizer-console.service';
import { ShiftEditorComponent } from '../organizer-console/shift-editor';
import { PublishPanelComponent } from '../publish-panel/publish-panel';
import { TranslatePipe } from '../../../common/pipes/translate-pipe';
import { ShiftWorkflowNavComponent } from '../shift-workflow-nav.component';
import {
  computePreferenceMatchRate,
  computeShirtSummary,
  extractSmartTags,
  matchPreference,
  SmartTag,
  SmartTagId,
} from './organizer-insights';
import {
  AiPlanResult,
  ApiErrorBody,
  Candidate,
  PersonRecord,
  PlanView,
  Seat,
  ShiftPlanService,
  ShiftView,
} from './shift-plan.service';

export type ShiftFilter = 'all' | 'shortage' | 'covered';

interface MoveDraft {
  shiftId: string;
  personId: string;
  personName: string;
  targetShiftId: string;
}

const CANDIDATE_PREVIEW_LIMIT = 8;

@Component({
  selector: 'app-shifts',
  standalone: true,
  imports: [
    ShiftWorkflowNavComponent,
    TranslatePipe,
    PublishPanelComponent,
    ShiftEditorComponent,
    AccessPanelComponent,
  ],
  templateUrl: './shifts.html',
  styleUrl: './shifts.scss',
})
export class ShiftsComponent {
  private readonly api = inject(ShiftPlanService);
  private readonly console = inject(OrganizerConsoleService);
  private readonly eventQuery = this.injectEventQuery();
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);

  readonly eventId = signal('');
  readonly eventTitle = signal('');
  readonly plan = signal<PlanView | null>(null);
  readonly people = signal<PersonRecord[]>([]);
  readonly exportingHours = signal(false);

  readonly loading = signal(false);
  readonly reloading = signal(false);
  readonly mutating = signal(false);
  readonly activeAction = signal<string | null>(null);

  readonly conflictBanner = signal('');
  readonly errorBanner = signal('');
  readonly statusMessage = signal('');
  readonly noPlan = signal(false);
  readonly shiftErrors = signal<Readonly<Record<string, string>>>({});

  readonly keepManual = signal(true);
  readonly fillOptional = signal(true);
  readonly filter = signal<ShiftFilter>('all');
  readonly dayFilter = signal<string>('all');
  readonly search = signal('');
  readonly shirtScope = signal<'all' | 'assigned'>('all');
  readonly activeTagFilter = signal<SmartTagId | 'minor' | null>(null);

  readonly aiPrompt = signal('');
  readonly aiResult = signal<AiPlanResult | null>(null);
  readonly aiError = signal('');
  readonly isAiRunning = computed(() => this.activeAction() === 'ai-assist');

  readonly moveDraft = signal<MoveDraft | null>(null);
  readonly selectedPeople = signal<Readonly<Partial<Record<string, string>>>>({});
  readonly expandedCandidates = signal<ReadonlySet<string>>(new Set());

  readonly isBusy = computed(() => this.loading() || this.mutating());
  readonly isGenerating = computed(() => this.activeAction() === 'generate');

  readonly totalShifts = computed(() => this.plan()?.summary.shifts ?? 0);
  readonly understaffedCount = computed(() => this.plan()?.summary.uncovered.length ?? 0);
  readonly coveredCount = computed(() => Math.max(0, this.totalShifts() - this.understaffedCount()));
  readonly missingSeatsCount = computed(() => this.plan()?.summary.missingSeats ?? 0);
  readonly assignedSeatsCount = computed(() => this.plan()?.summary.assignedSeats ?? 0);
  readonly requiredSeatsCount = computed(() => this.plan()?.summary.requiredSeats ?? 0);
  readonly minSeatsCount = computed(() =>
    (this.plan()?.shifts ?? []).reduce((sum, sv) => sum + sv.shift.min, 0),
  );
  readonly maxSeatsCount = computed(() =>
    (this.plan()?.shifts ?? []).reduce((sum, sv) => sum + sv.shift.max, 0),
  );
  readonly requiredFilledCount = computed(() =>
    (this.plan()?.shifts ?? []).reduce((sum, sv) => sum + Math.min(sv.volunteers.length, sv.shift.min), 0),
  );
  readonly totalAssignedCount = computed(() =>
    (this.plan()?.shifts ?? []).reduce((sum, sv) => sum + sv.volunteers.length, 0),
  );
  readonly availableDays = computed(() => {
    const days = new Set<string>();
    for (const sv of this.plan()?.shifts ?? []) {
      if (sv.shift.day) days.add(sv.shift.day);
    }
    return Array.from(days);
  });
  readonly unassignedCount = computed(() => this.plan()?.unassigned.length ?? 0);

  readonly shiftList = computed(() => (this.plan()?.shifts ?? []).map((sv) => sv.shift));

  readonly peopleById = computed(() => {
    const map = new Map<string, PersonRecord>();
    for (const p of this.people()) {
      map.set(p.personId, p);
    }
    return map;
  });

  readonly preferenceMatch = computed(() =>
    computePreferenceMatchRate(this.plan()?.shifts ?? [], this.peopleById())
  );

  readonly shirtSummary = computed(() => {
    const all = this.people();
    if (this.shirtScope() === 'all') {
      return computeShirtSummary(all);
    }
    const assignedIds = new Set(
      (this.plan()?.shifts ?? []).flatMap((sv) => sv.volunteers.map((v) => v.personId))
    );
    return computeShirtSummary(all.filter((p) => assignedIds.has(p.personId)));
  });

  readonly shirtTotalCount = computed(() =>
    this.shirtSummary().reduce((sum, b) => sum + b.count, 0)
  );

  tagsForPerson(personId: string): SmartTag[] {
    return extractSmartTags(this.peopleById().get(personId));
  }

  preferenceFor(personId: string, shiftPost: string): 'MATCHED' | 'NEUTRAL' | 'MISMATCHED' {
    return matchPreference(this.peopleById().get(personId)?.preferredPost, shiftPost);
  }

  preferredPostOf(personId: string): string | null {
    return this.peopleById().get(personId)?.preferredPost ?? null;
  }

  toggleTagFilter(tag: SmartTagId | 'minor'): void {
    this.activeTagFilter.set(this.activeTagFilter() === tag ? null : tag);
  }

  readonly filteredShifts = computed(() => {
    const current = this.plan();
    if (!current) return [];

    const query = this.search().trim().toLowerCase();
    const activeFilter = this.filter();
    const activeDay = this.dayFilter();
    const tagFilter = this.activeTagFilter();

    return current.shifts.filter((sv) => {
      if (activeDay !== 'all' && sv.shift.day !== activeDay) return false;
      if (activeFilter === 'shortage' && sv.covered) return false;
      if (activeFilter === 'covered' && !sv.covered) return false;

      if (tagFilter) {
        const peopleIds = [
          ...sv.volunteers.map((v) => v.personId),
          ...sv.candidates.map((c) => c.personId),
        ];
        const hasTag = peopleIds.some((pid) => {
          const tags = this.tagsForPerson(pid);
          if (tagFilter === 'minor') {
            return tags.some((t) => t.id === 'minor-consent' || t.id === 'minor-no-consent');
          }
          return tags.some((t) => t.id === tagFilter);
        });
        if (!hasTag) return false;
      }

      if (!query) return true;

      return (
        sv.shift.post.toLowerCase().includes(query) ||
        sv.shift.shiftId.toLowerCase().includes(query) ||
        sv.shift.day.toLowerCase().includes(query) ||
        sv.volunteers.some((v) => v.name.toLowerCase().includes(query)) ||
        sv.candidates.some((c) => c.name.toLowerCase().includes(query))
      );
    });
  });

  readonly otherPeopleByShift = computed(() => {
    const current = this.plan();
    const allPeople = [...this.people()].sort(
      (a, b) =>
        a.displayName.localeCompare(b.displayName) || a.personId.localeCompare(b.personId),
    );
    const map: Record<string, Candidate[]> = {};
    if (!current) return map;

    for (const sv of current.shifts) {
      const seatedIds = new Set(sv.volunteers.map((v) => v.personId));
      const candidateIds = new Set(sv.candidates.map((c) => c.personId));
      map[sv.shift.shiftId] = allPeople
        .filter((p) => !seatedIds.has(p.personId) && !candidateIds.has(p.personId))
        .map((p) => ({ personId: p.personId, name: p.displayName }));
    }
    return map;
  });

  constructor() {
    this.route.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      const id = params.get('id')?.trim() ?? '';
      if (!id) {
        this.eventId.set('');
        this.plan.set(null);
        this.errorBanner.set('Missing event identifier in the URL.');
        return;
      }
      if (id !== this.eventId()) {
        this.eventId.set(id);
        this.resetTransientState();
        this.loadEventTitle(id);
        this.loadInitialData();
      }
    });
  }

  /** The title is a nicety: without Apollo (unit tests) the page falls back to the id. */
  private injectEventQuery(): GetEventByIdGQL | null {
    try {
      return inject(GetEventByIdGQL);
    } catch {
      return null;
    }
  }

  private loadEventTitle(id: string): void {
    this.eventTitle.set('');
    this.eventQuery
      ?.fetch({ variables: { id } })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => this.eventTitle.set(res.data?.getEventById?.details.title ?? ''),
        error: () => this.eventTitle.set(''),
      });
  }

  private resetTransientState(): void {
    this.conflictBanner.set('');
    this.errorBanner.set('');
    this.statusMessage.set('');
    this.noPlan.set(false);
    this.shiftErrors.set({});
    this.moveDraft.set(null);
    this.selectedPeople.set({});
    this.expandedCandidates.set(new Set());
  }

  loadInitialData(): void {
    const id = this.eventId();
    if (!id) return;

    this.loading.set(true);
    this.errorBanner.set('');
    this.noPlan.set(false);

    this.api
      .getPlan(id)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (view) => {
          this.plan.set(view);
          this.noPlan.set(false);
          this.loadPeople(id);
        },
        error: (err: unknown) => {
          this.handleLoadError(err);
        },
      });
  }

  refresh(): void {
    if (this.isBusy() || !this.eventId()) return;
    this.conflictBanner.set('');
    this.errorBanner.set('');
    this.statusMessage.set('');
    this.shiftErrors.set({});
    this.moveDraft.set(null);
    this.loadInitialData();
  }

  private loadPeople(eventId: string): void {
    this.api
      .getPeople(eventId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (list) => {
          this.people.set(list);
        },
        error: () => {
          // Non-blocking: candidate 1-click chips come directly from GET /plan.
        },
      });
  }

  private reloadPlanAfterConflict(): void {
    const id = this.eventId();
    if (!id) return;

    this.reloading.set(true);
    this.moveDraft.set(null);
    this.api
      .getPlan(id)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.reloading.set(false)),
      )
      .subscribe({
        next: (view) => {
          this.plan.set(view);
        },
        error: (err: unknown) => {
          const parsed = this.extractError(err);
          this.errorBanner.set(`Could not reload the latest plan: ${parsed.message}`);
        },
      });
  }

  autoAssign(): void {
    const id = this.eventId();
    const current = this.plan();
    if (!id || !current || this.isBusy()) return;

    this.beginMutation('generate');
    this.api
      .generatePlan(id, {
        keepManual: this.keepManual(),
        fillOptional: this.fillOptional(),
        expectedVersion: current.version,
      })
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.endMutation()),
      )
      .subscribe({
        next: (updated) => {
          this.plan.set(updated);
          this.moveDraft.set(null);
          const missing = updated.summary.missingSeats;
          this.statusMessage.set(
            missing === 0
              ? `Shifts auto-assigned (${updated.summary.assignedSeats} seats filled, no shortages).`
              : `Shifts auto-assigned (${updated.summary.assignedSeats} seats filled, ${missing} missing ${missing === 1 ? 'seat remains' : 'seats remain'}).`,
          );
        },
        error: (err: unknown) => this.handleMutationError(err),
      });
  }

  setAiPrompt(event: Event): void {
    this.aiPrompt.set((event.target as HTMLTextAreaElement).value);
  }

  useAiPreset(preset: string): void {
    this.aiPrompt.set(preset);
    this.aiError.set('');
  }

  runAiPlanner(): void {
    const id = this.eventId();
    const prompt = this.aiPrompt().trim();
    if (!id || !prompt || this.isBusy()) return;

    const current = this.plan();
    this.aiError.set('');
    this.beginMutation('ai-assist');
    this.api
      .aiAssist(id, {
        prompt,
        expectedVersion: current?.version,
      })
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.endMutation()),
      )
      .subscribe({
        next: (result) => {
          this.aiResult.set(result);
          this.plan.set(result.plan);
          this.noPlan.set(false);
          this.moveDraft.set(null);
          if (this.people().length === 0) {
            this.loadPeople(id);
          }
          this.statusMessage.set(result.summary);
        },
        error: (err: unknown) => {
          const parsed = this.extractError(err);
          if (parsed.status === 409) {
            this.handleMutationError(err);
            return;
          }
          this.aiError.set(parsed.message);
        },
      });
  }

  dismissAiResult(): void {
    this.aiResult.set(null);
  }

  assignVolunteer(shiftId: string, personId: string, personName?: string): void {
    const id = this.eventId();
    const current = this.plan();
    if (!id || !current || !personId || this.isBusy()) return;

    this.beginMutation(`assign:${shiftId}:${personId}`, shiftId);
    this.api
      .assign(id, {
        shiftId,
        personId,
        expectedVersion: current.version,
      })
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.endMutation()),
      )
      .subscribe({
        next: (updated) => {
          this.plan.set(updated);
          this.clearSelectedPerson(shiftId);
          this.statusMessage.set(
            personName
              ? `Assigned ${personName} to ${this.shiftLabel(updated, shiftId)}.`
              : `Assigned volunteer to ${this.shiftLabel(updated, shiftId)}.`,
          );
        },
        error: (err: unknown) => this.handleMutationError(err, shiftId),
      });
  }

  assignSelected(shiftId: string): void {
    const personId = this.selectedPeople()[shiftId];
    if (!personId) return;
    const person = this.people().find((p) => p.personId === personId);
    const candidate = this.plan()
      ?.shifts.find((s) => s.shift.shiftId === shiftId)
      ?.candidates.find((c) => c.personId === personId);
    this.assignVolunteer(shiftId, personId, candidate?.name ?? person?.displayName);
  }

  unassignVolunteer(shiftId: string, seat: Seat): void {
    const id = this.eventId();
    const current = this.plan();
    if (!id || !current || this.isBusy() || seat.attendanceRecorded) return;

    this.beginMutation(`unassign:${shiftId}:${seat.personId}`, shiftId);
    this.api
      .unassign(id, shiftId, seat.personId, current.version)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.endMutation()),
      )
      .subscribe({
        next: (updated) => {
          this.plan.set(updated);
          if (
            this.moveDraft()?.shiftId === shiftId &&
            this.moveDraft()?.personId === seat.personId
          ) {
            this.moveDraft.set(null);
          }
          this.statusMessage.set(
            `Removed ${seat.name} from ${this.shiftLabel(updated, shiftId)}.`,
          );
        },
        error: (err: unknown) => this.handleMutationError(err, shiftId),
      });
  }

  startMove(shiftId: string, seat: Seat): void {
    if (this.isBusy() || seat.attendanceRecorded) return;
    const destinations = this.destinationShifts(shiftId);
    if (destinations.length === 0) return;

    this.clearShiftError(shiftId);
    this.moveDraft.set({
      shiftId,
      personId: seat.personId,
      personName: seat.name,
      targetShiftId: destinations[0].shift.shiftId,
    });
  }

  updateMoveTarget(targetShiftId: string): void {
    const draft = this.moveDraft();
    if (!draft) return;
    this.moveDraft.set({ ...draft, targetShiftId });
  }

  cancelMove(): void {
    this.moveDraft.set(null);
  }

  confirmMove(): void {
    const id = this.eventId();
    const current = this.plan();
    const draft = this.moveDraft();
    if (!id || !current || !draft || !draft.targetShiftId || this.isBusy()) return;

    this.beginMutation(`move:${draft.shiftId}:${draft.personId}`, draft.shiftId);
    this.api
      .move(id, {
        personId: draft.personId,
        fromShiftId: draft.shiftId,
        toShiftId: draft.targetShiftId,
        expectedVersion: current.version,
      })
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.endMutation()),
      )
      .subscribe({
        next: (updated) => {
          this.plan.set(updated);
          this.moveDraft.set(null);
          this.statusMessage.set(
            `Moved ${draft.personName} to ${this.shiftLabel(updated, draft.targetShiftId)}.`,
          );
        },
        error: (err: unknown) => this.handleMutationError(err, draft.shiftId),
      });
  }

  setSelectedPerson(shiftId: string, personId: string): void {
    this.selectedPeople.update((prev) => ({ ...prev, [shiftId]: personId }));
    this.clearShiftError(shiftId);
  }

  private clearSelectedPerson(shiftId: string): void {
    this.selectedPeople.update((prev) => {
      if (!(shiftId in prev)) return prev;
      const next = { ...prev };
      delete next[shiftId];
      return next;
    });
  }

  destinationShifts(fromShiftId: string): ShiftView[] {
    return (this.plan()?.shifts ?? []).filter((sv) => sv.shift.shiftId !== fromShiftId);
  }

  isMoving(shiftId: string, personId: string): boolean {
    const draft = this.moveDraft();
    return draft?.shiftId === shiftId && draft?.personId === personId;
  }

  visibleCandidates(sv: ShiftView): Candidate[] {
    if (this.expandedCandidates().has(sv.shift.shiftId)) {
      return sv.candidates;
    }
    return sv.candidates.slice(0, CANDIDATE_PREVIEW_LIMIT);
  }

  hiddenCandidateCount(sv: ShiftView): number {
    if (this.expandedCandidates().has(sv.shift.shiftId)) return 0;
    return Math.max(0, sv.candidates.length - CANDIDATE_PREVIEW_LIMIT);
  }

  toggleCandidates(shiftId: string): void {
    this.expandedCandidates.update((prev) => {
      const next = new Set(prev);
      if (next.has(shiftId)) {
        next.delete(shiftId);
      } else {
        next.add(shiftId);
      }
      return next;
    });
  }

  isCandidatesExpanded(shiftId: string): boolean {
    return this.expandedCandidates().has(shiftId);
  }

  coverageRatio(sv: ShiftView): string {
    const range = sv.shift.min === sv.shift.max ? `${sv.shift.min}` : `${sv.shift.min}–${sv.shift.max}`;
    return `${sv.assigned} / ${range}`;
  }

  shiftStatus(sv: ShiftView): 'shortage' | 'covered' | 'full' {
    if (sv.assigned < sv.shift.min) return 'shortage';
    if (sv.assigned >= sv.shift.max) return 'full';
    return 'covered';
  }

  otherPeople(shiftId: string): Candidate[] {
    return this.otherPeopleByShift()[shiftId] ?? [];
  }

  shiftError(shiftId: string): string {
    return this.shiftErrors()[shiftId] ?? '';
  }

  clearShiftError(shiftId: string): void {
    this.shiftErrors.update((prev) => {
      if (!(shiftId in prev)) return prev;
      const next = { ...prev };
      delete next[shiftId];
      return next;
    });
  }

  setFilter(next: ShiftFilter): void {
    this.filter.set(next);
  }

  onSearchInput(event: Event): void {
    const target = event.target as HTMLInputElement;
    this.search.set(target.value);
  }

  toggleKeepManual(event: Event): void {
    const target = event.target as HTMLInputElement;
    this.keepManual.set(target.checked);
  }

  toggleFillOptional(event: Event): void {
    const target = event.target as HTMLInputElement;
    this.fillOptional.set(target.checked);
  }

  dismissConflict(): void {
    this.conflictBanner.set('');
  }

  dismissError(): void {
    this.errorBanner.set('');
  }

  dismissStatus(): void {
    this.statusMessage.set('');
  }

  private beginMutation(action: string, shiftId?: string): void {
    this.mutating.set(true);
    this.activeAction.set(action);
    this.conflictBanner.set('');
    this.errorBanner.set('');
    this.statusMessage.set('');
    if (shiftId) {
      this.clearShiftError(shiftId);
    }
  }

  private endMutation(): void {
    this.mutating.set(false);
    this.activeAction.set(null);
  }

  private handleLoadError(err: unknown): void {
    const { status, code, message } = this.extractError(err);
    if (status === 404 && code === 'NO_PLAN') {
      this.plan.set(null);
      this.noPlan.set(true);
      this.errorBanner.set('');
      return;
    }
    this.errorBanner.set(message);
  }

  private handleMutationError(err: unknown, shiftId?: string): void {
    const { status, code, message } = this.extractError(err);

    if (status === 409) {
      const stale = code === 'STALE_PLAN' || code === 'STALE_REVISION';
      this.conflictBanner.set(
        stale
          ? `${message} Reloading the latest plan automatically.`
          : `Conflict: ${message} The latest plan has been reloaded.`,
      );
      if (shiftId && !stale) {
        this.shiftErrors.update((prev) => ({ ...prev, [shiftId]: message }));
      }
      this.reloadPlanAfterConflict();
      return;
    }

    if (status === 400 || status === 422) {
      if (shiftId) {
        this.shiftErrors.update((prev) => ({ ...prev, [shiftId]: message }));
      } else {
        this.errorBanner.set(message);
      }
      return;
    }

    if (shiftId) {
      this.shiftErrors.update((prev) => ({ ...prev, [shiftId]: message }));
    }
    this.errorBanner.set(message);
  }

  private extractError(err: unknown): { status: number; code?: string; message: string } {
    if (err instanceof HttpErrorResponse) {
      const body = err.error as ApiErrorBody | string | null | undefined;
      if (body && typeof body === 'object' && typeof body.message === 'string' && body.message.trim()) {
        return { status: err.status, code: body.code, message: body.message.trim() };
      }
      if (typeof body === 'string' && body.trim()) {
        return { status: err.status, message: body.trim() };
      }
      return {
        status: err.status,
        message: err.message || 'An unexpected request error occurred.',
      };
    }
    return { status: 0, message: 'An unexpected error occurred. Please try again.' };
  }

  /** The shift editor answers with the fresh plan, so the page never shows stale seats. */
  onPlanChanged(updated: PlanView): void {
    this.plan.set(updated);
    this.moveDraft.set(null);
    this.conflictBanner.set('');
  }

  exportHours(): void {
    const id = this.eventId();
    if (!id || this.exportingHours()) return;
    this.exportingHours.set(true);
    this.console
      .hoursCsv(id)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.exportingHours.set(false)),
      )
      .subscribe({
        next: (blob) => {
          const url = URL.createObjectURL(blob);
          const anchor = document.createElement('a');
          anchor.href = url;
          anchor.download = `hours-${id}.csv`;
          anchor.click();
          URL.revokeObjectURL(url);
        },
        error: (err: unknown) => this.errorBanner.set(this.extractError(err).message),
      });
  }

  private shiftLabel(view: PlanView, shiftId: string): string {
    const match = view.shifts.find((sv) => sv.shift.shiftId === shiftId);
    return match ? `${match.shift.post} (${match.shift.shiftId})` : shiftId;
  }
}
