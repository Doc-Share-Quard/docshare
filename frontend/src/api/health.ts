import type { JavaHealth, JavaReadiness } from '../types/health'
import { getJson } from './client'

// По docs/contracts/health-api.md проверки доступны вне префикса /api/v1.
export const healthApi = {
  live: (signal?: AbortSignal) => getJson<JavaHealth>('/health/live', signal),
  ready: (signal?: AbortSignal) => getJson<JavaReadiness>('/health/ready', signal, [200, 503]),
}
