import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/react';
import React from 'react';
import { StatusPill } from '@/components/watchlist/StatusPill';
import { UrlStatus } from '@/lib/types';

describe('StatusPill Component', () => {
  const statuses: { status: UrlStatus; expectedLabel: string }[] = [
    { status: 'SUCCESS', expectedLabel: 'Success' },
    { status: 'UNCHANGED', expectedLabel: 'Unchanged' },
    { status: 'BLOCKED_BY_WAF', expectedLabel: 'Blocked by WAF' },
    { status: 'DISALLOWED_BY_ROBOTS', expectedLabel: 'Disallowed by Robots' },
    { status: 'FETCH_FAILED', expectedLabel: 'Fetch Failed' },
    { status: 'EXTRACTION_FAILED', expectedLabel: 'Extraction Failed' },
    { status: 'NEEDS_REVIEW', expectedLabel: 'Needs Review' },
    { status: 'PENDING', expectedLabel: 'Pending' },
  ];

  statuses.forEach(({ status, expectedLabel }) => {
    it(`renders correct label and badge for status: ${status}`, () => {
      render(<StatusPill status={status} />);
      expect(screen.getByText(expectedLabel)).toBeInTheDocument();
    });
  });

  it('falls back to Pending for unknown or empty status', () => {
    render(<StatusPill status="UNKNOWN_STATUS" />);
    expect(screen.getByText('Pending')).toBeInTheDocument();
  });
});
