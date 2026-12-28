/**
 * The one place that talks HTTP. Adds the access token, and turns the
 * backend's RFC 7807 problem responses into ApiError.
 */

export interface FieldError {
  field: string
  message: string
}

export interface ExistingPatientRef {
  id: string
  patientCode: string
  fullName: string
}

export class ApiError extends Error {
  readonly status: number
  readonly fieldErrors: FieldError[]
  readonly code?: string
  readonly existingPatient?: ExistingPatientRef

  constructor(
    status: number,
    message: string,
    details: { fieldErrors?: FieldError[]; code?: string; existingPatient?: ExistingPatientRef } = {},
  ) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.fieldErrors = details.fieldErrors ?? []
    this.code = details.code
    this.existingPatient = details.existingPatient
  }

  /** The server could not be reached at all. */
  get isNetworkError() {
    return this.status === 0
  }
}

interface AuthHooks {
  getToken: () => string | null
  onUnauthorized: () => void
}

let authHooks: AuthHooks = { getToken: () => null, onUnauthorized: () => {} }

/** Called once by the auth provider, so this module needs no React. */
export function configureAuth(hooks: AuthHooks) {
  authHooks = hooks
}

interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE'
  body?: unknown
  signal?: AbortSignal
  /** Send without a token and do not treat 401 as an expired session (login). */
  anonymous?: boolean
}

const FALLBACK_MESSAGES: Record<number, string> = {
  400: 'The request was not valid.',
  401: 'Your session has expired. Please sign in again.',
  403: 'You do not have permission to do that.',
  404: 'Not found.',
  409: 'The change conflicts with existing data.',
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const response = await send(path, options)
  if (response.status === 204) return undefined as T
  return (await response.json()) as T
}

/** A file download: the body as text, and the file name the server suggests. */
export async function requestFile(path: string, accept: string): Promise<{ text: string; filename: string | null }> {
  const response = await send(path, {}, accept)
  const disposition = response.headers.get('Content-Disposition') ?? ''
  const match = /filename="?([^";]+)"?/.exec(disposition)
  return { text: await response.text(), filename: match ? match[1] : null }
}

/** A binary download (the prescription PDF), fetched with the access token like everything else. */
export async function requestBlob(path: string, accept: string, signal?: AbortSignal): Promise<Blob> {
  const response = await send(path, { signal }, accept)
  return response.blob()
}

/** Sends the request with the access token; resolves for 2xx and throws ApiError otherwise. */
async function send(path: string, options: RequestOptions, accept = 'application/json'): Promise<Response> {
  const headers: Record<string, string> = { Accept: accept }
  if (options.body !== undefined) headers['Content-Type'] = 'application/json'
  const token = options.anonymous ? null : authHooks.getToken()
  if (token) headers.Authorization = `Bearer ${token}`

  let response: Response
  try {
    response = await fetch(path, {
      method: options.method ?? 'GET',
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      signal: options.signal,
    })
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') throw error
    throw new ApiError(0, 'Cannot reach the server. Check your connection and try again.')
  }

  if (response.ok) return response

  if (response.status === 401 && !options.anonymous) {
    authHooks.onUnauthorized()
  }
  throw await toApiError(response)
}

async function toApiError(response: Response): Promise<ApiError> {
  let problem: Record<string, unknown> = {}
  try {
    problem = (await response.json()) as Record<string, unknown>
  } catch {
    // No JSON body (for example a 401 from the security filter).
  }
  const message =
    (typeof problem.detail === 'string' && problem.detail) ||
    FALLBACK_MESSAGES[response.status] ||
    'Something went wrong. Please try again.'
  return new ApiError(response.status, message, {
    fieldErrors: Array.isArray(problem.errors) ? (problem.errors as FieldError[]) : [],
    code: typeof problem.code === 'string' ? problem.code : undefined,
    existingPatient: problem.existingPatient as ExistingPatientRef | undefined,
  })
}

/** A message safe to show for any thrown value. */
export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) return error.message
  return 'Something went wrong. Please try again.'
}
