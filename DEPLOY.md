# راهنمای CI/CD

شاخه‌ی `deploy` تنها شاخه‌ای است که روی سرور می‌رود. با هر `push` به `deploy`، GitHub Actions پروژه را با حالت `site` (پرسنل و حقوق، مدیریت تأمین و مشتری) می‌سازد، jar را به سرور می‌فرستد و سرویس `erp` را ری‌استارت می‌کند. اگر برنامه بالا نیامد، jar قبلی خودکار برمی‌گردد. شاخه‌های `master` و `Dev` هیچ‌وقت روی سرور نمی‌روند.

## راه‌اندازی (یک بار)

### ۱. ساخت کلید SSH مخصوص deploy (روی مک)

کلید را روی مک می‌سازیم تا کلید خصوصی هیچ‌وقت روی سرور نباشد:

```bash
ssh-keygen -t ed25519 -C "github-deploy" -f ~/deploy_key -N ""
```

کلید **عمومی** را ببینید و کپی کنید:

```bash
cat ~/deploy_key.pub
```

### ۲. تنظیم سرور (SSH به سرور با کاربر `mnm`)

اضافه کردن کلید عمومی (متن کپی‌شده را جای `PUBLIC_KEY` بگذارید):

```bash
echo "PUBLIC_KEY" >> ~/.ssh/authorized_keys
```

نصب اسکریپت deploy در مسیر مخصوص root. اول فایل `scripts/deploy.sh` را به سرور ببرید (از مک):

```bash
scp -P 10129 scripts/deploy.sh mnm@185.142.158.98:/tmp/erp-deploy.sh
```

بعد روی سرور:

```bash
sudo install -o root -g root -m 755 /tmp/erp-deploy.sh /usr/local/bin/erp-deploy
rm /tmp/erp-deploy.sh
```

اجازه‌ی sudo فقط برای همین یک فایل:

```bash
echo 'mnm ALL=(root) NOPASSWD: /usr/local/bin/erp-deploy' | sudo tee /etc/sudoers.d/erp-deploy
sudo chmod 440 /etc/sudoers.d/erp-deploy
sudo visudo -c
```

اگر `unzip` نصب نیست، اختیاری است: `sudo apt install -y unzip`.

### ۳. گرفتن اثر انگشت سرور (روی مک)

این برای امنیت است تا GitHub فقط به سرور واقعی وصل شود:

```bash
ssh-keyscan -p 10129 185.142.158.98
```

خروجی (چند خط که با `[185.142.158.98]:10129` شروع می‌شوند) را کامل کپی کنید.

### ۴. secretها در GitHub

مخزن `AradCloner/ERP` → Settings → Secrets and variables → Actions → New repository secret

| نام | مقدار |
|-----|-------|
| `DEPLOY_SSH_KEY` | خروجی `cat ~/deploy_key` (کلید خصوصی، از `-----BEGIN` تا `END-----`) |
| `SERVER_HOST` | `185.142.158.98` |
| `SERVER_PORT` | `10129` |
| `SERVER_USER` | `mnm` |
| `SERVER_HOST_KEY` | خروجی مرحله ۳ |

بعد از ذخیره‌ی secret، فایل کلید خصوصی را از مک پاک کنید:

```bash
rm ~/deploy_key ~/deploy_key.pub
```

### ۵. ساخت شاخه‌ی deploy

نکته: شاخه‌ی اصلی این پروژه `master` است و `main` لازم نیست. فقط `deploy` را بسازید. اول فایل‌های لازم را روی `Dev` commit کنید (build حالت `site` به آن‌ها نیاز دارد):

```bash
git add .github/workflows/deploy.yml scripts/deploy.sh scripts/build.sh DEPLOY.md frontend/.env.hr frontend/src/lib/demo.js frontend/package.json frontend/src/App.jsx frontend/src/pages/Settings.jsx frontend/src/pages/SettingsExtra.jsx frontend/src/pages/Parties.jsx frontend/src/components/Fields.jsx
git commit -m "Add CI/CD for deploy branch and HR-only build"
git checkout -b deploy
git push -u origin deploy
```

(در IntelliJ: منوی شاخه‌ها ← New Branch from… ← اسم `deploy`.)

`.github/workflows/deploy.yml` باید روی خود شاخه‌ی `deploy` وجود داشته باشد، وگرنه GitHub اجرایش نمی‌کند. با روش بالا هست.

## استفاده روزمره

برای فرستادن بخش جدید به سرور، تغییرات دلخواه را در `deploy` بیاورید و push کنید:

```bash
git checkout deploy
git merge Dev        # یا cherry-pick فقط commitهای لازم
git push
```

برای پیش‌نمایش سایت از `npm run dev -- --mode site` در پوشهٔ frontend استفاده کنید. حالت `hr` همچنان فقط پرسنلی است. اجرای build بدون حالت، نسخهٔ کامل را می‌سازد.

اجرای دستی: GitHub → Actions → Deploy to Server → Run workflow → شاخه‌ی `deploy`.

## عیب‌یابی

- لاگ را در تب Actions ببینید.
- اگر مرحله‌ی SSH/scp تایم‌اوت شد، یعنی GitHub به پورت `10129` سرور نمی‌رسد. راه‌حل: runner خود-میزبان (self-hosted) روی همان سرور.
- لاگ سرویس روی سرور:

```bash
sudo journalctl -u erp -n 80
```
