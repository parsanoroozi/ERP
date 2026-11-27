#!/usr/bin/env node
// Fills an empty database with sample business from Khordad to Aban 1405 (Mehr and Aban in the most detail) so every page has something to show.
// Everything goes through the HTTP API, exactly as the app would do it, so vouchers, lots, costs and balances are all real.
//
// Usage (backend running, database empty apart from the base data):
//   node scripts/sample-data.mjs                 uses http://localhost:$ERP_PORT and the kian password from .env
//   node scripts/sample-data.mjs --url http://localhost:8091 --password xyz
// To start over: stop the backend, run scripts/db.sh reset, start the backend, run this again.
//
// Sample users it creates (test values for local development only):
//   esmat / Keeper-Test-1405   warehouse keeper of the Qarchak raw and production warehouses
//   molavi / Keeper-Test-1405  warehouse keeper of the Molavi warehouse
//   hesab / Account-Test-1405  accountant

import { readFileSync, existsSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const env = {}
const envFile = join(ROOT, '.env')
if (existsSync(envFile)) {
  for (const line of readFileSync(envFile, 'utf8').split(/\r?\n/)) {
    const m = line.match(/^\s*([A-Z0-9_]+)\s*=\s*(.*)\s*$/)
    if (m) env[m[1]] = m[2]
  }
}
const arg = (name) => { const i = process.argv.indexOf('--' + name); return i > 0 ? process.argv[i + 1] : undefined }
const BASE = arg('url') || `http://localhost:${env.ERP_PORT || 8080}`
const PASSWORD = arg('password') || process.env.ERP_INITIAL_ADMIN_PASSWORD || env.ERP_INITIAL_ADMIN_PASSWORD
const FORCE = process.argv.includes('--force')

let token
let step = ''
async function call(method, url, body) {
  const res = await fetch(BASE + '/api' + url, {
    method,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  const text = await res.text()
  let data = null
  if (text) { try { data = JSON.parse(text) } catch { data = text } }
  if (!res.ok) throw new Error(`${step}: ${method} ${url} -> ${res.status} ${data?.message || text}`)
  return data
}
const get = (u) => call('GET', u)
const post = (u, b) => call('POST', u, b ?? {})
const put = (u, b) => call('PUT', u, b)
const idOf = (r) => (typeof r === 'object' && r !== null ? r.id : r)
const warnings = []
const note = (r) => { if (r?.warnings?.length) warnings.push(`${step}: ${r.warnings.join(' | ')}`); return r }

function find(list, pred, what) {
  const x = list.find(pred)
  if (!x) throw new Error(`${step}: could not find ${what}`)
  return x
}

async function main() {
  if (!PASSWORD) throw new Error('No password for kian: set ERP_INITIAL_ADMIN_PASSWORD in .env or pass --password')
  step = 'login'
  token = (await post('/auth/login', { username: 'kian', password: PASSWORD })).token

  step = 'check empty'
  const existing = await get('/parties')
  if (existing.length && !FORCE) {
    console.error(`The database already has ${existing.length} parties, so sample data was probably loaded already.`)
    console.error('To start over: stop the backend, run scripts/db.sh reset, start the backend, run this again. Or pass --force to add more.')
    process.exitCode = 1
    return
  }

  // ---------- base data from V2__seed.sql ----------
  step = 'read base data'
  const [warehouses, commodities, varieties, types, accounts, centers, boxes, branches, supplies] = await Promise.all([
    get('/master/warehouses'), get('/master/commodities'), get('/master/varieties'), get('/master/product-types'),
    get('/master/accounts'), get('/master/cost-centers'), get('/master/cash-boxes'), get('/master/branches'), get('/products?kind=SUPPLY')])
  const wh = (name) => find(warehouses, (w) => w.name === name, 'warehouse ' + name).id
  const RAW = wh('قرچک - مواد اولیه'), PROD = wh('قرچک - تولید'), SUP = wh('قرچک - ملزومات'), MOLAVI = wh('مولوی - بسته‌بندی آماده'), SHIRAZ = wh('شیراز - خرید')
  const com = (name) => find(commodities, (c) => c.name === name, 'commodity ' + name).id
  const ALMOND = com('بادام'), PISTACHIO = com('پسته'), WALNUT = com('گردو')
  const variety = (c, name) => find(varieties, (v) => v.commodityId === c && v.name === name, 'variety ' + name).id
  const type = (name) => find(types, (t) => t.name === name, 'product type ' + name).id
  const T = { withShell: type('با پوست'), kernel: type('مغز'), g1: type('مغز درجه 1'), g2: type('مغز درجه 2'), lepe: type('لپه'), eye: type('چشمی'), shell: type('پوست'), waste: type('ضایعات') }
  const acc = (code) => find(accounts, (a) => a.code === code, 'account ' + code).id
  const center = (name) => find(centers, (c) => c.name === name, 'cost center ' + name).id
  const branch = (name) => find(branches, (b) => b.name === name, 'branch ' + name).id
  const sku = (s) => find(supplies, (p) => p.sku === s, 'supply ' + s).id
  const CARTON = sku('SUP-CARTON-10'), BAG20 = sku('SUP-BAG-20'), BAG35 = sku('SUP-BAG-35'), BAG15 = sku('SUP-BAG-15'), LABEL = sku('SUP-LABEL'), NYLON = sku('SUP-NYLON')
  const CASH = find(boxes, (b) => b.kind === 'CASH', 'cash box').id
  const PETTY = find(boxes, (b) => b.kind === 'PETTY', 'petty cash').id

  // ---------- money accounts and opening balances ----------
  step = 'bank accounts'
  const MELLAT = idOf(await post('/master/bank-accounts', { code: '1', bankName: 'ملت', accountNumber: '4455667788', sheba: 'IR120120000000004455667788', openingBalance: 25000000000, description: 'حساب اصلی' }))
  const MELLI = idOf(await post('/master/bank-accounts', { code: '2', bankName: 'ملی', accountNumber: '0101234567001', sheba: 'IR400170000000101234567001', openingBalance: 8000000000, description: 'حساب فروش' }))
  const SADERAT = idOf(await post('/master/bank-accounts', { code: '3', bankName: 'صادرات شیراز', accountNumber: '0309988776', openingBalance: 3000000000, description: 'خرید شیراز' }))
  step = 'cash boxes'
  await put(`/master/cash-boxes/${CASH}`, { name: 'صندوق نقدی', kind: 'CASH', openingBalance: 600000000 })
  await put(`/master/cash-boxes/${PETTY}`, { name: 'تنخواه', kind: 'PETTY', openingBalance: 80000000 })

  step = 'holiday'
  await post('/master/holidays', { day: '2026-10-29', title: 'تعطیلی شرکت - سرویس خط تولید' })

  // ---------- people ----------
  step = 'parties'
  const party = async (p) => idOf(await post('/parties', p))
  const S_RAEISI = await party({ fullName: 'مرتضی رییسی', isSupplier: true, phone: '09121234567', province: 'تهران', city: 'قرچک', commodityId: ALMOND, notes: 'تأمین‌کننده اصلی بادام' })
  const S_DAMGHAN = await party({ fullName: 'حسن صادقی (باغدار دامغان)', isSupplier: true, phone: '09123456780', province: 'سمنان', city: 'دامغان', commodityId: PISTACHIO, accountNumber: '6037991122334455' })
  const S_TUYSERKAN = await party({ fullName: 'تعاونی گردوی تویسرکان', isSupplier: true, personType: 'LEGAL', economicCode: '411122233344', phone: '08134567890', province: 'همدان', city: 'تویسرکان', commodityId: WALNUT })
  const S_PACK = await party({ fullName: 'کارتن‌سازی البرز', isSupplier: true, personType: 'LEGAL', economicCode: '411555666777', phone: '02634445566', province: 'البرز', city: 'کرج' })
  const S_SHIRAZ = await party({ fullName: 'رضا کشاورز', isSupplier: true, phone: '09171112233', province: 'فارس', city: 'شیراز', commodityId: ALMOND })
  const C_HYPER = await party({ fullName: 'فروشگاه‌های زنجیره‌ای آفتاب', isCustomer: true, personType: 'LEGAL', economicCode: '411000111222', nationalCode: '10101234567', phone: '02188776655', province: 'تهران', city: 'تهران', creditLimit: 3000000000 })
  const C_TAVAKOLI = await party({ fullName: 'آجیل‌فروشی توکلی', isCustomer: true, phone: '09125556677', province: 'تهران', city: 'تهران', creditLimit: 2000000000 })
  const C_ISFAHAN = await party({ fullName: 'پخش خشکبار سپاهان', isCustomer: true, personType: 'LEGAL', economicCode: '411333444555', phone: '03132223344', province: 'اصفهان', city: 'اصفهان', creditLimit: 4000000000 })
  const C_FEED = await party({ fullName: 'دامداری نوری', isCustomer: true, phone: '09139998877', province: 'تهران', city: 'ورامین', notes: 'خریدار پوست بادام برای خوراک دام' })
  const C_EXPORT = await party({ fullName: 'Gulf Nuts Trading LLC', isCustomer: true, personType: 'LEGAL', phone: '+97141234567', province: 'دبی', city: 'دبی', notes: 'مشتری صادراتی' })
  const C_BOTH = await party({ fullName: 'بازرگانی امین', isCustomer: true, isSupplier: true, phone: '09351234567', province: 'تهران', city: 'تهران', creditLimit: 1000000000 })
  await party({ fullName: 'آجیل مهرگان (غیرفعال)', isCustomer: true, phone: '09120000000', active: false })

  step = 'users'
  await post('/users', { username: 'esmat', fullName: 'عصمت الله محمدی', role: 'WAREHOUSE', password: 'Keeper-Test-1405', warehouseIds: [RAW, PROD, SUP] })
  await post('/users', { username: 'molavi', fullName: 'انباردار مولوی', role: 'WAREHOUSE', password: 'Keeper-Test-1405', warehouseIds: [MOLAVI] })
  await post('/users', { username: 'hesab', fullName: 'زهرا احمدی', role: 'ACCOUNTANT', password: 'Account-Test-1405' })

  // ---------- opening stock (1 Khordad 1405, the first day of the fiscal year) ----------
  step = 'opening stock'
  const D0 = '2026-05-22'
  await post('/stock/opening', { warehouseId: MOLAVI, docDate: D0, commodityId: ALMOND, productTypeId: T.g1, varietyId: variety(ALMOND, 'مامایی'), quantity: 300, packs: 30, unitPrice: 5800000, countValue: 95 })
  await post('/stock/opening', { warehouseId: MOLAVI, docDate: D0, commodityId: PISTACHIO, productTypeId: T.g1, varietyId: variety(PISTACHIO, 'کله قوچی'), quantity: 120, packs: 12, unitPrice: 10500000 })
  await post('/stock/opening', { warehouseId: SUP, docDate: D0, productId: CARTON, quantity: 200, unitPrice: 450000 })
  await post('/stock/opening', { warehouseId: SUP, docDate: D0, productId: BAG20, quantity: 150, unitPrice: 120000 })
  await post('/stock/opening', { warehouseId: SUP, docDate: D0, productId: BAG35, quantity: 100, unitPrice: 140000 })
  await post('/stock/opening', { warehouseId: SUP, docDate: D0, productId: NYLON, quantity: 500, unitPrice: 15000 })

  // ---------- receipts, QC and purchase invoices ----------
  const lineIds = async (waybillId) => (await get(`/waybills/${waybillId}`)).lines
  async function receive(label, wb, qc, invoice) {
    step = label
    const id = idOf(note(await post('/waybills', { direction: 'IN', ...wb })))
    const lines = await lineIds(id)
    if (qc) for (const [i, q] of qc.entries()) note(await post('/qc', { lotId: lines[i].lotId, warehouseId: wb.warehouseId, docDate: wb.docDate, stage: 'INCOMING', decision: 'ACCEPTED', ...q }))
    let inv
    if (invoice) inv = idOf(note(await post('/invoices/purchase', { waybillId: id, docDate: wb.docDate, priceFinal: invoice.final, description: invoice.description,
      lines: lines.map((l, i) => ({ lineId: l.id, unitPrice: invoice.prices[i] })) })))
    return { id, lines, lots: lines.map((l) => l.lotId), invoice: inv }
  }

  // ---------- Khordad to Shahrivar: one full cycle a month, all settled, so the monthly charts have history ----------
  const pay = async (invoiceId, docDate, via) => {
    const total = Number((await get(`/invoices/${invoiceId}`)).totalRial)
    await post('/treasury/payments', { invoiceId, docDate, amount: total, ...via })
  }
  // Splits a net weight over output grades; the last grade takes the rounding remainder.
  const split = (net, grades) => {
    let left = net
    return grades.map((g, i) => {
      const q = i === grades.length - 1 ? left : Math.round(net * g.ratio)
      left -= q
      const { ratio, packWeight, ...rest } = g
      return { ...rest, quantity: q, packs: Math.max(1, Math.ceil(q / packWeight)) }
    })
  }
  const almondGrades = [
    { productTypeId: T.shell, packCategory: 'BAG', ratio: 0.5, packWeight: 6 },
    { productTypeId: T.g1, packCategory: 'CARTON', ratio: 0.4, packWeight: 10, packSupplyId: CARTON, countValue: 92 },
    { productTypeId: T.g2, packCategory: 'BAG', ratio: 0.06, packWeight: 20, packSupplyId: BAG20, countValue: 110 },
    { productTypeId: T.lepe, packCategory: 'UNPACKED', ratio: 0.03, packWeight: 1000 },
    { productTypeId: T.waste, packCategory: 'DESTROY', ratio: 0.01, packWeight: 1000 }]
  const pistachioGrades = [
    { productTypeId: T.g1, packCategory: 'CARTON', ratio: 0.52, packWeight: 10, packSupplyId: CARTON, countValue: 30 },
    { productTypeId: T.eye, packCategory: 'BAG', ratio: 0.1, packWeight: 20, packSupplyId: BAG20 },
    { productTypeId: T.shell, packCategory: 'BAG', ratio: 0.35, packWeight: 6 },
    { productTypeId: T.waste, packCategory: 'DESTROY', ratio: 0.03, packWeight: 1000 }]
  const walnutGrades = [
    { productTypeId: T.g1, packCategory: 'CARTON', ratio: 0.38, packWeight: 10, packSupplyId: CARTON },
    { productTypeId: T.g2, packCategory: 'BAG', ratio: 0.07, packWeight: 20, packSupplyId: BAG20 },
    { productTypeId: T.shell, packCategory: 'BAG', ratio: 0.54, packWeight: 6 },
    { productTypeId: T.waste, packCategory: 'DESTROY', ratio: 0.01, packWeight: 1000 }]

  async function month(m) {
    const r = await receive(`${m.name} receipt`, { docDate: m.receive, warehouseId: RAW, partyId: m.supplier, transportCost: m.transport, driverName: 'اکبر رحیمی', vehiclePlate: '24ع356-ایران11',
      lines: [{ commodityId: m.commodity, productTypeId: T.withShell, varietyId: m.variety, grossWeight: m.gross, bags: m.bags }] },
    [{ wasteWeight: m.waste, kil: m.kil, countValue: m.count }], { final: true, prices: [m.price] })
    await pay(r.invoice, m.payPurchase, { bankAccountId: MELLAT })
    const net = m.gross - m.waste
    const p = await produce(`${m.name} production`, { docDate: m.produce, outputWarehouseId: PROD, startTime: '08:00', operator: 'محمد فصیحی',
      inputs: [{ lotId: r.lots[0], warehouseId: RAW, quantity: net, bags: m.bags }] },
    { endTime: '16:00', sideCosts: m.sideCosts, outputs: split(net, m.grades) })
    await transfer(`${m.name} transfer`, m.produce, [{ lotId: p.lot('مغز درجه 1'), quantity: m.toMolavi, bags: m.toMolavi / 10 }])
    for (const s of m.sales) {
      const fromMolavi = s.type === 'مغز درجه 1'
      const sale = await sell(`${m.name} sale`, { docDate: s.date, warehouseId: fromMolavi ? MOLAVI : PROD, partyId: s.party, lines: [{ lotId: p.lot(s.type), quantity: s.qty, bags: Math.ceil(s.qty / 10) }] },
        { official: !!s.official, method: s.cash ? 'CASH' : 'MIXED', prices: [s.price] })
      await pay(sale.invoice, s.date, s.cash ? { cashBoxId: CASH } : { bankAccountId: MELLI })
    }
  }

  await receive('Khordad packaging', { docDate: '2026-05-24', warehouseId: SUP, partyId: S_PACK, transportCost: 1500000,
    lines: [{ productId: CARTON, grossWeight: 500 }, { productId: BAG20, grossWeight: 200 }] }, null, { final: true, prices: [420000, 115000] })
  // Old-crop almonds and walnuts in early summer, pistachio in Tir, then the new almond harvest in Shahrivar.
  await month({ name: 'Khordad', commodity: ALMOND, variety: variety(ALMOND, 'مامایی'), supplier: S_RAEISI, receive: '2026-05-25', payPurchase: '2026-05-30', produce: '2026-05-27',
    gross: 1212, bags: 120, waste: 12, kil: 0.25, count: 94, price: 1700000, transport: 15000000, sideCosts: 24000000, grades: almondGrades, toMolavi: 400, sales: [
      { date: '2026-06-03', party: C_HYPER, type: 'مغز درجه 1', qty: 250, price: 6000000, official: true },
      { date: '2026-06-10', party: C_FEED, type: 'پوست', qty: 550, price: 70000, cash: true },
      { date: '2026-06-16', party: C_ISFAHAN, type: 'مغز درجه 1', qty: 120, price: 6100000, official: true },
      { date: '2026-06-18', party: C_TAVAKOLI, type: 'مغز درجه 2', qty: 60, price: 3900000, cash: true }] })
  await month({ name: 'Tir', commodity: PISTACHIO, variety: variety(PISTACHIO, 'اکبری'), supplier: S_DAMGHAN, receive: '2026-06-24', payPurchase: '2026-07-01', produce: '2026-06-27',
    gross: 1212, bags: 120, waste: 12, kil: 0.3, count: 30, price: 4200000, transport: 20000000, sideCosts: 30000000, grades: pistachioGrades, toMolavi: 500, sales: [
      { date: '2026-07-04', party: C_TAVAKOLI, type: 'مغز درجه 1', qty: 170, price: 11000000 },
      { date: '2026-07-11', party: C_BOTH, type: 'چشمی', qty: 110, price: 6500000, cash: true },
      { date: '2026-07-15', party: C_HYPER, type: 'مغز درجه 1', qty: 200, price: 11200000, official: true },
      { date: '2026-07-19', party: C_FEED, type: 'پوست', qty: 400, price: 55000, cash: true }] })
  await month({ name: 'Mordad', commodity: WALNUT, variety: variety(WALNUT, 'چینی'), supplier: S_TUYSERKAN, receive: '2026-07-26', payPurchase: '2026-08-02', produce: '2026-07-29',
    gross: 1010, bags: 100, waste: 10, kil: 0.46, count: null, price: 1250000, transport: 12000000, sideCosts: 15000000, grades: walnutGrades, toMolavi: 300, sales: [
      { date: '2026-08-05', party: C_ISFAHAN, type: 'مغز درجه 1', qty: 200, price: 5200000, official: true },
      { date: '2026-08-12', party: C_FEED, type: 'پوست', qty: 520, price: 40000, cash: true },
      { date: '2026-08-17', party: C_HYPER, type: 'مغز درجه 1', qty: 90, price: 5300000, official: true }] })
  await month({ name: 'Shahrivar', commodity: ALMOND, variety: variety(ALMOND, 'شاهرودی'), supplier: S_RAEISI, receive: '2026-08-26', payPurchase: '2026-09-02', produce: '2026-08-30',
    gross: 2525, bags: 250, waste: 25, kil: 0.25, count: 90, price: 1750000, transport: 35000000, sideCosts: 50000000, grades: almondGrades, toMolavi: 900, sales: [
      { date: '2026-09-03', party: C_HYPER, type: 'مغز درجه 1', qty: 450, price: 6400000, official: true },
      { date: '2026-09-08', party: C_ISFAHAN, type: 'مغز درجه 1', qty: 300, price: 6350000, official: true },
      { date: '2026-09-12', party: C_FEED, type: 'پوست', qty: 1200, price: 75000, cash: true },
      { date: '2026-09-16', party: C_TAVAKOLI, type: 'مغز درجه 2', qty: 120, price: 4000000, cash: true },
      { date: '2026-09-19', party: C_BOTH, type: 'لپه', qty: 70, price: 3000000, cash: true }] })

  const rAlmond = await receive('receipt almond', { docDate: '2026-09-27', warehouseId: RAW, partyId: S_RAEISI, transportCost: 30000000, driverName: 'اکبر رحیمی', vehiclePlate: '24ع356-ایران11',
    lines: [{ commodityId: ALMOND, productTypeId: T.withShell, varietyId: variety(ALMOND, 'شاهرودی'), grossWeight: 2020, bags: 200 }] },
    [{ wasteWeight: 20, kil: 0.252, countValue: 90 }], { final: false, prices: [1800000], description: 'قیمت موقت تا تسویه آخر فصل' })

  const rPistachio = await receive('receipt pistachio', { docDate: '2026-10-04', warehouseId: RAW, partyId: S_DAMGHAN, transportCost: 18000000, driverName: 'مهدی کریمی', vehiclePlate: '35ج741-ایران36',
    lines: [{ commodityId: PISTACHIO, productTypeId: T.withShell, varietyId: variety(PISTACHIO, 'اکبری'), grossWeight: 1015, bags: 100 }] },
    [{ wasteWeight: 15, kil: 0.31, countValue: 28 }], { final: true, prices: [4500000] })

  const rWalnut = await receive('receipt walnut', { docDate: '2026-10-11', warehouseId: RAW, partyId: S_TUYSERKAN, transportCost: 12000000, driverName: 'علی نظری', vehiclePlate: '62ب198-ایران18',
    lines: [{ commodityId: WALNUT, productTypeId: T.withShell, varietyId: variety(WALNUT, 'ایرانی'), grossWeight: 808, bags: 80 }] },
    [{ wasteWeight: 8, kil: 0.45 }], { final: false, prices: [1300000] })

  await receive('receipt packaging', { docDate: '2026-10-02', warehouseId: SUP, partyId: S_PACK, transportCost: 2000000,
    lines: [{ productId: CARTON, grossWeight: 400 }, { productId: BAG20, grossWeight: 200 }, { productId: BAG15, grossWeight: 100 }, { productId: LABEL, grossWeight: 1500 }] },
    null, { final: true, prices: [480000, 125000, 110000, 9000] })

  const rShiraz = await receive('receipt Shiraz', { docDate: '2026-10-18', warehouseId: SHIRAZ, partyId: S_SHIRAZ, transportCost: 0,
    lines: [{ commodityId: ALMOND, productTypeId: T.kernel, varietyId: variety(ALMOND, 'ربیع'), grossWeight: 252, bags: 10 }] },
    [{ wasteWeight: 2, countValue: 100 }], { final: true, prices: [5200000] })

  const rAlmond2 = await receive('receipt almond 2', { docDate: '2026-11-04', warehouseId: RAW, partyId: S_RAEISI, transportCost: 22000000, driverName: 'اکبر رحیمی', vehiclePlate: '24ع356-ایران11',
    lines: [{ commodityId: ALMOND, productTypeId: T.withShell, varietyId: variety(ALMOND, 'مامایی'), grossWeight: 1512, bags: 150 },
      { commodityId: ALMOND, productTypeId: T.withShell, varietyId: variety(ALMOND, 'سنگی'), grossWeight: 505, bags: 50 }] },
    // The second line is partly sent back to the supplier at QC.
    [{ wasteWeight: 12, kil: 0.24, countValue: 92 }, { wasteWeight: 5, kil: 0.3, decision: 'PARTIAL', rejectedWeight: 30, rejectedBags: 3, note: 'سه کیسه کرم‌زده مرجوع شد' }],
    { final: false, prices: [1900000, 1500000] })

  // Arrived today, not checked or invoiced yet: shows up as waiting for QC and invoice.
  await receive('receipt waiting', { docDate: '2026-11-07', warehouseId: RAW, partyId: C_BOTH, transportCost: 5000000, driverName: 'سعید مرادی', vehiclePlate: '14د522-ایران22',
    lines: [{ commodityId: PISTACHIO, productTypeId: T.withShell, varietyId: variety(PISTACHIO, 'کله قوچی'), grossWeight: 410, bags: 40 }] }, null, null)

  // A receipt typed by mistake and voided.
  step = 'voided receipt'
  const wrong = idOf(await post('/waybills', { direction: 'IN', docDate: '2026-10-12', warehouseId: RAW, partyId: S_TUYSERKAN, lines: [{ commodityId: WALNUT, productTypeId: T.withShell, varietyId: variety(WALNUT, 'ایرانی'), grossWeight: 80, bags: 8 }] }))
  await post(`/waybills/${wrong}/void`)

  // ---------- production ----------
  async function produce(label, start, complete) {
    step = label
    const run = idOf(note(await post('/production', start)))
    if (!complete) return { run }
    note(await post(`/production/${run}/complete`, complete))
    const outs = (await get(`/production/${run}`)).outputs
    const lot = (typeName) => find(outs, (o) => o.productType === typeName, label + ' output ' + typeName).lotId
    return { run, lot }
  }

  const pAlmond = await produce('production almond', { docDate: '2026-09-30', outputWarehouseId: PROD, startTime: '08:00', operator: 'محمد فصیحی',
    inputs: [{ lotId: rAlmond.lots[0], warehouseId: RAW, quantity: 2000, bags: 200 }] },
  { endTime: '16:30', sideCosts: 45000000, outputs: [
    { productTypeId: T.shell, packCategory: 'BAG', quantity: 1000, packs: 170 },
    { productTypeId: T.g1, packCategory: 'CARTON', quantity: 800, packs: 80, packSupplyId: CARTON, countValue: 90 },
    { productTypeId: T.g2, packCategory: 'BAG', quantity: 130, packs: 7, packSupplyId: BAG20, countValue: 110 },
    { productTypeId: T.lepe, packCategory: 'UNPACKED', quantity: 62, packs: 1 },
    { productTypeId: T.waste, packCategory: 'DESTROY', quantity: 8, packs: 1 }] })

  const pPistachio = await produce('production pistachio', { docDate: '2026-10-06', outputWarehouseId: PROD, startTime: '08:30', operator: 'رحمان نوری',
    inputs: [{ lotId: rPistachio.lots[0], warehouseId: RAW, quantity: 1000, bags: 100 }] },
  { endTime: '15:00', sideCosts: 25000000, outputs: [
    { productTypeId: T.g1, packCategory: 'CARTON', quantity: 520, packs: 52, packSupplyId: CARTON, countValue: 28 },
    { productTypeId: T.eye, packCategory: 'BAG', quantity: 100, packs: 5, packSupplyId: BAG20 },
    { productTypeId: T.shell, packCategory: 'BAG', quantity: 350, packs: 60 },
    { productTypeId: T.waste, packCategory: 'DESTROY', quantity: 30, packs: 1 }] })

  const pWalnut = await produce('production walnut', { docDate: '2026-10-13', outputWarehouseId: PROD, startTime: '08:00', operator: 'عصمت الله محمدی',
    inputs: [{ lotId: rWalnut.lots[0], warehouseId: RAW, quantity: 800, bags: 80 }] },
  { endTime: '17:00', sideCosts: 18000000, outputs: [
    { productTypeId: T.g1, packCategory: 'CARTON', quantity: 300, packs: 30, packSupplyId: CARTON },
    { productTypeId: T.g2, packCategory: 'BAG', quantity: 54, packs: 3, packSupplyId: BAG20 },
    { productTypeId: T.shell, packCategory: 'BAG', quantity: 440, packs: 75 },
    { productTypeId: T.waste, packCategory: 'DESTROY', quantity: 6, packs: 1 }] })

  // A run with a weight difference above the tolerance: saved with a warning.
  await produce('production with weight gap', { docDate: '2026-11-05', outputWarehouseId: PROD, startTime: '08:00', operator: 'محمد فصیحی',
    inputs: [{ lotId: rAlmond2.lots[1], warehouseId: RAW, quantity: 470, bags: 47 }] },
  { endTime: '13:00', sideCosts: 9000000, outputs: [
    { productTypeId: T.g1, packCategory: 'CARTON', quantity: 180, packs: 18, packSupplyId: CARTON, countValue: 105 },
    { productTypeId: T.shell, packCategory: 'BAG', quantity: 260, packs: 45 },
    { productTypeId: T.waste, packCategory: 'DESTROY', quantity: 4, packs: 1 }] })

  // Started today and still running.
  await produce('production in progress', { docDate: '2026-11-07', outputWarehouseId: PROD, startTime: '08:15', operator: 'رحمان نوری',
    inputs: [{ lotId: rAlmond2.lots[0], warehouseId: RAW, quantity: 700, bags: 70 }] })

  step = 'output QC'
  await post('/qc', { lotId: pAlmond.lot('مغز درجه 1'), warehouseId: PROD, docDate: '2026-10-01', stage: 'OUTPUT', decision: 'ACCEPTED', countValue: 90, kil: 0.25 })
  await post('/qc', { lotId: pWalnut.lot('مغز درجه 2'), warehouseId: PROD, docDate: '2026-10-14', stage: 'OUTPUT', decision: 'ACCEPTED', gradeNote: 'رنگ مغز تیره؛ مناسب قنادی', note: 'فروش فقط به صنف قنادی' })

  // ---------- transfers to the Molavi shop ----------
  async function transfer(label, date, lines) { step = label; return idOf(note(await post('/waybills', { direction: 'TRANSFER', docDate: date, warehouseId: PROD, toWarehouseId: MOLAVI, transportCost: 0, driverName: 'وانت شرکت', lines }))) }
  await transfer('transfer almond', '2026-10-02', [{ lotId: pAlmond.lot('مغز درجه 1'), quantity: 500, bags: 50 }, { lotId: pAlmond.lot('مغز درجه 2'), quantity: 60, bags: 3 }])
  await transfer('transfer pistachio', '2026-10-08', [{ lotId: pPistachio.lot('مغز درجه 1'), quantity: 350, bags: 35 }])
  await transfer('transfer walnut', '2026-10-15', [{ lotId: pWalnut.lot('مغز درجه 1'), quantity: 200, bags: 20 }])

  // ---------- sales ----------
  async function sell(label, wb, inv) {
    step = label
    const id = idOf(note(await post('/waybills', { direction: 'OUT', ...wb })))
    if (!inv) return { waybill: id }
    const lines = await lineIds(id)
    const r = note(await post('/invoices/sale', { waybillId: id, docDate: wb.docDate, official: inv.official ?? false, paymentMethod: inv.method, description: inv.description,
      lines: lines.map((l, i) => ({ lineId: l.id, unitPrice: inv.prices[i] })) }))
    return { waybill: id, invoice: idOf(r), lines }
  }
  const pistOpening = (await get(`/stock/lots?warehouseId=${MOLAVI}`)).find((l) => l.source === 'OPENING' && l.commodity === 'پسته').lotId
  const almOpening = (await get(`/stock/lots?warehouseId=${MOLAVI}`)).find((l) => l.source === 'OPENING' && l.commodity === 'بادام').lotId

  const s1 = await sell('sale hyper', { docDate: '2026-10-05', warehouseId: MOLAVI, partyId: C_HYPER, driverName: 'پیک', lines: [{ lotId: pAlmond.lot('مغز درجه 1'), quantity: 200, bags: 20 }, { lotId: almOpening, quantity: 100, bags: 10 }] },
    { official: true, method: 'MIXED', prices: [6500000, 6300000] })
  const s2 = await sell('sale tavakoli', { docDate: '2026-10-09', warehouseId: MOLAVI, partyId: C_TAVAKOLI, lines: [{ lotId: pPistachio.lot('مغز درجه 1'), quantity: 100, bags: 10 }] },
    { method: 'CASH', prices: [12000000] })
  const s3 = await sell('sale shells', { docDate: '2026-10-12', warehouseId: PROD, partyId: C_FEED, lines: [{ lotId: pAlmond.lot('پوست'), quantity: 900, bags: 150 }, { lotId: pPistachio.lot('پوست'), quantity: 300, bags: 50 }] },
    { method: 'CASH', prices: [80000, 60000] })
  const s4 = await sell('sale isfahan', { docDate: '2026-10-20', warehouseId: MOLAVI, partyId: C_ISFAHAN, transportCost: 15000000, lines: [{ lotId: pWalnut.lot('مغز درجه 1'), quantity: 120, bags: 12 }, { lotId: pistOpening, quantity: 80, bags: 8 }] },
    { official: true, method: 'CHECK', prices: [5500000, 11500000] })
  const s5 = await sell('sale over credit', { docDate: '2026-11-01', warehouseId: MOLAVI, partyId: C_TAVAKOLI, lines: [{ lotId: pPistachio.lot('مغز درجه 1'), quantity: 150, bags: 15 }, { lotId: pAlmond.lot('مغز درجه 2'), quantity: 40, bags: 2 }] },
    { method: 'CHECK', prices: [12500000, 4200000] })
  const s6 = await sell('sale amin', { docDate: '2026-11-03', warehouseId: PROD, partyId: C_BOTH, lines: [{ lotId: pPistachio.lot('چشمی'), quantity: 100, bags: 5 }, { lotId: pWalnut.lot('مغز درجه 2'), quantity: 30, bags: 2 }] },
    { method: 'CASH', prices: [7000000, 3500000] })
  // Goods left today; the invoice is not issued yet.
  await sell('sale not invoiced', { docDate: '2026-11-07', warehouseId: MOLAVI, partyId: C_HYPER, lines: [{ lotId: pAlmond.lot('مغز درجه 1'), quantity: 100, bags: 10 }] })

  step = 'sale correction'
  const sWrong = await sell('sale to correct', { docDate: '2026-10-22', warehouseId: MOLAVI, partyId: C_TAVAKOLI, lines: [{ lotId: almOpening, quantity: 50, bags: 5 }] }, { method: 'CASH', prices: [5000000] })
  step = 'sale correction'
  const s7 = idOf(await post(`/invoices/${sWrong.invoice}/correct`, { docDate: '2026-10-22', description: 'اصلاح قیمت', lines: [{ lineId: sWrong.lines[0].id, unitPrice: 6200000 }] }))

  step = 'sale return'
  const s1Inv = await get(`/invoices/${s1.invoice}`)
  await post('/invoices/sale-return', { saleInvoiceId: s1.invoice, warehouseId: MOLAVI, docDate: '2026-10-08', description: 'کارتن آسیب‌دیده', lines: [{ lineId: s1Inv.lines[0].id, quantity: 20 }] })

  step = 'proforma'
  await post('/invoices/proforma', { partyId: C_EXPORT, docDate: '2026-11-02', currency: 'USD', exchangeRate: 980000, description: 'پیش‌فاکتور صادراتی - تحویل FOB بندرعباس',
    lines: [{ commodityId: PISTACHIO, productTypeId: T.g1, varietyId: variety(PISTACHIO, 'اکبری'), quantity: 2000, unitPrice: 14 },
      { commodityId: ALMOND, productTypeId: T.g1, varietyId: variety(ALMOND, 'شاهرودی'), quantity: 1000, unitPrice: 7.5 }], discount: 500 })
  await post('/invoices/proforma', { partyId: C_HYPER, docDate: '2026-11-06', lines: [{ commodityId: WALNUT, productTypeId: T.g1, varietyId: variety(WALNUT, 'ایرانی'), quantity: 300, unitPrice: 5600000 }] })

  // ---------- receipts and payments on invoices ----------
  step = 'payments'
  await post('/treasury/payments', { invoiceId: s1.invoice, docDate: '2026-10-05', amount: 800000000, bankAccountId: MELLI })
  await post('/treasury/payments', { invoiceId: s2.invoice, docDate: '2026-10-09', amount: 1200000000, bankAccountId: MELLI })
  await post('/treasury/payments', { invoiceId: s3.invoice, docDate: '2026-10-12', amount: 90000000, cashBoxId: CASH })
  await post('/treasury/payments', { invoiceId: s6.invoice, docDate: '2026-11-03', amount: 400000000, cashBoxId: CASH })
  await post('/treasury/payments', { invoiceId: rPistachio.invoice, docDate: '2026-10-05', amount: 2500000000, bankAccountId: MELLAT })
  await post('/treasury/payments', { invoiceId: rPistachio.invoice, docDate: '2026-10-20', amount: 1500000000, bankAccountId: MELLAT })
  await post('/treasury/payments', { invoiceId: rShiraz.invoice, docDate: '2026-10-18', amount: 1300000000, bankAccountId: SADERAT })
  await post('/treasury/payments', { invoiceId: rAlmond.invoice, docDate: '2026-10-01', amount: 1000000000, bankAccountId: MELLAT })

  // ---------- checks ----------
  step = 'checks'
  const check = async (c) => idOf(await post('/checks', c))
  const status = (id, s) => post(`/checks/${id}/status`, s)
  // Received and cleared.
  const c1 = await check({ direction: 'RECEIVED', checkNumber: '782341', amount: 1000000000, dueDate: '2026-10-25', partyId: C_HYPER, invoiceId: s1.invoice, bankName: 'تجارت', sayadId: '1234567890123456' })
  await status(c1, { status: 'IN_COLLECTION', bankAccountId: MELLI, docDate: '2026-10-20' })
  await status(c1, { status: 'CLEARED', bankAccountId: MELLI, docDate: '2026-10-25' })
  // Received, deposited, waiting.
  const c2 = await check({ direction: 'RECEIVED', checkNumber: '445120', amount: 700000000, dueDate: '2026-11-08', partyId: C_ISFAHAN, invoiceId: s4.invoice, bankName: 'سپه' })
  await status(c2, { status: 'IN_COLLECTION', bankAccountId: MELLI, docDate: '2026-11-06' })
  // Received, still in the drawer, due soon and later.
  await check({ direction: 'RECEIVED', checkNumber: '445121', amount: 1000000000, dueDate: '2026-12-08', partyId: C_ISFAHAN, invoiceId: s4.invoice, bankName: 'سپه' })
  await check({ direction: 'RECEIVED', checkNumber: '901002', amount: 1000000000, dueDate: '2026-11-09', partyId: C_TAVAKOLI, invoiceId: s5.invoice, bankName: 'پاسارگاد' })
  await check({ direction: 'RECEIVED', checkNumber: '901003', amount: 1000000000, dueDate: '2026-12-10', partyId: C_TAVAKOLI, invoiceId: s5.invoice, bankName: 'پاسارگاد' })
  // Bounced: the debt goes back on the customer.
  const c6 = await check({ direction: 'RECEIVED', checkNumber: '330987', amount: 150000000, dueDate: '2026-10-28', partyId: C_BOTH, bankName: 'رسالت' })
  await status(c6, { status: 'IN_COLLECTION', bankAccountId: MELLI, docDate: '2026-10-27' })
  await status(c6, { status: 'BOUNCED', docDate: '2026-10-28' })
  // A customer's check passed on to a supplier.
  const c7 = await check({ direction: 'RECEIVED', checkNumber: '556677', amount: 500000000, dueDate: '2026-11-20', partyId: C_HYPER, invoiceId: s1.invoice, bankName: 'ملت' })
  await status(c7, { status: 'SPENT', endorsedPartyId: S_RAEISI, endorsedInvoiceId: rAlmond.invoice, docDate: '2026-10-15' })
  // Our own checks to suppliers: one cleared, one due in two days, one later.
  const c8 = await check({ direction: 'ISSUED', checkNumber: '100201', amount: 800000000, dueDate: '2026-10-30', partyId: S_TUYSERKAN, invoiceId: rWalnut.invoice, bankAccountId: MELLAT })
  await status(c8, { status: 'CLEARED', docDate: '2026-10-30' })
  await check({ direction: 'ISSUED', checkNumber: '100202', amount: 600000000, dueDate: '2026-11-09', partyId: S_RAEISI, invoiceId: rAlmond.invoice, bankAccountId: MELLAT })
  await check({ direction: 'ISSUED', checkNumber: '100203', amount: 1500000000, dueDate: '2026-12-05', partyId: S_RAEISI, invoiceId: rAlmond2.invoice, bankAccountId: MELLAT })
  await check({ direction: 'ISSUED', checkNumber: '100204', amount: 300000000, dueDate: '2026-11-15', partyId: S_PACK, bankAccountId: MELLAT })

  // ---------- treasury: expenses, income, transfers ----------
  step = 'treasury'
  const tx = (t) => post('/treasury/tx', t)
  await tx({ category: 'EXPENSE', docDate: '2026-09-25', amount: 350000000, bankAccountId: MELLAT, expenseAccountId: acc('5202'), costCenterId: center('مولوی'), description: 'اجاره مغازه مولوی - مهر' })
  await tx({ category: 'EXPENSE', docDate: '2026-10-24', amount: 350000000, bankAccountId: MELLAT, expenseAccountId: acc('5202'), costCenterId: center('مولوی'), description: 'اجاره مغازه مولوی - آبان' })
  await tx({ category: 'EXPENSE', docDate: '2026-10-10', amount: 42000000, bankAccountId: MELLAT, expenseAccountId: acc('5203'), costCenterId: center('قرچک'), description: 'قبض برق کارخانه' })
  await tx({ category: 'EXPENSE', docDate: '2026-10-29', amount: 65000000, cashBoxId: CASH, expenseAccountId: acc('5204'), costCenterId: center('تولید'), description: 'تعمیر دستگاه پوست‌گیر' })
  await tx({ category: 'EXPENSE', docDate: '2026-10-20', amount: 15000000, cashBoxId: PETTY, expenseAccountId: acc('5205'), costCenterId: center('مولوی'), description: 'کرایه ارسال بار اصفهان' })
  await tx({ category: 'EXPENSE', docDate: '2026-10-15', amount: 3500000, cashBoxId: PETTY, expenseAccountId: acc('5206'), costCenterId: center('اداری'), description: 'پذیرایی و آبدارخانه' })
  await tx({ category: 'EXPENSE', docDate: '2026-10-31', amount: 450000, bankAccountId: MELLI, expenseAccountId: acc('5207'), costCenterId: center('اداری'), description: 'کارمزد انتقال پایا' })
  await tx({ category: 'INCOME', docDate: '2026-10-26', amount: 25000000, cashBoxId: CASH, expenseAccountId: acc('5206'), description: 'فروش کیسه‌های خالی و ضایعات کارتن' })
  await tx({ category: 'PARTY', direction: 'OUT', docDate: '2026-11-02', amount: 200000000, bankAccountId: MELLAT, partyId: S_DAMGHAN, description: 'پیش‌پرداخت محموله بعدی پسته' })
  await tx({ category: 'PARTY', direction: 'IN', docDate: '2026-11-05', amount: 150000000, cashBoxId: CASH, partyId: C_BOTH, description: 'تسویه چک برگشتی به صورت نقد' })
  await post('/treasury/transfer', { docDate: '2026-10-01', amount: 200000000, fromBankAccountId: MELLAT, toCashBoxId: CASH, description: 'برداشت برای صندوق' })
  await post('/treasury/transfer', { docDate: '2026-10-16', amount: 30000000, fromCashBoxId: CASH, toCashBoxId: PETTY, description: 'شارژ تنخواه' })
  await post('/treasury/transfer', { docDate: '2026-10-28', amount: 1000000000, fromBankAccountId: MELLI, toBankAccountId: MELLAT })
  const wrongTx = idOf(await tx({ category: 'EXPENSE', docDate: '2026-10-29', amount: 9999999, cashBoxId: CASH, expenseAccountId: acc('5206'), description: 'ثبت اشتباه' }))
  await post(`/treasury/tx/${wrongTx}/void`)

  // ---------- inventory work ----------
  step = 'mix'
  await post('/stock/mix', { warehouseId: PROD, docDate: '2026-10-16', packs: 4, note: 'یکی کردن لپه برای فروش فله', sources: [{ lotId: pAlmond.lot('لپه'), quantity: 62 }] })
  step = 'adjust'
  await post('/stock/adjust', { warehouseId: PROD, lotId: pAlmond.lot('مغز درجه 2'), quantity: -2, docDate: '2026-10-31', note: 'شمارش پایان ماه' })
  await post('/stock/adjust', { warehouseId: SUP, productId: CARTON, quantity: -5, docDate: '2026-10-31', note: 'کارتن پاره' })
  step = 'minimum stock'
  await put(`/products/${LABEL}`, { minStock: 3000 })
  await put(`/products/${CARTON}`, { minStock: 400 })
  await put(`/products/${BAG15}`, { minStock: 150 })

  step = 'finalize price'
  const raInv = await get(`/invoices/${rAlmond.invoice}`)
  await post(`/invoices/${rAlmond.invoice}/finalize-price`, { docDate: '2026-11-01', lines: raInv.lines.map((l) => ({ id: l.id, lineId: l.id, unitPrice: 1950000 })) })

  // ---------- manual vouchers ----------
  step = 'manual vouchers'
  const v = idOf(await post('/accounting/vouchers', { docDate: '2026-10-31', description: 'هزینه آب معوق مهر', lines: [{ accountId: acc('5203'), debit: 8000000, costCenterId: center('قرچک') }, { accountId: acc('1102'), credit: 8000000 }] }))
  await post(`/accounting/vouchers/${v}/correct`, { docDate: '2026-10-31', description: 'هزینه آب معوق مهر (اصلاحی)', lines: [{ accountId: acc('5203'), debit: 8500000, costCenterId: center('قرچک') }, { accountId: acc('1102'), credit: 8500000 }] })

  // ---------- personnel ----------
  step = 'employees'
  const emp = async (e) => idOf(await post('/hr/employees', e))
  const people = [
    await emp({ firstName: 'عصمت الله', lastName: 'محمدی', fatherName: 'غلامرضا', nationalCode: '0012345678', maritalStatus: 'MARRIED', children: 3, phone: '09121112233', position: 'سرپرست تولید', hireDate: '2019-04-21', birthDate: '1980-06-10', bankName: 'ملت', accountNumber: '6104337711223344', insuranceNumber: '1234567', insured: true, education: 'دیپلم', baseSalary: 260000000, branchId: branch('قرچک') }),
    await emp({ firstName: 'محمد', lastName: 'فصیحی', fatherName: 'حسین', nationalCode: '0023456789', maritalStatus: 'MARRIED', children: 1, phone: '09122223344', position: 'اپراتور خط', hireDate: '2022-08-23', birthDate: '1992-01-15', bankName: 'ملت', accountNumber: '6104337722334455', insured: true, baseSalary: 180000000, branchId: branch('قرچک') }),
    await emp({ firstName: 'رحمان', lastName: 'نوری', nationalCode: '0034567890', maritalStatus: 'SINGLE', children: 0, phone: '09123334455', position: 'اپراتور خط', hireDate: '2024-03-20', bankName: 'ملی', insured: true, baseSalary: 165000000, branchId: branch('قرچک') }),
    await emp({ firstName: 'مریم', lastName: 'کاظمی', nationalCode: '0045678901', maritalStatus: 'MARRIED', children: 2, phone: '09124445566', position: 'فروشنده', hireDate: '2021-10-23', bankName: 'ملت', insured: true, education: 'کارشناسی', baseSalary: 200000000, branchId: branch('مولوی') }),
    await emp({ firstName: 'زهرا', lastName: 'احمدی', nationalCode: '0056789012', maritalStatus: 'SINGLE', children: 0, phone: '09125556677', position: 'حسابدار', hireDate: '2023-05-22', bankName: 'ملت', insured: true, education: 'کارشناسی حسابداری', baseSalary: 240000000, branchId: branch('قرچک') }),
    await emp({ firstName: 'جواد', lastName: 'رضایی', nationalCode: '0067890123', maritalStatus: 'MARRIED', children: 1, phone: '09126667788', position: 'کارگر ساده', hireDate: '2026-09-23', insured: false, baseSalary: 140000000, branchId: branch('مولوی') }),
  ]

  step = 'payroll config'
  await put('/payroll/config/1405', { housingAllowance: 9000000, foodAllowance: 14000000, childAllowance: 7166184, lunchPerDay: 300000,
    taxBrackets: [{ upTo: 240000000, rate: 0 }, { upTo: 300000000, rate: 0.1 }, { upTo: 380000000, rate: 0.15 }, { upTo: 500000000, rate: 0.2 }, { upTo: null, rate: 0.3 }] })

  step = 'attendance'
  const att = (employeeId, day, a) => post('/hr/attendance', { employeeId, day, ...a })
  // Some irregular days before the bulk fill.
  await att(people[0], '2026-09-27', { in1: '07:30', out1: '19:00' })
  await att(people[0], '2026-10-04', { in1: '08:00', out1: '19:30' })
  await att(people[1], '2026-09-28', { in1: '08:45', out1: '17:00' })
  await att(people[1], '2026-10-11', { in1: '08:00', out1: '13:00', in2: '14:00', out2: '18:30' })
  await att(people[2], '2026-10-05', { in1: '09:30', out1: '17:00' })
  await att(people[3], '2026-10-12', { in1: '08:00', out1: '15:00' })
  await att(people[4], '2026-10-18', { in1: '08:00', out1: '18:00' })
  await att(people[0], '2026-11-01', { in1: '07:30', out1: '18:30' })
  await att(people[2], '2026-11-02', { in1: '08:00', out1: '16:00' })
  for (const e of people) await post('/hr/attendance/fill', { employeeId: e, from: '2026-09-23', to: '2026-11-06' })

  step = 'leaves'
  const leave = async (l, decision) => { const id = idOf(await post('/hr/leaves', l)); if (decision) await post(`/hr/leaves/${id}/decide`, { status: decision }); return id }
  await leave({ employeeId: people[2], type: 'ENTITLED_HOURLY', fromDate: '2026-10-05', fromTime: '08:00', toTime: '09:30', reason: 'کار بانکی' }, 'APPROVED')
  await leave({ employeeId: people[3], type: 'ENTITLED_HOURLY', fromDate: '2026-10-12', fromTime: '15:00', toTime: '17:00', reason: 'مدرسه فرزند' }, 'APPROVED')
  await leave({ employeeId: people[1], type: 'SICK_DAILY', fromDate: '2026-10-19', toDate: '2026-10-20', reason: 'سرماخوردگی' }, 'APPROVED')
  await leave({ employeeId: people[4], type: 'ENTITLED_DAILY', fromDate: '2026-11-10', toDate: '2026-11-12', reason: 'سفر' })
  await leave({ employeeId: people[5], type: 'ENTITLED_DAILY', fromDate: '2026-11-15', reason: 'کار شخصی' }, 'REJECTED')
  await leave({ employeeId: people[2], type: 'ENTITLED_HOURLY', fromDate: '2026-11-08', fromTime: '14:00', toTime: '17:00', reason: 'دندانپزشکی' })

  step = 'advances'
  const advance = async (a, decision) => { const id = idOf(await post('/hr/advances', a)); if (decision) await post(`/hr/advances/${id}/decide`, decision); return id }
  await advance({ employeeId: people[1], requestDate: '2026-10-08', requestedAmount: 50000000, reason: 'هزینه درمان' }, { status: 'APPROVED', approvedAmount: 40000000, cashBoxId: CASH, docDate: '2026-10-08' })
  await advance({ employeeId: people[3], requestDate: '2026-10-27', requestedAmount: 60000000, reason: 'شهریه مدرسه' }, { status: 'APPROVED', approvedAmount: 60000000, bankAccountId: MELLAT, docDate: '2026-10-28' })
  await advance({ employeeId: people[5], requestDate: '2026-11-04', requestedAmount: 30000000, reason: 'اجاره خانه' })
  await advance({ employeeId: people[2], requestDate: '2026-10-15', requestedAmount: 100000000 }, { status: 'REJECTED' })

  step = 'payroll'
  const mehr = idOf(await post('/payroll/runs', { year: 1405, month: 7 }))
  await post(`/payroll/runs/${mehr}/finalize`)
  await post(`/payroll/runs/${mehr}/pay`, { docDate: '2026-10-25', bankAccountId: MELLAT })
  await post('/payroll/runs', { year: 1405, month: 8 }) // draft, the month is still running

  // ---------- attachments (a scanned weighbridge slip and a signed invoice, as tiny images) ----------
  step = 'attachments'
  const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==', 'base64')
  const upload = async (url, name) => {
    const form = new FormData()
    form.append('file', new Blob([png], { type: 'image/png' }), name)
    const res = await fetch(BASE + '/api' + url, { method: 'POST', headers: { Authorization: 'Bearer ' + token }, body: form })
    if (!res.ok) throw new Error(`${step}: POST ${url} -> ${res.status} ${await res.text()}`)
  }
  await upload(`/attachments/waybill/${rAlmond.id}`, 'baskool-slip.png')
  await upload(`/attachments/waybill/${rAlmond.id}`, 'driver-bill.png')
  await upload(`/attachments/invoice/${s1.invoice}`, 'signed-invoice.png')

  console.log('Sample data loaded.')
  if (warnings.length) {
    console.log('\nWarnings the app gave along the way (expected: they are part of the samples):')
    for (const w of warnings) console.log('  - ' + w)
  }
}

main().catch((e) => { console.error('\nFailed at step "' + step + '":\n' + e.message); process.exitCode = 1 })
