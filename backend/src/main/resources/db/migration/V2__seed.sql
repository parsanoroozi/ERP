-- Base data from the questionnaire answers and panel.xlsx. Everything here is editable in the app.

INSERT INTO branch(name) VALUES ('قرچک'),('مولوی'),('شیراز');

INSERT INTO warehouse(branch_id,name,type) VALUES
 ((SELECT id FROM branch WHERE name='قرچک'),'قرچک - مواد اولیه','RAW'),
 ((SELECT id FROM branch WHERE name='قرچک'),'قرچک - تولید','PRODUCTION'),
 ((SELECT id FROM branch WHERE name='قرچک'),'قرچک - ملزومات','SUPPLIES'),
 ((SELECT id FROM branch WHERE name='مولوی'),'مولوی - بسته‌بندی آماده','FINISHED'),
 ((SELECT id FROM branch WHERE name='شیراز'),'شیراز - خرید','RAW');

INSERT INTO lookup(category,label,sort_order) VALUES
 ('TRANSPORT','کامیون',1),('TRANSPORT','ایسوزو',2),('TRANSPORT','وانت',3),('TRANSPORT','نیسان',4),
 ('OPERATOR','عصمت الله محمدی',1),('OPERATOR','محمد فصیحی',2),('OPERATOR','رحمان نوری',3),
 ('LINE','بادام',1),('LINE','پسته',2),('LINE','گردو',3);

INSERT INTO commodity(name) VALUES ('بادام'),('پسته'),('گردو');
INSERT INTO variety(commodity_id,name)
 SELECT (SELECT id FROM commodity WHERE name='بادام'), v FROM unnest(ARRAY['مامایی','شاهرودی','ربیع','سنگی','محب','مجیدی','مجتبی','محلی','ظاهر']) v;
INSERT INTO variety(commodity_id,name)
 SELECT (SELECT id FROM commodity WHERE name='پسته'), v FROM unnest(ARRAY['اکبری','کله قوچی']) v;
INSERT INTO variety(commodity_id,name)
 SELECT (SELECT id FROM commodity WHERE name='گردو'), v FROM unnest(ARRAY['چینی','ایرانی']) v;

INSERT INTO product_type(name,stage,ref_suffix,bears_cost,sort_order) VALUES
 ('با پوست','RAW',NULL,TRUE,1),
 ('مغز','RAW',NULL,TRUE,2),
 ('مغز و پوست قاطی','RAW',NULL,TRUE,3),
 ('مغز درجه 1','OUTPUT','A',TRUE,4),
 ('مغز درجه 2','OUTPUT','B',TRUE,5),
 ('لپه','BOTH','L',TRUE,6),
 ('چشمی','OUTPUT','E',TRUE,7),
 ('پوست','OUTPUT','P',TRUE,8),
 ('ضایعات','OUTPUT','0',FALSE,9);

INSERT INTO product(sku,name,kind,unit,pack_weight) VALUES
 ('SUP-CARTON-10','کارتن 10 کیلویی','SUPPLY','عدد',10),
 ('SUP-BAG-20','کیسه 20 کیلویی (مغز درجه 2)','SUPPLY','عدد',20),
 ('SUP-BAG-35','کیسه 35 کیلویی (با پوست)','SUPPLY','عدد',35),
 ('SUP-BAG-15','کیسه 15 کیلویی (لپه)','SUPPLY','عدد',15),
 ('SUP-NYLON','نایلون','SUPPLY','عدد',NULL),
 ('SUP-LABEL','لیبل','SUPPLY','عدد',NULL);

INSERT INTO cost_center(name) VALUES ('قرچک'),('مولوی'),('تولید'),('اداری'),('مرتضی رییسی');

INSERT INTO cash_box(name,kind) VALUES ('صندوق نقدی','CASH'),('تنخواه','PETTY');

-- Proposed chart of accounts until the Holoo chart arrives. Automatic vouchers read their accounts from the acc.* settings.
INSERT INTO account(code,name,level,type) VALUES
 ('11','موجودی نقد و بانک','KOL','ASSET'),
 ('12','حساب‌ها و اسناد دریافتنی','KOL','ASSET'),
 ('13','موجودی کالا','KOL','ASSET'),
 ('21','بدهی‌های جاری','KOL','LIABILITY'),
 ('31','سرمایه','KOL','EQUITY'),
 ('41','درآمد','KOL','INCOME'),
 ('51','بهای تمام‌شده','KOL','EXPENSE'),
 ('52','هزینه‌ها','KOL','EXPENSE');
INSERT INTO account(code,name,level,type,parent_id)
 SELECT c, n, 'MOEEN', t, (SELECT id FROM account WHERE code=p) FROM (VALUES
 ('1101','صندوق','ASSET','11'),
 ('1102','تنخواه','ASSET','11'),
 ('1103','بانک','ASSET','11'),
 ('1201','طرف حساب‌ها','ASSET','12'),
 ('1202','اسناد دریافتنی','ASSET','12'),
 ('1203','مساعده پرسنل','ASSET','12'),
 ('1301','موجودی محصولات و مواد اولیه','ASSET','13'),
 ('1303','موجودی ملزومات','ASSET','13'),
 ('2101','اسناد پرداختنی','LIABILITY','21'),
 ('2102','حقوق پرداختنی','LIABILITY','21'),
 ('2103','بیمه پرداختنی','LIABILITY','21'),
 ('2104','مالیات حقوق پرداختنی','LIABILITY','21'),
 ('2105','حمل پرداختنی','LIABILITY','21'),
 ('3101','سرمایه','EQUITY','31'),
 ('4101','فروش','INCOME','41'),
 ('4102','برگشت از فروش','INCOME','41'),
 ('5101','بهای تمام‌شده کالای فروش‌رفته','EXPENSE','51'),
 ('5201','حقوق و دستمزد','EXPENSE','52'),
 ('5202','اجاره','EXPENSE','52'),
 ('5203','برق و آب','EXPENSE','52'),
 ('5204','تعمیرات','EXPENSE','52'),
 ('5205','حمل فروش','EXPENSE','52'),
 ('5206','سایر هزینه‌ها','EXPENSE','52'),
 ('5207','کارمزد بانکی','EXPENSE','52'),
 ('5208','سربار جذب‌شده تولید','EXPENSE','52'),
 ('5209','تعدیل موجودی','EXPENSE','52'),
 ('5210','بازیافت هزینه ناهار','EXPENSE','52')
 ) AS x(c,n,t,p);

INSERT INTO setting(key,value,label,provisional) VALUES
 ('cost.method','WEIGHT','روش تقسیم هزینه تولید: WEIGHT (نسبت وزن) یا COEFFICIENT (ضریب نوع کالا)',TRUE),
 ('qc.imbalance_tolerance_kg','1','حد مجاز اختلاف وزن ورودی و خروجی تولید (کیلو)',FALSE),
 ('check.alert_days','2','هشدار سررسید چک چند روز قبل',FALSE),
 ('fiscal.start_month','3','ماه شروع سال مالی (3 = خرداد)',FALSE),
 ('leave.monthly_days','2.5','مرخصی استحقاقی هر ماه (روز)',FALSE),
 ('leave.day_minutes','480','هر روز مرخصی چند دقیقه است',TRUE),
 ('leave.sick_paid','true','مرخصی استعلاجی از حقوق کسر نشود',TRUE),
 ('leave.payout_month','12','ماه تسویه مانده مرخصی (12 = اسفند)',TRUE),
 ('attachment.max_per_owner','10','حداکثر فایل پیوست هر سند',FALSE),
 ('acc.cash','1101','حساب صندوق',FALSE),
 ('acc.petty','1102','حساب تنخواه',FALSE),
 ('acc.bank','1103','حساب بانک',FALSE),
 ('acc.party','1201','حساب طرف حساب‌ها',FALSE),
 ('acc.notes_receivable','1202','اسناد دریافتنی',FALSE),
 ('acc.employee_advance','1203','مساعده پرسنل',FALSE),
 ('acc.inventory','1301','موجودی محصولات و مواد اولیه',FALSE),
 ('acc.supplies','1303','موجودی ملزومات',FALSE),
 ('acc.notes_payable','2101','اسناد پرداختنی',FALSE),
 ('acc.salary_payable','2102','حقوق پرداختنی',FALSE),
 ('acc.insurance_payable','2103','بیمه پرداختنی',FALSE),
 ('acc.tax_payable','2104','مالیات حقوق پرداختنی',FALSE),
 ('acc.transport_payable','2105','حمل پرداختنی',FALSE),
 ('acc.sales','4101','فروش',FALSE),
 ('acc.sales_return','4102','برگشت از فروش',FALSE),
 ('acc.cogs','5101','بهای تمام‌شده',FALSE),
 ('acc.salary_expense','5201','حقوق و دستمزد',FALSE),
 ('acc.shipping_expense','5205','حمل فروش',FALSE),
 ('acc.bank_fee','5207','کارمزد بانکی',FALSE),
 ('acc.absorbed_overhead','5208','سربار جذب‌شده تولید',FALSE),
 ('acc.stock_adjustment','5209','تعدیل موجودی',FALSE),
 ('acc.lunch_recovery','5210','بازیافت هزینه ناهار',FALSE),
 ('acc.opening_equity','3101','سرمایه (طرف مقابل موجودی اول دوره)',FALSE);

INSERT INTO shift(name) VALUES ('شیفت عادی');
INSERT INTO shift_day(shift_id,weekday,label,start_time,end_time,break_start,break_end,expected_minutes)
 SELECT s.id, d.w, d.l, d.st::time, d.en::time, d.bs::time, d.be::time, d.m FROM shift s, (VALUES
 (0,'شیفت عادی','08:00','17:00','13:00','14:00',480),
 (1,'شیفت عادی','08:00','17:00','13:00','14:00',480),
 (2,'شیفت عادی','08:00','17:00','13:00','14:00',480),
 (3,'شیفت عادی','08:00','17:00','13:00','14:00',480),
 (4,'شیفت عادی','08:00','17:00','13:00','14:00',480),
 (5,'شیفت پنجشنبه','08:00','12:00',NULL,NULL,240),
 (6,'تعطیل',NULL,NULL,NULL,NULL,0)
 ) AS d(w,l,st,en,bs,be,m);

INSERT INTO payroll_config(jalali_year) VALUES (1405);
