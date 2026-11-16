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

اگر `scripts/db.sh start` در ترمینال برنگشت، دیتابیس بالا آمده است و می‌توانید ترمینال دیگری باز کنید. `scripts/db.sh` یک PostgreSQL جدا روی پورت 5544 در پوشه‌ی `.local/` می‌سازد و به PostgreSQL نصب‌شده روی سیستم دست نمی‌زند. برای پاک کردن کامل داده‌های محلی: سرور را ببندید، `scripts/db.sh stop` را بزنید و پوشه‌ی `.local` را حذف کنید.

## تست

تست `FullFlowTest` کل کسب‌وکار را با اعداد نمونه‌ی `panel.xlsx` از راه API اجرا می‌کند و بعد از هر عملیات مالی چک می‌کند دفتر حسابداری تراز است و حساب موجودی با ارزش انبار یکی است. این تست دیتابیس `erp_test` را پاک و دوباره می‌سازد، پس اول `scripts/db.sh start` لازم است. همین تست قیمت تمام‌شده‌ی دستی، بستن سال مالی، ورود از اکسل، ویرایش هم‌زمان و رد شدن ورودی‌های بی‌معنی و مبالغ منفی را هم پوشش می‌دهد.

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

متغیرهای محیطی لازم در `.env.example` آمده‌اند. روی سرور `ERP_PRODUCTION=true` را فعال کنید؛ با این تنظیم، اگر `ERP_JWT_SECRET`، `ERP_DB_PASSWORD`، `ERP_INITIAL_ADMIN_PASSWORD` یا `ERP_CORS` هنوز مقدار توسعه را داشته باشند، برنامه اصلاً بالا نمی‌آید. `ERP_UPLOAD_DIR` را هم مسیر کامل بدهید.

### HTTPS

نمونه‌ی تنظیم nginx در `deploy/nginx-erp.conf` است. نام دامنه و مسیر گواهی را عوض کنید و در `.env` این دو را فعال کنید تا برنامه فقط از nginx درخواست بگیرد و آدرس واقعی کاربر را برای محدودیت ورود ببیند:

```
ERP_BIND_ADDRESS=127.0.0.1
ERP_FORWARD_HEADERS=native
```

### محدودیت ورود

بعد از ۵ رمز اشتباه برای یک نام کاربری از یک آدرس، یا ۳۰ رمز اشتباه از یک آدرس، ورود از آن آدرس ۱۵ دقیقه بسته می‌شود. راه‌اندازی دوباره‌ی سرور شمارنده‌ها را صفر می‌کند. مقدارها در `application.yml` هستند.

### پشتیبان‌گیری و بازیابی

کارفرما پشتیبان‌گیری ندارد، پس این کار را هر شب زمان‌بندی کنید. پشتیبان روی همان دیسک سرور جلوی خرابی دیسک را نمی‌گیرد؛ `ERP_BACKUP_COPY_DIR` را روی دیسک یا ماشین دیگری بگذارید.

لینوکس (`crontab -e`، ساعت ۲ بامداد):

```
0 2 * * * /opt/erp/scripts/backup.sh /var/backups/erp 30 >> /var/log/erp-backup.log 2>&1
```

ویندوز:

```bash
schtasks /Create /TN "ERP Backup" /SC DAILY /ST 02:00 /TR "\"C:\Program Files\Git\bin\bash.exe\" -c '/c/erp/scripts/backup.sh /d/erp-backups 30'"
```

ماهی یک بار ثابت کنید پشتیبان واقعاً برمی‌گردد. این اسکریپت جدیدترین پشتیبان را در یک دیتابیس موقت بازیابی و بررسی می‌کند و به دیتابیس اصلی دست نمی‌زند:

```bash
scripts/restore-drill.sh /var/backups/erp
```

بازیابی واقعی. اول سرور ERP را ببندید. دیتابیس فعلی پاک نمی‌شود و با نام `erp_before_<زمان>` می‌ماند:

```bash
scripts/restore.sh /var/backups/erp/erp-XXXX.dump erp --replace --uploads /var/backups/erp/uploads-XXXX.tar.gz /opt/erp/uploads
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

## بدون فرمول

کارفرما فرمول محاسباتی ندارد. قیمت تمام‌شده‌ی خروجی‌های تولید، قیمت‌ها، کیل و شمارش دستی وارد می‌شود و حقوق بعد از محاسبه‌ی پیش‌نویس دستی قابل ویرایش است. جزئیات در `docs/ASSUMPTIONS.md`.

## روز اول کار

1. «اطلاعات پایه» ← «مشخصات شرکت و لوگو».
2. «ورود از اکسل»: سرفصل حساب‌ها، طرف حساب‌ها با مانده، ملزومات، موجودی اول دوره و پرسنل. هر کدام فایل نمونه دارد.
3. «سال مالی و قفل دفاتر»: تعریف سال مالی. در پایان سال، بعد از قطعی کردن قیمت‌های خرید، همان‌جا بسته می‌شود.
4. «محاسبه حقوق» ← «تنظیمات حقوق سال»: اعداد قانونی سال.
