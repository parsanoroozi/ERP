# سامانه ERP، نسخه ۱

بک‌اند: Java 17، Spring Boot 3.3، PostgreSQL 15 (بدون ORM، با SQL مستقیم روی JdbcTemplate و مهاجرت با Flyway).
فرانت‌اند: React 18 با Vite و Ant Design، فارسی، راست‌به‌چپ، تقویم شمسی.

## اجرای محلی

پیش‌نیازها: JDK 17، Maven، Node 20 به بالا، و باینری‌های PostgreSQL 15.

```bash
cp .env.example .env
scripts/db.sh start
```

```bash
cd backend && mvn spring-boot:run
```

```bash
cd frontend && npm install && npm run dev
```

برنامه روی `http://localhost:5173` باز می‌شود. کاربرهای اولیه `kian` و `ceo` هستند و رمزشان مقدار `ERP_INITIAL_ADMIN_PASSWORD` در فایل `.env` است. بعد از اولین ورود آن را عوض کنید.

`scripts/db.sh` یک PostgreSQL جدا روی پورت 5544 در پوشه‌ی `.local/` می‌سازد و به PostgreSQL نصب‌شده روی سیستم دست نمی‌زند. برای پاک کردن کامل داده‌های محلی: سرور را ببندید، `scripts/db.sh stop` را بزنید و پوشه‌ی `.local` را حذف کنید.

## تست

تست `FullFlowTest` کل کسب‌وکار را با اعداد نمونه‌ی `panel.xlsx` از راه API اجرا می‌کند و بعد از هر عملیات مالی چک می‌کند دفتر حسابداری تراز است و حساب موجودی با ارزش انبار یکی است. این تست دیتابیس `erp_test` را پاک و دوباره می‌سازد، پس اول `scripts/db.sh start` لازم است.

```bash
cd backend && mvn test
```

## نصب روی سرور

```bash
scripts/build.sh
```

خروجی یک فایل `backend/target/erp-backend-1.0.0.jar` است که فرانت‌اند هم داخلش است.

```bash
java -Dfile.encoding=UTF-8 -jar erp-backend-1.0.0.jar
```

متغیرهای محیطی لازم در `.env.example` آمده‌اند. روی سرور `ERP_JWT_SECRET` و `ERP_DB_PASSWORD` را حتماً مقدار تازه بدهید و جلوی برنامه HTTPS بگذارید (مثلاً nginx).

کارفرما پشتیبان‌گیری ندارد، پس `scripts/backup.sh` را روی سرور زمان‌بندی کنید:

```bash
scripts/backup.sh /var/backups/erp 30
```

## ساختار کد

| مسیر | محتوا |
|---|---|
| `backend/.../common` | لایه‌ی SQL و لاگ خودکار (`Db`)، تقویم شمسی، خطاها |
| `backend/.../security` | ورود با JWT، نقش‌ها، محدودیت انبار |
| `backend/.../core` | کاربران، اطلاعات پایه، تنظیمات، پیوست‌ها |
| `backend/.../inventory` | حواله، انبار، QC، تولید، قیمت تمام‌شده (`CostingService`) |
| `backend/.../sales` | طرف حساب، کالا، فاکتورها |
| `backend/.../accounting` | سند (`Posting`)، صندوق و بانک، چک، گزارش‌ها |
| `backend/.../hr` | پرسنل، تردد، مرخصی، مساعده، حقوق |
| `backend/src/main/resources/db/migration` | ساختار دیتابیس و داده‌ی پایه |
| `frontend/src/pages` | هر صفحه‌ی برنامه |
| `docs/ASSUMPTIONS.md` | فرض‌های موقت و چیزهایی که هنوز از کارفرما لازم است |

## وارد کردن داکومنت فرمول‌ها

بیشتر اعداد بدون تغییر کد وارد می‌شوند:

- **حقوق:** صفحه‌ی «محاسبه حقوق» ← «تنظیمات حقوق سال».
- **روش تقسیم هزینه تولید و قواعد مرخصی:** «اطلاعات پایه و تنظیمات» ← «تنظیمات». ضریب هر نوع کالا در تب «نوع کالا» است.
- **فرمول قیمت تمام‌شده‌ی متفاوت:** فقط کلاس `CostingService` باید عوض شود.
- **سرفصل حساب‌های هلو:** تب «سرفصل حساب‌ها»، و حساب پیش‌فرض هر سند خودکار در تب «تنظیمات».
