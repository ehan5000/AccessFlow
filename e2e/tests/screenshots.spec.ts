import { Page, expect, test } from '@playwright/test';
import { ADMIN, APPROVER, EMPLOYEE, signIn } from './support';

/**
 * Captures the README screenshots from the seeded demo data. Run with `npm run screenshots`;
 * images are written to docs/screenshots/.
 */
const OUT = process.env.SCREENSHOT_DIR ?? '../docs/screenshots';

async function settle(page: Page): Promise<void> {
  await page.waitForLoadState('networkidle');
  await expect(page.locator('mat-progress-bar')).toHaveCount(0);
  await page.waitForTimeout(600); // chart animations
}

async function shot(page: Page, name: string): Promise<void> {
  await settle(page);
  await page.screenshot({ path: `${OUT}/${name}.png` });
}

test('login', async ({ page }) => {
  await page.goto('/login');
  await shot(page, 'login');
});

test('admin views', async ({ page }) => {
  await signIn(page, ADMIN);
  await shot(page, 'dashboard-admin');

  await page.goto('/audit');
  await settle(page);
  await page.getByRole('combobox', { name: 'Category' }).click();
  await page.getByRole('option', { name: 'Permission' }).click();
  await settle(page);
  await page.getByTestId('audit-row').first().click();
  await shot(page, 'audit-log');

  await page.goto('/admin/resources');
  await shot(page, 'admin-resources');

  await page.goto('/admin/users');
  await shot(page, 'admin-users');
});

test('approver views', async ({ page }) => {
  await signIn(page, APPROVER);
  await shot(page, 'dashboard-approver');

  await page.goto('/approvals');
  await shot(page, 'approvals');

  await page.getByTestId('request-row').first().click();
  await expect(page.getByRole('dialog')).toBeVisible();
  await shot(page, 'request-detail');
  await page.keyboard.press('Escape');

  await page.goto('/grants');
  await shot(page, 'grants');
});

test('employee views', async ({ page }) => {
  await signIn(page, EMPLOYEE);
  await shot(page, 'dashboard-employee');

  await page.goto('/catalog');
  await shot(page, 'catalog');

  await page.getByRole('button', { name: 'Request access' }).first().click();
  await expect(page.getByRole('dialog')).toBeVisible();
  await shot(page, 'request-dialog');
  await page.keyboard.press('Escape');

  await page.goto('/requests');
  await shot(page, 'my-requests');
});

test.describe('mobile', () => {
  test.use({ viewport: { width: 390, height: 844 } });

  test('dashboard on a phone', async ({ page }) => {
    await signIn(page, APPROVER);
    await shot(page, 'mobile-dashboard');
  });
});
