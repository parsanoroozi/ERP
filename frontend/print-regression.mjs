// Local synthetic-only browser/PDF regression. No backend requests are allowed through.
// Install playwright + pdf-lib outside the project, then:
// PRINT_TEST_MODULES=/tmp/erp-print-tools/node_modules node frontend/print-regression.mjs
// Start Vite on 127.0.0.1:5173 first (the desktop workflow uses preview_start).
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { mkdirSync } from 'node:fs'
import { execFileSync } from 'node:child_process'
const require = createRequire(`${process.env.PRINT_TEST_MODULES || process.cwd() + '/node_modules'}/package.json`)
const { chromium } = require('playwright')
const { PDFDocument } = require('pdf-lib')
const baseline = process.argv.includes('--baseline')
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 900 } })
const item = (id) => ({ id, fullName: `کارمند آزمایشی ${id}`, code: `TEST-${id}`, nationalCode: '0000000000', position: 'کارشناس آزمایشی', branchName: 'شعبه آزمایشی', accountNumber: '0000000000000000', insuranceNumber: '0000000000', jalaliYear: 1405, jalaliMonth: 1, presentDays: 30, expectedMinutes: 12000, resultMinutes: 12000, overtimeMinutes: 120, shortageMinutes: 60, leaveMinutes: 120, baseSalary: 100000000, housing: 10000000, food: 10000000, child: 5000000, marriageAllowance: 5000000, seniorityAllowance: 5000000, overtimeAmount: 1000000, leavePayout: 1000000, bonus: 1000000, severance: 1000000, otherAddition: 1000000, shortageAmount: 100000, insuranceEmployee: 1000000, tax: 1000000, lunch: 100000, advance: 100000, otherDeduction: 100000, gross: 140000000, net: 137600000 })
const items = Array.from({ length: 30 }, (_, index) => item(index + 1))
await page.route('**/api/**', async (route) => {
  const path = new URL(route.request().url()).pathname.slice(4)
  let data
  if (path === '/auth/me') data = { id: 1, fullName: 'کاربر آزمایشی', role: 'ADMIN' }
  else if (path === '/payroll/runs') data = [{ id: 1, jalaliYear: 1405, jalaliMonth: 1, status: 'FINAL' }]
  else if (path === '/payroll/runs/1') data = { id: 1, jalaliYear: 1405, jalaliMonth: 1, status: 'FINAL', items }
  else if (path.startsWith('/payroll/items/')) data = item(Number(path.split('/').at(-1)))
  else if (path === '/settings') data = [{ key: 'company.name', value: 'شرکت کاملاً آزمایشی' }, { key: 'company.address', value: 'نشانی آزمایشی برای بررسی چاپ، بدون اطلاعات واقعی' }, { key: 'company.phone', value: '00000000000' }]
  else data = []
  await route.fulfill({ json: data })
})
if (baseline) await page.route('**/src/lib/print.js', (route) => route.fulfill({ contentType: 'text/javascript', body: 'export const printDocument = () => window.print()' }))
await page.addInitScript(() => { localStorage.setItem('erp_token', 'synthetic-only'); window.print = () => { window.dispatchEvent(new Event('beforeprint')); window.__printClicked = true } })
try {
  await page.goto('http://127.0.0.1:5173/payroll')
  await page.getByRole('button', { name: 'فیش حقوقی', exact: true }).first().click()
  await page.locator('.payslip').waitFor()
  await page.waitForTimeout(500) // Allow Ant Design's modal enter animation to finish.
  await page.getByText('شرکت کاملاً آزمایشی', { exact: true }).waitFor()
  await page.evaluate(() => document.fonts.ready)
  if (baseline) {
    const css = execFileSync('git', ['show', 'HEAD:frontend/src/styles.css'], { encoding: 'utf8' })
    await page.evaluate(() => [...document.querySelectorAll('style[data-vite-dev-id]')].filter(s => s.dataset.viteDevId.endsWith('/styles.css')).forEach(s => s.remove()))
    await page.addStyleTag({ content: css })
  }
  mkdirSync('/tmp/erp-print-check', { recursive: true })
  async function pdf(name, expected) {
    await page.emulateMedia({ media: 'screen' })
    if (!baseline) await page.evaluate(() => window.dispatchEvent(new Event('beforeprint')))
    await page.emulateMedia({ media: null })
    const bytes = await page.pdf({ path: `/tmp/erp-print-check/${name}.pdf`, format: 'A4', preferCSSPageSize: true, printBackground: true })
    const doc = await PDFDocument.load(bytes)
    console.log(`${name}: ${doc.getPageCount()} A4 page(s)`)
    if (expected) assert.equal(doc.getPageCount(), expected)
  }
  if (baseline) { await pdf('baseline'); }
  else {
    await page.locator('.ant-modal-footer button').filter({ hasText: 'چاپ' }).click()
    await page.waitForFunction(() => window.__printClicked)
    assert.equal(await page.locator('#document-print-root').count(), 0, 'print button cleans snapshot after return')
    await pdf('payslip-first', 1)
    await page.getByRole('button', { name: 'بستن', exact: true }).click()
    assert.equal(await page.locator('.payslip').count(), 0, 'closed payslip is unmounted')
    await page.getByRole('button', { name: 'فیش حقوقی', exact: true }).nth(1).click()
    await page.locator('.payslip').waitFor()
  await page.waitForTimeout(500) // Allow Ant Design's modal enter animation to finish.
    await page.evaluate(() => {
      const retained = document.createElement('div'); retained.style.display = 'none'; retained.innerHTML = '<div class="print-area doc">STALE-DOCUMENT</div>'; document.body.append(retained)
      window.dispatchEvent(new Event('beforeprint'))
    })
    assert.equal(await page.locator('#document-print-root .print-area').count(), 1)
    assert.match(await page.locator('#document-print-root').innerText(), /TEST-2/)
    assert.doesNotMatch(await page.locator('#document-print-root').innerText(), /TEST-1|STALE-DOCUMENT/)
    await page.emulateMedia({ media: 'print' })
    const metrics = await page.locator('#document-print-root').evaluate(root => {
      const sign = root.querySelector('.sign').getBoundingClientRect()
      return { top: root.getBoundingClientRect().top, bottom: sign.bottom, height: root.getBoundingClientRect().height, position: getComputedStyle(root.querySelector('.print-area')).position }
    })
    assert.equal(metrics.top, 0)
    assert.equal(metrics.position, 'static')
    assert.ok(metrics.bottom < 273 * 96 / 25.4, 'signature inside A4 printable height')
    console.log('payslip print layout:', metrics)
    for (const text of ['حق تأهل', 'سنوات ماهانه', 'امضای کارمند', 'امضای حسابدار']) assert.ok((await page.locator('#document-print-root').innerText()).includes(text))
    await pdf('payslip-reopened', 1)
    // Shared documents may span pages: do not shrink or clip long invoices/vouchers.
    await page.emulateMedia({ media: 'screen' })
    await page.evaluate(() => {
      window.dispatchEvent(new Event('afterprint'))
      const area = document.querySelector('.payslip'); area.classList.remove('payslip')
      area.innerHTML = '<h2>SYNTHETIC LONG DOCUMENT</h2><table><thead><tr><th>Header</th></tr></thead><tbody>' + Array.from({length: 120}, (_, i) => `<tr><td>Line ${i + 1}</td></tr>`).join('') + '</tbody></table><div class="sign">END-OF-DOCUMENT</div>'
    })
    await pdf('shared-long-document', 4)
    await page.evaluate(() => window.dispatchEvent(new Event('afterprint')))
    assert.equal(await page.locator('#document-print-root').count(), 0)
    console.log('PASS: current-only selection, close/reopen, hidden retained documents, allowance/signature content, A4 fit, cleanup, multipage shared layout')
  }
} finally { await browser.close() }
