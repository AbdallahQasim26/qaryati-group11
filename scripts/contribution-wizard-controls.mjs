import assert from 'node:assert/strict';

export function wizardMode(page, mode) {
    return page.locator(`#wizardModes input[value="${mode}"]`).check();
}

export function wizardCategory(page, category) {
    return page.locator(`#wizardCategories input[value="${category}"]`).check();
}

export async function wizardVillage(page, village, {keyboard = false} = {}) {
    const input = page.locator('#localityQuery');
    await input.fill(village.nameEn || village.nameAr);
    const match = page.locator('#wizardResults [role=option]').filter({hasText:village.nameAr}).first();
    await match.waitFor();
    if (keyboard) {
        await input.press('ArrowDown');
        assert.equal(await input.getAttribute('aria-activedescendant'), await match.getAttribute('id'));
        await input.press('Enter');
    } else await match.click();
    await page.locator('#wizardSelected strong').filter({hasText:village.nameAr}).waitFor();
}

export async function wizardNext(page, step) {
    await page.locator('#wizardNext').click();
    await page.locator(`[data-wizard-step="${step}"]`).waitFor();
}

export async function wizardSubmit(page) {
    const response = page.waitForResponse(item => item.request().method() === 'POST' && item.url().endsWith('/api/v1/edit-requests'));
    await page.locator('#wizardSubmit').click();
    const result = await response;
    assert.equal(result.status(), 201);
    await page.locator('#wizardConfirmation').waitFor();
    return (await result.json()).id;
}

export async function wizardRestart(page) {
    if (await page.locator('#wizardConfirmation').isVisible()) await page.locator('#wizardRestart').click();
}
