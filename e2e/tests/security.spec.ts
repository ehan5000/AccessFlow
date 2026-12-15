import { expect, test } from '@playwright/test';
import { ADMIN, APPROVER, DEMO_PASSWORD, EMPLOYEE, apiAs, createResource, signIn, uniqueName } from './support';

test.describe('authentication', () => {
  test('rejects a wrong password without revealing which field was wrong', async ({ page }) => {
    await page.goto('/login');
    await page.getByLabel('Work email').fill(EMPLOYEE);
    await page.getByLabel('Password', { exact: true }).fill('not-the-password');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page.getByTestId('login-error')).toContainText('Invalid email or password');
    await expect(page).toHaveURL(/\/login/);
  });

  test('locks an account after repeated failures, even for the right password', async ({ page, baseURL }) => {
    const { api } = await apiAs(baseURL!, ADMIN);
    const email = `${uniqueName('lockout').replace(/\s/g, '.').toLowerCase()}@accessflow.demo`;
    const created = await api.post('/api/v1/users', {
      data: { email, fullName: 'Lockout Test', role: 'EMPLOYEE', department: 'QA', password: DEMO_PASSWORD },
    });
    expect(created.status()).toBe(201);
    await api.dispose();

    await page.goto('/login');
    await page.getByLabel('Work email').fill(email);
    for (let attempt = 0; attempt < 5; attempt++) {
      await page.getByLabel('Password', { exact: true }).fill(`wrong-${attempt}`);
      const failed = page.waitForResponse((r) => r.url().endsWith('/api/v1/auth/login'));
      await page.getByRole('button', { name: 'Sign in' }).click();
      expect((await failed).status()).toBe(401);
    }
    await page.getByLabel('Password', { exact: true }).fill(DEMO_PASSWORD);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page.getByTestId('login-error')).toContainText(/locked/i);
    await expect(page).toHaveURL(/\/login/);
  });

  test('sends a signed-out visitor to sign in and then back to the page they wanted', async ({ page }) => {
    await page.goto('/access');
    await expect(page).toHaveURL(/\/login\?returnUrl=%2Faccess/);
    await page.getByLabel('Work email').fill(EMPLOYEE);
    await page.getByLabel('Password', { exact: true }).fill(DEMO_PASSWORD);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page).toHaveURL(/\/access$/);
  });

  test('keeps the session across a reload and ends it on sign out', async ({ page }) => {
    await signIn(page, EMPLOYEE);
    await page.reload();
    await expect(page).toHaveURL(/\/dashboard$/);
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();

    await page.getByRole('button', { name: /Account menu/ }).click();
    await page.getByRole('menuitem', { name: 'Sign out' }).click();
    await expect(page).toHaveURL(/\/login/);
    await page.goto('/dashboard');
    await expect(page).toHaveURL(/\/login/);
  });
});

test.describe('authorization', () => {
  test('hides reviewer and admin pages from employees', async ({ page }) => {
    await signIn(page, EMPLOYEE);
    const nav = page.getByRole('navigation');
    await expect(nav.getByRole('link', { name: 'My requests' })).toBeVisible();
    await expect(nav.getByRole('link', { name: /Approvals/ })).toHaveCount(0);
    await expect(nav.getByRole('link', { name: 'Audit log' })).toHaveCount(0);

    await page.goto('/approvals');
    await expect(page).toHaveURL(/\/dashboard$/);
    await expect(page.getByText('You do not have access to that page.')).toBeVisible();
  });

  test('the API refuses employees even when the UI is bypassed', async ({ baseURL }) => {
    const { api } = await apiAs(baseURL!, EMPLOYEE);
    expect((await api.get('/api/v1/audit-events')).status()).toBe(403);
    expect((await api.get('/api/v1/users')).status()).toBe(403);
    expect((await api.get('/api/v1/access-requests?scope=REVIEW')).status()).toBe(403);
    await api.dispose();
  });

  test('a reviewer cannot approve their own request', async ({ baseURL }) => {
    const resource = await createResource(baseURL!);
    const { api } = await apiAs(baseURL!, APPROVER);
    const submitted = await api.post('/api/v1/access-requests', {
      data: {
        resourceId: resource.id,
        permissionLevel: 'READ',
        durationDays: 7,
        justification: 'Owner wants to verify the self-approval guard.',
      },
    });
    expect(submitted.status()).toBe(201);
    const request = await submitted.json();
    expect(request.allowedActions.approve).toBe(false);

    const approve = await api.post(`/api/v1/access-requests/${request.id}/approve`, {
      data: { comment: null, version: request.version },
    });
    expect(approve.status()).toBe(403);
    expect((await approve.json()).code).toBe('SELF_APPROVAL_FORBIDDEN');
    await api.dispose();
  });
});
