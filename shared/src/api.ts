/** A failure with a message from the server that can be shown as it is. */
export class ApiError extends Error {
  constructor(readonly status: number, readonly code: string, message: string) {
    super(message)
  }
}

export async function api<T = void>(method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE', url: string, body?: unknown): Promise<T> {
  let response: Response
  try {
    response = await fetch(url, {
      method,
      // Tells the server this page is the current version; pages saved by a browser before it don't send it.
      headers: body === undefined ? { 'X-Swaadh-Page': '2' } : { 'Content-Type': 'application/json', 'X-Swaadh-Page': '2' },
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch {
    throw new ApiError(0, 'offline', 'Can’t reach the restaurant’s system. Check your Wi-Fi and try again.')
  }
  const text = await response.text()
  let data: unknown
  try {
    data = text ? JSON.parse(text) : undefined
  } catch {
    data = undefined
  }
  if (!response.ok) {
    const problem = data as { code?: string; message?: string } | undefined
    throw new ApiError(response.status, problem?.code ?? 'error', problem?.message ?? 'Something went wrong. Please try again.')
  }
  return data as T
}

export const messageOf = (error: unknown) => (error instanceof Error ? error.message : 'Something went wrong. Please try again.')
