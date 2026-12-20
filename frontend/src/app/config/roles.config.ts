export const USER_ROLES = {
  VOLUNTEER: 'volunteer',
  NGO: 'ngo', // manages events, shifts, imports, and attendance
  MODERATOR: 'moderator', // reviews and approves event announcements
  ADMIN: 'admin',
} as const;

export type AppUserRole = typeof USER_ROLES[keyof typeof USER_ROLES];

/**
 * Roles permitted to create, edit, and moderate events
 */
export const EVENT_MANAGEMENT_ROLES: readonly AppUserRole[] = [
  USER_ROLES.NGO,
  USER_ROLES.MODERATOR,
  USER_ROLES.ADMIN,
] as const;
