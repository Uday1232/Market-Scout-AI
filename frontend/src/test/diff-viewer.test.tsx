import { describe, it, expect, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import React from 'react';
import { DiffViewer } from '@/components/changes/DiffViewer';
import { ChangeEventDetail } from '@/lib/types';

describe('DiffViewer Component', () => {
  const mockEvent: ChangeEventDetail = {
    id: 'evt-123',
    monitoredUrlId: 'url-1',
    competitorName: 'Acme SaaS',
    url: 'https://acme.com/pricing',
    severity: 'HIGH',
    state: 'NEEDS_REVIEW',
    summaryText: 'Starter: monthly price USD 10.00 to USD 20.00 (+100.00%)',
    read: false,
    detectedAt: '2026-11-20T10:00:00Z',
    previousSnapshotTimestamp: '2026-11-19T10:00:00Z',
    currentSnapshotTimestamp: '2026-11-20T10:00:00Z',
    diff: {
      tierDiffs: [
        {
          tierName: 'Starter',
          status: 'CHANGED',
          oldPrice: 10.0,
          newPrice: 20.0,
          currency: 'USD',
          billingPeriod: 'MONTHLY',
          featuresAdded: ['SSO Integration'],
          featuresRemoved: ['Legacy API'],
          priceDeltaPercent: 100.0,
          isPriceIncrease: true,
        },
      ],
      anomalies: [
        {
          type: 'EXTREME_INCREASE',
          description: 'Price increase exceeded 50% threshold (+100.00%)',
          severity: 'HIGH',
        },
      ],
    },
  };

  it('renders competitor name, severity, summary, and price delta', () => {
    render(<DiffViewer event={mockEvent} canReview={true} />);

    expect(screen.getByText('Acme SaaS')).toBeInTheDocument();
    expect(screen.getByText('HIGH')).toBeInTheDocument();
    expect(screen.getByText(mockEvent.summaryText)).toBeInTheDocument();
    expect(screen.getByText('+100.00%')).toBeInTheDocument();
    expect(screen.getByText('SSO Integration')).toBeInTheDocument();
    expect(screen.getByText('Legacy API')).toBeInTheDocument();
    expect(screen.getByText(/Price increase exceeded 50%/)).toBeInTheDocument();
  });

  it('renders safe https external links with target="_blank" and rel="noopener noreferrer"', () => {
    render(<DiffViewer event={mockEvent} canReview={true} />);

    const link = screen.getByRole('link', { name: /acme\.com/ });
    expect(link).toHaveAttribute('href', 'https://acme.com/pricing');
    expect(link).toHaveAttribute('target', '_blank');
    expect(link).toHaveAttribute('rel', 'noopener noreferrer');
  });

  it('CRITICAL XSS DEFENSE: scraped injection strings are rendered strictly as plain text', () => {
    const maliciousEvent: ChangeEventDetail = {
      ...mockEvent,
      competitorName: '<script>alert("xss")</script>Evil Corp',
      summaryText: '<img src=x onerror=alert(1)>Price hacked',
      diff: {
        tierDiffs: [
          {
            tierName: '<b onmouseover=alert(1)>Hacked Tier</b>',
            status: 'CHANGED',
            oldPrice: 10,
            newPrice: 20,
            currency: 'USD',
            billingPeriod: 'MONTH',
            featuresAdded: ['<iframe src="javascript:alert(1)"></iframe>Injected Feature'],
            featuresRemoved: [],
            priceDeltaPercent: 100,
            isPriceIncrease: true,
          },
        ],
        anomalies: [],
      },
    };

    const { container } = render(<DiffViewer event={maliciousEvent} canReview={true} />);

    // Assert NO script, img, iframe, or unescaped HTML elements exist in DOM
    expect(container.querySelector('script')).toBeNull();
    expect(container.querySelector('img')).toBeNull();
    expect(container.querySelector('iframe')).toBeNull();

    // Assert raw tags appear as literal text
    expect(screen.getByText(/<script>alert\("xss"\)<\/script>Evil Corp/)).toBeInTheDocument();
    expect(screen.getByText(/<img src=x onerror=alert\(1\)>Price hacked/)).toBeInTheDocument();
  });

  it('allows admin review accept and dismiss flow with confirmation modal', async () => {
    const user = userEvent.setup();
    const mockOnReview = vi.fn().mockResolvedValue(undefined);

    render(<DiffViewer event={mockEvent} canReview={true} onReview={mockOnReview} />);

    // Click Accept Change
    const acceptBtn = screen.getByRole('button', { name: /Accept Change/i });
    await user.click(acceptBtn);

    // Confirmation modal should appear
    expect(screen.getByText('Accept Price Change')).toBeInTheDocument();

    const confirmBtn = screen.getByRole('button', { name: /Confirm Accept/i });
    await user.click(confirmBtn);

    expect(mockOnReview).toHaveBeenCalledWith('ACCEPT');
  });
});
