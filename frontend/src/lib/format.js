import { toJalaali, toGregorian, isValidJalaaliDate } from 'jalaali-js'

export const faDigits = (s) => String(s).replace(/\d/g, (d) => '۰۱۲۳۴۵۶۷۸۹'[d])
export const enDigits = (s) => String(s).replace(/[۰-۹]/g, (d) => '۰۱۲۳۴۵۶۷۸۹'.indexOf(d)).replace(/[٠-٩]/g, (d) => '٠١٢٣٤٥٦٧٨٩'.indexOf(d))

const pad = (n) => String(n).padStart(2, '0')

export const todayIso = () => {
  const d = new Date()
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

/** ISO date to Jalali text, 2026-11-04 → 1405/08/13. */
export function toJ(iso) {
  if (!iso) return ''
  const [y, m, d] = String(iso).slice(0, 10).split('-').map(Number)
  const j = toJalaali(y, m, d)
  return `${j.jy}/${pad(j.jm)}/${pad(j.jd)}`
}

/** Jalali text to ISO date, or null when it isn't a real date. */
export function fromJ(text) {
  const parts = enDigits(text || '').trim().split(/[/\-.]/).map(Number)
  if (parts.length !== 3 || parts.some(Number.isNaN)) return null
  const [jy, jm, jd] = parts
  if (!isValidJalaaliDate(jy, jm, jd)) return null
  const g = toGregorian(jy, jm, jd)
  return `${g.gy}-${pad(g.gm)}-${pad(g.gd)}`
}

export const currentJalali = () => { const d = new Date(); return toJalaali(d.getFullYear(), d.getMonth() + 1, d.getDate()) }

export function num(v, digits = 3) {
  if (v === null || v === undefined || v === '') return ''
  const n = Number(v)
  if (Number.isNaN(n)) return String(v)
  return n.toLocaleString('fa-IR', { maximumFractionDigits: digits })
}
export const money = (v) => num(v, 0)
export const dateTime = (v) => {
  if (!v) return ''
  const s = String(v)
  return `${faDigits(toJ(s))} ${faDigits(s.slice(11, 16))}`
}
export const jdate = (v) => faDigits(toJ(v))
export const minutesToHours = (m) => {
  if (m === null || m === undefined) return ''
  const sign = m < 0 ? '-' : ''
  const a = Math.abs(m)
  return faDigits(`${sign}${Math.floor(a / 60)}:${pad(a % 60)}`)
}

export const MONTHS = ['فروردین', 'اردیبهشت', 'خرداد', 'تیر', 'مرداد', 'شهریور', 'مهر', 'آبان', 'آذر', 'دی', 'بهمن', 'اسفند']
export const WEEKDAYS = ['شنبه', 'یکشنبه', 'دوشنبه', 'سه‌شنبه', 'چهارشنبه', 'پنجشنبه', 'جمعه']

export const LABELS = {
  movement: {
    RECEIPT: 'ورود', ISSUE: 'خروج', PRODUCTION_OUT: 'خروج تولید', PRODUCTION_IN: 'ورود تولید', MIX_OUT: 'خروج میکس', MIX_IN: 'ورود میکس',
    TRANSFER_OUT: 'خروج انتقال', TRANSFER_IN: 'ورود انتقال', QC_WASTE: 'ضایعات تخلیه', RETURN_TO_SUPPLIER: 'مرجوعی به تأمین‌کننده', CUSTOMER_RETURN: 'مرجوعی از مشتری',
    SUPPLY_USE: 'مصرف در تولید', ADJUSTMENT: 'اصلاح موجودی', OPENING: 'اول دوره', VOID: 'ابطال',
  },
  pack: { BAG: 'کیسه', CARTON: 'کارتن', UNPACKED: 'کیسه‌نشده', DESTROY: 'امحا' },
  warehouseType: { RAW: 'مواد اولیه', PRODUCTION: 'تولید', SUPPLIES: 'ملزومات', FINISHED: 'بسته‌بندی آماده' },
  role: { SUPER_ADMIN: 'سوپر ادمین', ACCOUNTANT: 'حسابدار', WAREHOUSE: 'انباردار' },
  check: { RECEIVED: 'دریافت شده', IN_BOX: 'در صندوق موجود', IN_COLLECTION: 'در جریان وصول', SPENT: 'خرج شده', CLEARED: 'وصول شده', BOUNCED: 'برگشت خورده', VOID: 'ابطال شده', ISSUED: 'صادر شده' },
  leave: { ENTITLED_DAILY: 'استحقاقی روزانه', SICK_DAILY: 'استعلاجی روزانه', ENTITLED_HOURLY: 'استحقاقی ساعتی', SICK_HOURLY: 'استعلاجی ساعتی' },
  approval: { PENDING: 'در انتظار', APPROVED: 'تأیید', REJECTED: 'عدم تأیید' },
  price: { NONE: 'بدون قیمت', PROVISIONAL: 'موقت', FINAL: 'قطعی' },
  payMethod: { CASH: 'نقدی', CHECK: 'چکی', MIXED: 'نقدی و چکی', BANK: 'بانکی' },
  qc: { ACCEPTED: 'پذیرفته', PARTIAL: 'مرجوعی بخشی', REJECTED: 'مرجوع کامل' },
  accountType: { ASSET: 'دارایی', LIABILITY: 'بدهی', EQUITY: 'سرمایه', INCOME: 'درآمد', EXPENSE: 'هزینه' },
  accountLevel: { KOL: 'کل', MOEEN: 'معین', TAFSILI: 'تفصیلی' },
  voucherKind: { AUTO: 'خودکار', MANUAL: 'دستی', CORRECTION: 'اصلاحی', REVERSAL: 'برگشتی' },
  treasury: { EXPENSE: 'هزینه', INCOME: 'درآمد', PARTY: 'طرف حساب', TRANSFER: 'انتقال', INVOICE: 'بابت فاکتور', CHECK: 'چک', ADVANCE: 'مساعده', PAYROLL: 'حقوق' },
  invoiceKind: { PURCHASE: 'خرید', SALE: 'فروش', PROFORMA: 'پیش‌فاکتور', SALE_RETURN: 'مرجوعی فروش' },
}

export const optionsOf = (map) => Object.entries(map).map(([value, label]) => ({ value, label }))
