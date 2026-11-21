export function getHumanErrorMessage(code?: string, fallback = 'An unexpected error occurred.'): string {
  if (!code) return fallback;

  switch (code) {
    case 'URL_BLOCKED':
      return 'This URL is private, blocked by SSRF policy, or cannot be resolved.';
    case 'LIMIT_EXCEEDED':
      return 'Workspace limit reached. Upgrade or remove items to add more.';
    case 'SCAN_COOLDOWN':
      return 'Scan cooldown in effect. Please wait 60 seconds before scanning this URL again.';
    case 'STALE_EVENT':
      return 'This change event has already been reviewed or the baseline snapshot has moved.';
    case 'RATE_LIMITED':
      return 'Too many requests. Please wait a moment before trying again.';
    case 'INVALID_CREDENTIALS':
      return 'Invalid email or password.';
    case 'ACCOUNT_LOCKED':
      return 'Account temporarily locked due to consecutive failed logins. Try again in 15 minutes.';
    case 'CANNOT_DELETE_LAST_ADMIN':
      return 'Cannot delete the last admin account in this workspace.';
    case 'CANNOT_DELETE_SELF':
      return 'You cannot delete your own account.';
    case 'FORBIDDEN':
      return 'You do not have permission to perform this action.';
    case 'NOT_FOUND':
      return 'The requested resource was not found.';
    default:
      return fallback;
  }
}
