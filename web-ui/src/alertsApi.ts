import { get, type Alert } from './api.ts';

export async function loadAlerts(signal?: AbortSignal): Promise<Alert[]> {
  const alerts = await get<unknown>('/api/v1/alerts', signal);
  // Anything else would show as nothing to report.
  if (!Array.isArray(alerts)) {
    throw new Error('The alerts were not a list');
  }
  return alerts as Alert[];
}
