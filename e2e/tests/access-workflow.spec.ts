import { Browser, Page, expect, test } from '@playwright/test';
import { ADMIN, APPROVER, EMPLOYEE, createResource, signIn } from './support';

/**
 * The core journey through the real UI and API: an employee asks for access, the owner
 * approves it, the employee sees it, the owner revokes it and the audit log shows each step.
 */
test.describe.serial('access request lifecycle', () => {
  let resource: { id: string; name: string };

  async function as(browser: Browser, email: string): Promise<Page> {
    const context = await browser.newContext();
    const page = await context.newPage();
    await signIn(page, email);
    return page;
  }

  test.beforeAll(async ({ baseURL }) => {
    resource = await createResource(baseURL!);
  });

  test('an employee requests access from the catalog', async ({ browser }) => {
    const page = await as(browser, EMPLOYEE);
    await page.getByRole('link', { name: 'Resource catalog' }).click();
    await page.getByLabel('Search resources').fill(resource.name);
    const card = page.getByRole('article', { name: resource.name });
    await expect(card).toContainText('No access');
    await card.getByRole('button', { name: 'Request access' }).click();

    const dialog = page.getByRole('dialog');
    await expect(dialog).toContainText(resource.name);
    await dialog.getByRole('button', { name: 'Submit request' }).click();
    await expect(dialog).toContainText('A justification is required.');

    await dialog.getByLabel('Business justification').fill('Too short');
    await dialog.getByRole('button', { name: 'Submit request' }).click();
    await expect(dialog).toContainText('at least 20 characters');

    await dialog.getByLabel('Business justification').fill('Investigating incident INC-4821 in the checkout flow.');
    await dialog.getByRole('button', { name: 'Submit request' }).click();
    await expect(dialog).toBeHidden();
    await expect(page.getByText('Request sent to Olivia Bennett for review.')).toBeVisible();
    await expect(card).toContainText('Read request pending');

    await page.getByRole('link', { name: 'My requests' }).click();
    const row = page.getByRole('row').filter({ hasText: resource.name });
    await expect(row).toContainText('Pending');
    await page.context().close();
  });

  test('rejecting needs a reason, and the owner can approve instead', async ({ browser }) => {
    const page = await as(browser, APPROVER);
    await page.getByRole('link', { name: /Approvals/ }).click();
    await page.getByLabel('Search requester, resource or justification').fill(resource.name);
    const row = page.getByRole('row').filter({ hasText: resource.name });
    await expect(row).toContainText('Alex Morgan');

    await row.getByRole('button', { name: 'Reject request from Alex Morgan' }).click();
    const dialog = page.getByRole('dialog');
    await dialog.getByTestId('dialog-confirm').click();
    await expect(dialog).toContainText('is required');
    await dialog.getByRole('button', { name: 'Cancel' }).click();
    await expect(dialog).toBeHidden();

    await row.getByRole('button', { name: 'Approve request from Alex Morgan' }).click();
    await page.getByRole('dialog').getByTestId('dialog-confirm').click();
    await expect(page.getByText('Request approved.')).toBeVisible();
    await expect(page.getByRole('row').filter({ hasText: resource.name })).toHaveCount(0);
    await page.context().close();
  });

  test('the employee now holds the grant', async ({ browser }) => {
    const page = await as(browser, EMPLOYEE);
    await page.getByRole('link', { name: 'My access' }).click();
    const row = page.getByRole('row').filter({ hasText: resource.name });
    await expect(row).toContainText(/read/i);
    await expect(row).toContainText('Active');

    await page.getByRole('link', { name: 'Resource catalog' }).click();
    await page.getByLabel('Search resources').fill(resource.name);
    const card = page.getByRole('article', { name: resource.name });
    await expect(card.getByRole('button', { name: 'Upgrade' })).toBeVisible();
    await page.context().close();
  });

  test('the owner revokes the grant with a reason', async ({ browser }) => {
    const page = await as(browser, APPROVER);
    await page.getByRole('link', { name: 'Access grants' }).click();
    await page.getByLabel('Search people or resources').fill(resource.name);
    const row = page.getByRole('row').filter({ hasText: resource.name });
    await row.getByRole('button', { name: 'Revoke access for Alex Morgan' }).click();

    const dialog = page.getByRole('dialog');
    await dialog.getByRole('textbox').fill('Incident closed');
    await dialog.getByTestId('dialog-confirm').click();
    await expect(page.getByText('Access revoked for Alex Morgan.')).toBeVisible();
    await expect(page.getByRole('row').filter({ hasText: resource.name })).toHaveCount(0);
    await page.context().close();
  });

  test('the audit log records every step with its state change', async ({ browser }) => {
    const page = await as(browser, ADMIN);
    await page.getByRole('link', { name: 'Audit log' }).click();
    await page.getByLabel('Search actor, summary or entity id').fill(resource.name);

    const rows = page.getByRole('row').filter({ hasText: resource.name });
    for (const action of ['Resource created', 'Request submitted', 'Request approved', 'Grant created', 'Grant revoked']) {
      await expect(rows.filter({ hasText: action }).first()).toBeVisible();
    }

    const revoked = rows.filter({ hasText: 'Grant revoked' }).first();
    await revoked.click();
    const diff = page.getByRole('table', { name: 'State change' });
    await expect(diff).toContainText('status');
    await expect(diff).toContainText('ACTIVE');
    await expect(diff).toContainText('REVOKED');
    await page.context().close();
  });
});
