import { describe, it, expect, vi, beforeEach } from 'vitest';
import { apiFetch, ApiError } from '@/lib/api/client';

describe('API Client Foundations', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    localStorage.clear();
    sessionStorage.clear();
  });

  it('sends X-Requested-With: marketscout and credentials: include on every request', async () => {
    const mockResponse = { id: '123', email: 'test@example.com' };
    const fetchSpy = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => mockResponse,
    });
    global.fetch = fetchSpy;

    const result = await apiFetch('/auth/me');

    expect(fetchSpy).toHaveBeenCalledTimes(1);
    const [url, options] = fetchSpy.mock.calls[0];

    expect(url).toBe('/api/v1/auth/me');
    expect(options.credentials).toBe('include');
    expect(options.headers.get('X-Requested-With')).toBe('marketscout');
    expect(result).toEqual(mockResponse);
  });

  it('never reads or stores tokens in localStorage or sessionStorage', async () => {
    const fetchSpy = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => ({ success: true }),
    });
    global.fetch = fetchSpy;

    await apiFetch('/competitors');

    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it('normalizes RFC 7807 problem detail errors with stable error code', async () => {
    const problemJson = {
      type: 'urn:problem-type:unprocessable-entity',
      title: 'Unprocessable Entity',
      status: 422,
      detail: 'Webhook host not allowed: evil.com',
      code: 'URL_BLOCKED',
    };

    const fetchSpy = vi.fn().mockResolvedValue({
      ok: false,
      status: 422,
      json: async () => problemJson,
    });
    global.fetch = fetchSpy;

    await expect(apiFetch('/alert-channels', { method: 'POST', body: '{}' })).rejects.toThrow(
      'Webhook host not allowed: evil.com'
    );

    try {
      await apiFetch('/alert-channels', { method: 'POST', body: '{}' });
    } catch (err: unknown) {
      expect(err).toBeInstanceOf(ApiError);
      const apiErr = err as ApiError;
      expect(apiErr.status).toBe(422);
      expect(apiErr.code).toBe('URL_BLOCKED');
      expect(apiErr.problem?.code).toBe('URL_BLOCKED');
    }
  });

  it('handles 204 No Content cleanly', async () => {
    const fetchSpy = vi.fn().mockResolvedValue({
      ok: true,
      status: 204,
    });
    global.fetch = fetchSpy;

    const result = await apiFetch('/competitors/123', { method: 'DELETE' });
    expect(result).toBeNull();
  });
});
