import { Component, computed, input, output } from '@angular/core';
import { CommonModule, DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { TranslatePipe } from '../../../../../../common/pipes/translate-pipe';
import { ROUTE_HELPERS } from '../../../../../../config/routes.config';
import { GetEventsCreatedByCurrentUserQuery } from '../../../../../../core/graphql/services.private';
import { EventFileType, EventStatus } from '../../../../../../core/graphql/types';
import { environment } from '../../../../../../../environments/environment';

type NgoEvent = GetEventsCreatedByCurrentUserQuery['getEventsCreatedByCurrentUser'][number];

@Component({
  selector: 'app-ngo-event-card',
  standalone: true,
  imports: [CommonModule, DatePipe, RouterLink, MatIconModule, TranslatePipe],
  templateUrl: './ngo-event-card.component.html',
  styleUrl: './ngo-event-card.component.scss',
})
export class NgoEventCardComponent {
  readonly event = input.required<NgoEvent>();

  readonly edit = output<string>();
  readonly preview = output<NgoEvent>();
  readonly trash = output<string>();
  readonly recover = output<string>();
  readonly deleteForever = output<string>();

  readonly isTrashed = computed(() => this.event().status === EventStatus.Draft);
  readonly isPending = computed(() => this.event().status === EventStatus.PendingApproval);
  readonly isRejected = computed(() => this.event().status === EventStatus.Rejected);

  readonly daysUntilAutoDelete = computed(() => {
    const raw = (this.event() as { lastModifiedAt?: string | null; createdAt?: string | null }).lastModifiedAt
      ?? (this.event() as { createdAt?: string | null }).createdAt;
    if (!raw) return 30;
    const elapsedDays = Math.floor((Date.now() - new Date(raw).getTime()) / (1000 * 60 * 60 * 24));
    return Math.max(0, 30 - elapsedDays);
  });

  readonly isCompleted = computed(() => {
    const end = this.event().details.endTime;
    if (!end) return false;
    return new Date(end) < new Date();
  });

  readonly volunteersUrl = computed(() => ROUTE_HELPERS.eventVolunteers(this.event().id));
  readonly importUrl = computed(() => ROUTE_HELPERS.eventImport(this.event().id));

  readonly imageUrl = computed(() => {
    const cover = this.event().files?.find((f) => f.type === EventFileType.Cover);
    return cover?.id
      ? `${environment.apiUrl}/v1/files/${cover.id}/content`
      : 'https://images.unsplash.com/photo-1559027615-cd4628902d4a?auto=format&fit=crop&w=800&q=80';
  });

  onEdit(e: Event): void {
    e.stopPropagation();
    this.edit.emit(this.event().id);
  }

  onPreview(): void {
    this.preview.emit(this.event());
  }

  onTrash(e: Event): void {
    e.stopPropagation();
    this.trash.emit(this.event().id);
  }

  onRecover(e: Event): void {
    e.stopPropagation();
    this.recover.emit(this.event().id);
  }

  onDeleteForever(e: Event): void {
    e.stopPropagation();
    this.deleteForever.emit(this.event().id);
  }
}
