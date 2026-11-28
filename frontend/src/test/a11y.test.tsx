import { describe, it, expect } from 'vitest';
import { render } from '@testing-library/react';
import React from 'react';
import { axe } from 'vitest-axe';
import 'vitest-axe/extend-expect';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Badge } from '@/components/ui/Badge';
import { StatusPill } from '@/components/watchlist/StatusPill';
import { EmptyState } from '@/components/ui/EmptyState';

describe('Accessibility (axe) Checks', () => {
  it('Button component has no accessibility violations', async () => {
    const { container } = render(<Button>Click me</Button>);
    const results = await axe(container);
    expect(results).toHaveNoViolations();
  });

  it('Input component with label has no accessibility violations', async () => {
    const { container } = render(<Input label="Email address" placeholder="test@example.com" />);
    const results = await axe(container);
    expect(results).toHaveNoViolations();
  });

  it('Badge component has no accessibility violations', async () => {
    const { container } = render(<Badge variant="success">Active</Badge>);
    const results = await axe(container);
    expect(results).toHaveNoViolations();
  });

  it('StatusPill component has no accessibility violations', async () => {
    const { container } = render(<StatusPill status="SUCCESS" />);
    const results = await axe(container);
    expect(results).toHaveNoViolations();
  });

  it('EmptyState component has no accessibility violations', async () => {
    const { container } = render(
      <EmptyState
        title="No items found"
        description="Try adjusting your search criteria."
        action={<Button>Create new</Button>}
      />
    );
    const results = await axe(container);
    expect(results).toHaveNoViolations();
  });
});
