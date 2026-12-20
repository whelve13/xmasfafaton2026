import { Component, computed, inject, input, output } from '@angular/core';
import { MatIcon } from '@angular/material/icon';

import { TranslatePipe } from '../../../common/pipes/translate-pipe';
import { AuthService } from '../../../service/auth.service';
import { PublicProfileResponse } from '../../../service/public-profile.service';

@Component({
  selector: 'app-profile-overview',
  standalone: true,
  imports: [MatIcon, TranslatePipe],
  templateUrl: './profile-overview.html',
  styleUrl: './profile-overview.scss',
})
export class ProfileOverview {
  private readonly authService = inject(AuthService);

  readonly publicProfile = input<PublicProfileResponse | null>(null);
  readonly isOwnProfile = input<boolean>(true);
  readonly isEditingPersonalDetails = input<boolean>(false);
  readonly isEditingSettings = input<boolean>(false);
  readonly copiedProfileLink = input<boolean>(false);

  readonly editPersonalDetails = output<void>();
  readonly editSettings = output<void>();
  readonly copyProfileLink = output<void>();

  readonly displayUser = computed(() => {
    if (this.isOwnProfile()) {
      const u = this.authService.currentUser();
      if (!u) return null;
      return {
        firstName: u.firstName,
        lastName: u.lastName,
        role: String(u.role),
        primaryCategory: u.eventCategoryPreferences?.[0] ? String(u.eventCategoryPreferences[0]) : null,
        biography: u.biography ?? null,
        email: u.email,
        phoneNumber: u.phoneNumber ?? null,
      };
    }

    const p = this.publicProfile();
    if (!p) return null;
    return {
      firstName: p.firstName,
      lastName: p.lastName,
      role: p.role,
      primaryCategory: p.primaryCategory,
      biography: p.biography,
      email: null,
      phoneNumber: null,
    };
  });

  onEditPersonalDetails(): void {
    this.editPersonalDetails.emit();
  }

  onEditSettings(): void {
    this.editSettings.emit();
  }

  onCopyProfileLink(): void {
    this.copyProfileLink.emit();
  }
}
