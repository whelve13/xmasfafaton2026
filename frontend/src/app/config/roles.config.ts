export const USER_ROLES = {
  VOLUNTEER: 'volunteer',
  NGO: 'ngo', //manages the actual event page
  MODERATOR: 'moderator', // supposed employee that makes sure the site and event announcements are all fine
  ADMIN: 'admin', // not used for anything right now
  COORDINATOR: 'coordinator', // manages absences and shifts
} as const;

export type AppUserRole = typeof USER_ROLES[keyof typeof USER_ROLES];

/**
 * Roles permitted to create, edit, and moderate events
 */
export const EVENT_MANAGEMENT_ROLES: readonly AppUserRole[] = [
  USER_ROLES.NGO,
  USER_ROLES.MODERATOR,
] as const;
