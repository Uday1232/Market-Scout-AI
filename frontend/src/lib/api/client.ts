import { ApiProblem } from '../types';

export class ApiError extends Error {
  public status: number;
  public code?: string;
  public problem?: ApiProblem;

  constructor(status: number, message: string, code?: string, problem?: ApiProblem) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.problem = problem;
  }
}

const BASE_URL = '/api/v1';

export async function apiFetch<T>(
  endpoint: string,
  options: RequestInit = {}
): Promise<T> {
  const url = endpoint.startsWith('http') ? endpoint : `${BASE_URL}${endpoint}`;

  const headers = new Headers(options.headers || {});
  headers.set('X-Requested-With', 'marketscout');

  // If there's a body and no Content-Type specified, default to application/json
  if (options.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }

  const response = await fetch(url, {
    ...options,
    headers,
    credentials: 'include', // Strictly rely on httpOnly session cookie
  });

  if (!response.ok) {
    let problem: ApiProblem | undefined;
    let errorMessage = `Request failed with status ${response.status}`;

    try {
      const data = await response.json();
      problem = data;
      if (data.detail) {
        errorMessage = data.detail;
      } else if (data.message) {
        errorMessage = data.message;
      }
    } catch {
      // Non-JSON error body
    }

    throw new ApiError(response.status, errorMessage, problem?.code, problem);
  }

  // Handle 204 No Content
  if (response.status === 204) {
    return null as unknown as T;
  }

  return response.json();
}
