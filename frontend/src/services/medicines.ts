import { request } from '@/services/http'

/** The clinic's own medicine names, most prescribed first. */
export function listMedicineNames(signal?: AbortSignal): Promise<string[]> {
  return request<string[]>('/api/v1/medicines', { signal })
}
