import { APIRequestContext, Page, expect, request } from '@playwright/test';

/** Synthetic demo accounts created by the backend's demo data seeder. */
export const DEMO_PASSWORD = 'AccessFlow#2026';
export const ADMIN = 'admin@accessflow.demo';
export const APPROVER = 'approver@accessflow.demo';
export const EMPLOYEE = 'employee@accessflow.demo';

export async function signIn(page: Page, email: string, password = DEMO_PASSWORD): Promise<void> {
  await page.goto('/login');
  await page.getByLabel('Work email').fill(email);
  await page.getByLabel('Password', { exact: true }).fill(password);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
}

export function uniqueName(prefix: string): string {
  return `${prefix} ${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`;
}

/** An API client authenticated as the given demo user, for arranging test data quickly. */
export async function apiAs(baseURL: string, email: string): Promise<{ api: APIRequestContext; userId: string }> {
  const api = await request.newContext({ baseURL });
  const login = await api.post('/api/v1/auth/login', { data: { email, password: DEMO_PASSWORD } });
  expect(login.ok()).toBeTruthy();
  const body = await login.json();
  const authed = await request.newContext({
    baseURL,
    extraHTTPHeaders: { Authorization: `Bearer ${body.accessToken}` },
  });
  await api.dispose();
  return { api: authed, userId: body.user.id };
}

/** Creates a fresh resource owned by the demo approver, so tests never depend on seed details. */
export async function createResource(
  baseURL: string,
  options: { sensitivity?: string; maxGrantDays?: number | null } = {},
): Promise<{ id: string; name: string }> {
  const { api } = await apiAs(baseURL, ADMIN);
  const { api: approverApi, userId: approverId } = await apiAs(baseURL, APPROVER);
  await approverApi.dispose();
  const name = uniqueName('E2E Service');
  const response = await api.post('/api/v1/resources', {
    data: {
      name,
      type: 'INTERNAL_SERVICE',
      description: 'Created by the end-to-end test suite.',
      sensitivity: options.sensitivity ?? 'MEDIUM',
      ownerId: approverId,
      maxGrantDays: options.maxGrantDays ?? null,
      version: null,
    },
  });
  expect(response.status()).toBe(201);
  const body = await response.json();
  await api.dispose();
  return { id: body.id, name };
}
