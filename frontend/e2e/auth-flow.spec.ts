import { test, expect } from '@playwright/test';

test.describe('MarketScout Authentication & Watchlist Flow', () => {
  test('renders login page with secure form and demo access button', async ({ page }) => {
    await page.goto('/login');

    await expect(page.getByRole('heading', { name: /Sign in to MarketScout AI/i })).toBeVisible();
    await expect(page.getByLabel(/Email address/i)).toBeVisible();
    await expect(page.getByLabel(/Password/i)).toBeVisible();
    await expect(page.getByRole('button', { name: /Sign in/i })).toBeVisible();
    await expect(page.getByRole('button', { name: /Try the demo/i })).toBeVisible();
  });

  test('unauthenticated access to /watchlist redirects to /login', async ({ page }) => {
    await page.goto('/watchlist');
    await expect(page).toHaveURL(/.*\/login/);
  });
});
