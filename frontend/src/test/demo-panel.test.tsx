import React from 'react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { DemoScenarioPanel } from '@/components/dashboard/DemoScenarioPanel';
import * as client from '@/lib/api/client';
import { ApiError } from '@/lib/api/client';

vi.mock('@/lib/api/client', () => ({
  apiFetch: vi.fn(),
  ApiError: class extends Error {
    status: number;
    code?: string;
    constructor(message: string, status: number, code?: string) {
      super(message);
      this.status = status;
      this.code = code;
    }
  },
}));

describe('DemoScenarioPanel Component', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('renders all three scenario action buttons', () => {
    render(<DemoScenarioPanel />);

    expect(screen.getByRole('button', { name: /simulate price drop/i })).toBeDefined();
    expect(screen.getByRole('button', { name: /add a feature/i })).toBeDefined();
    expect(screen.getByRole('button', { name: /reset/i })).toBeDefined();
  });

  it('triggers price drop scenario and enters Queued state', async () => {
    const mockApiFetch = vi.mocked(client.apiFetch);
    mockApiFetch.mockResolvedValueOnce({
      jobId: '11111111-2222-3333-4444-555555555555',
      step: 'price-drop',
      status: 'QUEUED',
      message: 'Scenario successfully triggered',
    });

    render(<DemoScenarioPanel />);

    const priceDropBtn = screen.getByRole('button', { name: /simulate price drop/i });
    fireEvent.click(priceDropBtn);

    await waitFor(() => {
      expect(mockApiFetch).toHaveBeenCalledWith('/api/v1/demo/scenario/price-drop', {
        method: 'POST',
      });
      expect(screen.getByText(/price-drop/i)).toBeDefined();
      expect(screen.getByText('Queued')).toBeDefined();
    });
  });

  it('displays friendly alert banner when 429 rate limit is hit', async () => {
    const mockApiFetch = vi.mocked(client.apiFetch);
    mockApiFetch.mockRejectedValueOnce(
      new (client.ApiError as any)(
        'Demo scenario limit reached (maximum 5 runs per 10 minutes). Please try again shortly.',
        429,
        'RATE_LIMITED'
      )
    );

    render(<DemoScenarioPanel />);

    const priceDropBtn = screen.getByRole('button', { name: /simulate price drop/i });
    fireEvent.click(priceDropBtn);

    await waitFor(() => {
      expect(screen.getByRole('alert')).toBeDefined();
      expect(screen.getByText(/Rate Limit or Budget Reached/i)).toBeDefined();
      expect(screen.getByText(/Demo scenario limit reached/i)).toBeDefined();
    });
  });

  it('renders confirmed step outcome with formatted result text', async () => {
    const mockApiFetch = vi.mocked(client.apiFetch);
    // Scenario call returns completed or polling completes
    mockApiFetch.mockResolvedValueOnce({
      jobId: '',
      step: 'price-drop',
      status: 'DONE',
      message: '-20.41% Pro tier price drop confirmed',
    });

    render(<DemoScenarioPanel />);

    const priceDropBtn = screen.getByRole('button', { name: /simulate price drop/i });
    fireEvent.click(priceDropBtn);

    await waitFor(() => {
      expect(screen.getByText(/Confirmed \(Instant in Demo\)/i)).toBeDefined();
      expect(screen.getByText(/-20.41% Pro tier price drop confirmed/i)).toBeDefined();
    });
  });
});
