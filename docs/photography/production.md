# تحديث الصور في الإنتاج

يتضمن إصدار التطبيق المنسّق V24 للهوية الشخصية وV25 لإدارة الصور ومساهمات المستخدمين. آخر فحص موثّق لقاعدة الإنتاج أظهر V23. يبدأ إصدار التطبيق بعد الترحيل المعتمد، وتُنشر دفعات الصور الأرشيفية لاحقًا بناءً على قرارات مراجعتها. تضيف دفعات الأرشيف صفوف الصور والمراجع اللازمة فقط، وتتطلب أن تكون ملفاتها المعتمدة متاحة في الإصدار الذي يقرأها.

## قرار الصور وتجهيز الحزمة

الحزمتان السابقتان استُبدلتا بهذه البصمات. تضم الدفعة الأولى 19 صورة وتشمل A09 وA10 للمعرض التاريخي فقط، حتى عند غياب غلاف. يضم الملحق ثلاث صور للمعرض. تبقى الطنطورة خارج إصدار الصور إلى حين التحقق من التاريخ والحقوق. يظل مخيم الشاطئ لعام 2010 غلافًا احتياطيًا مؤهلًا.

البصمة المعروضة على المراجع لملف `phase2.review.json` هي `8a7346d70b101311cdcdb0dfe04b74267c6d6851b846e72f363a7bce20b6c3f2`. بصمة `phase2-manifest.json` للنسخ الكاملة والمصغّرة والسياق هي `fc1ab13821efced7e4b7a360db377d49dca4cb36b4f32da4c62b4f2769ac87d4`. يراجع شخص مخوّل مستقل الحزمة ولوحة الصور ويحدد مفاتيح الصور المقبولة والاستثناءات. سجّل قراره الفعلي في ملف محمي خارج المستودع. مفاتيح الملف هي `reviewSha256` و`reviewer` و`role` و`decidedOn` بصيغة ISO و`acceptedAssetKeys`. سجل القرار دليل المراجعة البشرية. السكربت يقارن البصمات ولا يتحقق من هوية الشخص بنفسه.

```powershell
$reviewDir = (Resolve-Path 'target/photo-phase2').Path
$release = Join-Path $reviewDir 'approved-release'
$manifestSha = 'fc1ab13821efced7e4b7a360db377d49dca4cb36b4f32da4c62b4f2769ac87d4'
$decision = Read-Host 'Path to the actual independent reviewer decision'
python scripts/prepare-photo-delta.py --review (Join-Path $reviewDir 'phase2.review.json') --manifest (Join-Path $reviewDir 'phase2-manifest.json') --manifest-sha256 $manifestSha --assets (Join-Path $reviewDir 'assets') --approval $decision --output $release
if ($LASTEXITCODE -ne 0) { throw 'Approved photo package preparation failed' }
$delta = Join-Path $release 'photo-delta.v3.json'
$receipt = Get-Content -Raw (Join-Path $release 'release-receipt.json') | ConvertFrom-Json
$approvedDelta = (Get-FileHash -Algorithm SHA256 -LiteralPath $delta).Hash.ToLowerInvariant()
if ($approvedDelta -cne $receipt.deltaSha256) { throw 'Unexpected photo delta checksum' }
```

ادمج فقط ملفات `assets` المعتمدة في `src/main/resources/static/images/localities` ضمن بناء الإصدار، وراجع تطابق `phase2-photo-editorial.tsv`. تُنشر النسخة الكاملة والمصغرة معًا، وتظل أصول المراجعة والقرار خارج Git. تحقّق من البناء بقاعدة معزولة. مسار `LocalityImportCli --shared photos --file <delta> --report <report>` يعاين الصفوف. بعد نجاح المعاينة يمكن اختبار التطبيق في **القاعدة المعزولة نفسها فقط** بإضافة `--apply --approve-sha256 <deltaSHA256>`. شغّل المعاينة مرة ثانية وتوقع `UNCHANGED` لكل الصفوف.

```powershell
$jar = 'target/qaryati-0.0.1-SNAPSHOT.jar'
$job = @('-Dloader.main=com.group11.qaryati.locality.CloudCatalogCli','-cp',$jar,
         'org.springframework.boot.loader.launch.PropertiesLauncher')
& java @job verify $delta
if ($LASTEXITCODE -ne 0) { throw 'Delta or packaged assets failed verification' }
```

## فحص الإنتاج والنسخة الاحتياطية

### المعاينة المحمية قبل ترحيل الإنتاج

استخدم مشروع Neon الاختباري المستقل `qaryati-v25-test` وقاعدته `qaryati_preview_v25`. استُعيد فيها مخطط الإصدار وسجل Flyway من أرشيف مُنشأ محليًا دون بيانات إنتاج. تحققت القراءة اللاحقة من تطبيق 25 ترحيلًا، ووجود تجمعين اصطناعيين فقط، ومن غياب الحسابات والجلسات والصور والمصادر.

شغّل `scripts/provision-photo-preview.ps1` باستخدام اسم مضيف الاختبار المباشر. يطلب كلمة مرور الاختبار ورمز فريق Vercel في الطرفية، ويقارن بصمة الـJAR ثم يفحص Neon للقراءة فقط باتصال TLS صريح. يحصر متغيرات الاتصال وتعطيل إنشاء المشرف الأول في بيئة Preview، ويرفض تجاوز متغيرات معاينة موجودة. ينتهي السكربت بعد تأكيد النطاق. اربط `RENDER_EXTERNAL_URL` بعنوان المعاينة المحمي بعد التحقق من عنوانه وطريقة نشره، ثم نفّذ محاولة المعاينة المعتمدة وحدها دون ترقية إلى الإنتاج.

### نافذة الصيانة على Vercel وNeon

في 4 ديسمبر 2026 اختيرت بيئة **Preview** صراحةً في نافذة **Redeploy** لنشر `e629400`. أعاد Vercel الحالة `Deployment Blocked` والرسالة `This deployment couldn’t be built because the project was paused.` زر **Create Deployment** صنّف الالتزام نفسه على أنه **Production**. قبل صيانة مستقبلية، اختبر المعاينة المحمية قبل إيقاف هذا المشروع، أو استخدم مشروع معاينة مستقلًا بإذنٍ منفصل. أثناء هذه الصيانة يظل الإنتاج متوقفًا، ومحاولة المعاينة المصرّح بها استُهلكت من دون بدء البناء. لم يُربط نطاق المعاينة المزمع بأي نشر.

1. في مشروع `qaryati-group11` على Vercel افتح **Settings → Build and Deployment → Ignored Build Step**، واختر **Don't build anything** واحفظ. احتفظ بإعداد **Automatic** لاستعادته بعد الصيانة. أوقف الدفع والدمج ومشغلات النشر الأخرى أثناء النافذة.
2. أوقف الإنتاج وحده من خلال [واجهة Vercel الرسمية للإيقاف](https://vercel.com/docs/rest-api/projects/pause-a-project). يتحقق السكربت من معرّفَي المشروع والفريق ويقبل رمز Vercel في مطالبة مخفية. افحص ظهور `503 DEPLOYMENT_PAUSED` على عنوان الإنتاج بعد الطلب.

   ```powershell
   powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\pause-photo-release-vercel.ps1
   ```

3. احصر روابط Preview القديمة والخدمات والمهام، بما فيها دوريات التطبيق التي تنظف الجلسات المنتهية. الإيقاف السابق خاص بالنشر الإنتاجي، وإعداد البناء يمنع بناءً جديدًا. افحص قدرة نسخ Preview الموجودة، وروابطها المحمية قد تظل قابلة للاستدعاء. أبقِ Render معلّقًا، وأوقف المهام والأدوات المحلية والخارجية التي تستخدم إنتاج Neon. إذا بقيت نسخة قديمة أو جهة أخرى تحمل بيانات اعتماد قابلة للكتابة، حدد دورها ومصدره أولًا، واعتمد عزله مؤقتًا بإذن منفصل مع إبقاء دور تشغيل الترحيل متاحًا. لا يعالج غياب الاتصالات اللحظي قدرة إعادة الاتصال.
4. شغّل فحص Neon للقراءة فقط. ينتظر تأكيد هوية PostgreSQL 18.7 وV23 والاتصال المباشر عبر TLS وchannel binding، ثم يعرض عدادات فقط. يتطلب فحص الصيانة رؤية نشاط جميع الجلسات ومراجعة أي جدولة خارج قاعدة الهدف. قيمة `pg_cron_installed_here=false` تخص القاعدة الحالية.

   ```powershell
   powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\backup-photo-production.ps1 -PostgresBin "$env:LOCALAPPDATA\Qaryati-release-tools\pg18.7\unpacked\pgsql\bin" -InspectWritersOnly
   ```

5. بعد إيقاف مصادر الكتابة وتحقق العدادات، أنشئ النسخة النهائية بالأمر نفسه مع `-FinalMaintenance` بدل `-InspectWritersOnly`. يفحص السكربت الاتصالات قبل النسخ وبعده. استخدم المسار والبصمة الناتجين لاستعادة تلك النسخة وتشغيل فحص التطبيق قبل الترحيل الإنتاجي.

بعد إذن القراءة، استخدم الجلسة الآمنة وإعداد `$expectedTarget` من [دليل النشر](../DEPLOYMENT_GUIDE.md#examine-and-initialize-the-cloud-database). أدخل بيانات الاعتماد في الطرفية الخاصة. ثبّت المسار من لوحة Neon وتحقق من TLS وسجل Flyway والعدادات. إذا وُجد ترحيل معلّق أو فشل تطابق النسخة، أوقف الإجراء. أنشئ تقريرًا محليًا خاصًا خارج المستودع في مجلد مشفّر موجود مسبقًا.

يعرض `inspect` عدادات جداول مختارة، وحجم قاعدة PostgreSQL بالبايت، وعدد مفاتيحها الخارجية غير المتحقّقة ضمن مخطط `public`. قارِن ذلك بصفحة Usage لمشروع Neon، إذ تُحسب الحصة على مستوى المشروع. لا تُستنتج المساحة المتبقية من `pg_database_size` وحده. يتحقق `inspect` من بصمات الترحيلات المطبقة ويسرد المعلقة.

```powershell
& java @job diagnose $expectedTarget
if ($LASTEXITCODE -ne 0) { throw 'Production diagnosis failed' }
& java @job inspect $expectedTarget
if ($LASTEXITCODE -ne 0) { throw 'Production inspection failed' }
$secure = 'C:\Users\Abdallah\Qaryati-Secure-Backups'
$ca = 'C:\Users\Abdallah\neon-ca-bundle.pem'
if (-not (Test-Path -LiteralPath $ca -PathType Leaf)) { throw 'Trusted CA bundle unavailable' }
if (-not ((Get-Item -LiteralPath $secure).Attributes -band [IO.FileAttributes]::Encrypted)) { throw 'Encrypted backup directory required' }
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
```

قارن بصمة حزمة CA مع النسخة الموثوقة وفق إجراء الفريق. أنشئ نسخة باستخدام كتلة `pg_dump` في [دليل النسخ الاحتياطي](../DEPLOYMENT_GUIDE.md#redeploy-back-up-and-roll-back) مع المسار `$ca` واسم جديد مثل `qaryati-pre-photography-$stamp.dump` داخل `$secure`. تحقّق من سمة `Encrypted` للملف نفسه، واحسب بصمة SHA-256 وافحص قائمة الأرشيف دون طباعتها. استرجعه إلى PostgreSQL مؤقت محلي منفصل على مساحة مشفّرة، وتحقق من أعداد الجداول والتوافق قبل أي كتابة. لا حاجة للتعامل مع مفتاح استرداد EFS.

```powershell
$preview = Join-Path $secure "photo-preview-$stamp.json"
& java @job photo-preview $expectedTarget $delta $preview
if ($LASTEXITCODE -ne 0) { throw 'Photo preview conflicted or failed' }
```

يحظر المسار تعديل الصفوف الموجودة وإضافة هويات، ويفشل عند اختلاف هوية التجمع أو ترتيب الصورة أو أصلها. تحقق من أن التقرير يتضمن فقط `NEW` للصور المعتمدة ومراجعها الجديدة و`UNCHANGED` للمراجع والهويات الموجودة.

## التطبيق والتحقق

اطلب موافقة صريحة منفصلة على النشر وكتابة الدفعة المطابقة. ثبّت إيقاف الكتابات، ونجاح اختبار استعادة النسخة الحديثة، ونجاح معاينة الإنتاج. انشر أولًا البناء الموافق لحالة Flyway والمحتوي على صور الإصدار. افحص صحة التطبيق واستجابة ملف JPEG مع مطابقة SHA-256. ثم طبّق الدفعة وإعادة المعاينة في الجلسة الآمنة:

```powershell
if ((Read-Host 'Confirm writes stopped, verified backup, reviewed deployment and exact photo delta approval. Enter APPLY-PHOTOS') -cne 'APPLY-PHOTOS') {
    throw 'Production photo update not confirmed'
}
try {
    & java @job photo-apply $expectedTarget $delta (Join-Path $secure "photo-applied-$stamp.json") $approvedDelta
    if ($LASTEXITCODE -ne 0) { throw 'Inspect transaction and report before retrying' }
    & java @job photo-preview $expectedTarget $delta (Join-Path $secure "photo-repeat-$stamp.json")
    if ($LASTEXITCODE -ne 0) { throw 'Post-update reconciliation failed' }
    & java @job inspect $expectedTarget
    if ($LASTEXITCODE -ne 0) { throw 'Post-update inspection failed' }
} finally {
    Remove-Item Env:DB_URL,Env:DB_USER,Env:DB_PASSWORD -ErrorAction SilentlyContinue
}
```

قارِن الزيادة بعدد الصور المقبولة، وتحقق من ثبات التجمعات والسجل والترحيلات وسجلات المستخدمين. يجب أن تظهر إعادة المعاينة `UNCHANGED` فقط. تحقّق من [الصحة](https://qaryati-group11.vercel.app/healthz)، وحمّل صور بطاقات الصفحة الرئيسة والدليل والخريطة والمقارنة وصفحات غزة والقرى المهجّرة. افحص النسب والتواريخ باللغتين ومعارض التوثيق ومواضع الغلاف المحايد. عند خلل بعد الكتابة، أبقِ الكتابات متوقفة وافحص تقرير الدفعة والنسخة المستعادة قبل أي إجراء علاجي منفصل. إعادة إصدار لا يحتوي الصور المضافة قد تؤدي إلى روابط JPEG مكسورة.

## إصدار إدارة الصور مع V25

في حالة الإنتاج المؤكدة V23 على PostgreSQL 18.7، يكتب `backup-photo-production.ps1` نسخة جديدة في EFS عبر اتصال للقراءة فقط، ويفحص صلاحيات حساب Windows وتشفير الملف وبصمته وفهرسه. يعيد `restore-photo-rehearsal.ps1` النسخة إلى PostgreSQL 18.7 محلي في دليل مشفّر ومنفذ مؤقت، ثم يتحقق من Flyway ويطبق V24 وV25 على النسخة وحدها. يقارن الصفوف ببصمات محسوبة من أعمدة V23، ويفحص الأعمدة المضافة والجداول الجديدة منفصلة. يظل محتوى السجلات وبصماتها داخل بيئة الاستعادة. يحتوي إيصال الاستعادة على بصمة الأرشيف وبصمتَي ترحيلي الإصدار.

```powershell
$pg187 = "$env:LOCALAPPDATA\Qaryati-release-tools\pg18.7\unpacked\pgsql\bin"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\backup-photo-production.ps1 -PostgresBin $pg187 -FinalMaintenance
# Set $backup and $backupHash to the path and hash reported at backup creation.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\restore-photo-rehearsal.ps1 `
    -Backup $backup -BackupSha256 $backupHash -PostgresBin $pg187 -ExpectedCurrent 23 `
    -ApplicationJar $jar
```

في نافذة الصيانة، أوقف مصادر الكتابة إلى الإنتاج أولًا، بما فيها الطلبات على Vercel والمهام الآلية وأدوات الفريق. تحقّق من توقفها وانتهاء المعاملات الجارية. أنشئ نسخة نهائية جديدة بعد الإيقاف، ثم استخدم المسار والبصمة والإيصال من استعادة تلك النسخة تحديدًا. أبقِ الكتابة متوقفة حتى يكتمل التحقق من الإصدار الموافق. إن استؤنفت الكتابة أثناء النافذة، أعد خطوة النسخ والاستعادة.

يشغّل الخيار `-ApplicationJar` فحص HTTP محليًا بعد مقارنة بيانات النسخة المستعادة. يبدأ بعدّ الأغلفة المؤهلة من واجهة التطبيق. ثم يستخدم حسابين وصورًا اصطناعية في القاعدة المعزولة لفحص خصوصية الملف الشخصي، والمراجعة المستقلة، واختيار الغلاف، وبقاء ملف الصورة بعد إعادة التشغيل. ويفحص رفض الملفات غير المدعومة، وحدَّي الملف والطلب، وحصص الحساب والتخزين.

لفحص واجهات الهوية والمجتمع والصور في Playwright باستخدام بيانات اختبار منفصلة، شغّل `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -PostgresBin $pg187 -ReleaseFeatures`. يختبر الخيار `-BrowserTests` الموقع كاملًا، بما فيه اختبارات الإصدار.

قبل جدولة النشر، افحص صفحة Usage في Vercel وأهلية إنشاء نشر واحد، وطابق مصدر البناء وبصمتي الترحيل مع الملف الذي اجتاز الاستعادة. راجع عمليات النشر التجريبية والمهام المجدولة والخدمات المواصلة للكتابة إلى Neon، بما فيها Render وأدوات الفريق. أبقِ الدفع والدمج معلّقين ما دام النشر التلقائي ممكنًا وقبل الموافقة. خطأ HTTP 500 في الموقع العام لا يثبت توقف الكتابات من بقية المصادر.

بعد الترحيل، افحص صحة الإصدار الموافق وقراءة الدليل والصور والواجهات الجديدة قبل إعادة فتح الكتابة. إذا فشل تبديل الإصدار، أبقِ نافذة الصيانة مفتوحة وافحص سجل Flyway وأصلح البناء المتوافق مع V25. أثبت الاختبار المحلي أن تحقق Flyway الصارم بملفات الإصدار حتى V24 يرفض قاعدة طبّقت V25. Git revert أو إعادة نشر إصدار V24 وحده لا يستعيدان توافق المخطط. استعادة نسخة الإنتاج أو تحويل التطبيق إلى قاعدة بديلة يتطلبان قرارًا منفصلًا.

بعد تحقق Neon على V25، راجع قائمة ملفات الإصدار وسجّل بصمة البناء. استخدم `git add -- <reviewed-paths>` مع المسارات المحددة التي راجعتها، ثم اعرض `git diff --cached --stat` و`git diff --cached --check`. بعد الموافقة على الالتزام استخدم `git commit -m "feat: finalize managed locality photography and production release"`. بعد إذن الدفع استخدم `git push origin HEAD:feature/abdallah-qasim`. راجع طلب الدمج إلى `main` بعد إذن الدمج. إذا كان الدمج سيؤدي إلى نشر تلقائي، احصل على موافقة النشر قبل الدمج أو أوقف المشغّل أولًا. سجّل معرّف الالتزام الظاهر في Vercel وقارنه بمصدر الإصدار الذي اختُبر.

يتطلب رفع الصور واختيار الغلاف من الموقع ترحيل `V25__managed_locality_photos.sql`. يبقى ترحيل V24 الخاص بالملفات الشخصية مستقلًا في التاريخ. إن أثبت الفحص أن الإنتاج ما زال عند V23، فلا يُنشر هذا البناء حتى تُراجع V24 على حدة ويُوافق عليها صراحة ضمن الترقية المنسَّقة. إذا اقتصر الإذن على الصور الثابتة، يُبنى إصدارها على أساس متوافق مع V23 دون مكوّن الإدارة الجديد. إذا ثبت أن V24 مطبقة وبصمتها صحيحة، تكون V25 وحدها معلّقة. اختبارات PostgreSQL تنطلق من مخطط V23 وتسجل سجلات عيّنة قبل ترقية معزولة.

بعد إذن القراءة، شغّل `diagnose` و`inspect` كما في الدليل أعلاه مستخدمًا JAR الإصدار المحدد، وثبّت المهاجرات المتوقعة، وتحقق من النسخة المشفرة واستعادتها محليًا. بعد **موافقة صريحة على المهاجرات المحددة** وإيقاف الكتابات:

```powershell
$backupHash = Read-Host 'Enter the SHA-256 recorded when this backup was created'
$restoreReceipt = Read-Host 'Encrypted verified-restoration.json path from the rehearsal'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\apply-photo-schema.ps1 `
    -Jar $jar -ExpectedTarget $expectedTarget -ExpectedCurrent 23 -AuthorizeV24 `
    -Backup $backup -BackupSha256 $backupHash -RestoreReceipt $restoreReceipt
```

استعمل البصمة التي سُجّلت وقت إنشاء النسخة. توقف إلى حين مراجعة نتيجة الاستعادة والموافقة الصريحة على V24 وV25. يوقف الحارس الإجراء عند اختلاف النسخة أو بصمات الترحيلات المضمّنة أو تاريخ Flyway. تتطلب المطالبة الأخيرة تأكيد إيقاف الكتابات. يقارن الحارس 23 عدّادًا من قراءتين قبل الترحيل وبعده، ويطلب إبقاء الصيانة قائمة إذا اختلف عدّاد. تُقارن بصمات الصفوف نفسها في الاستعادة المحلية.

تأكد من أن سجل Flyway يطابق الإصدار دون فشل أو معلَّقات، ثم انشر فقط البناء الموافق، بعد إذن مستقل. اختبر صحة الخدمة ثم واجهات الرفع والمراجعة والغلاف ببيانات اختبار مصرح بها. لا ترفع صورًا اختبارية على الإنتاج بغير إذن منفصل. نفّذ نشر صور الأرشيف بالدفعات المعتمدة فقط عبر مسار `photo-preview` و`photo-apply` في القسم السابق. بصمة الحزمة الإضافية `2390a8f1aa83ce70060ee0720c2b7ff26195e840630a75fb125784006a420af4` وبصمة المانيفست `c9f7d7e4dd9e0b28b2dbbd7960aeb91f4e0246337a171cd94c59d9aefbacf5a1`. استخدم `target/photo-supplement` بدل مجلد المرحلة الثانية عند تجهيز تلك الدفعة. تخطيط مراتبها يتجنب مراتب الحزمة الأولى، وتقرر المعاينات المستقلة ما يصلح فعليًا للكتابة في قاعدة الهدف.

أغلق جلسة الطرفية الآمنة عند نهاية كل مرحلة. احتفظ بنسخة من إيصالات القرارات والبصمات وتقارير الفحص في المسار المشفر خارج Git، وانشر الأصول الثابتة قبل السجلات التي تشير إليها. تابع التحقق من بقاء الصور المرفوعة بعد تشغيل نسخة تطبيق جديدة تتصل بقاعدة البيانات نفسها.

### ترتيب الإصدار المنسّق

1. ثبّت نتيجة `inspect` وقراءة Usage وأسماء الترحيلات المعلّقة. راجع وضع النشر التلقائي في Vercel قبل أي دفع أو دمج، وحدد بناءً واحدًا يحتوي الميزتين والملفات المعتمدة. حضّر حزمتَي الصور من قراري المراجعة الفعليين، واختبرهما على نسخة معزولة من قاعدة الهدف.
2. في نافذة الصيانة المعتمدة أوقف الكتابات، والتقط النسخة المشفّرة النهائية إذا تغيّرت القاعدة بعد تجربة النسخ الأولى. تحقّق من بصمتها واستعادتها. استعمل PostgreSQL مؤقتًا في دليل EFS منفصل خارج Git، مربوطًا بعنوان `127.0.0.1` ومنفذ غير مستخدم، وتحقق من `SHOW data_directory` قبل إنشاء قاعدة الاسترجاع. استخدم `pg_restore --exit-on-error --no-owner --no-privileges` على الاتصال المحلي الصريح إلى قاعدة فارغة. قارن الحالة والعدادات مع نسخة ما قبل المهاجرة، ثم طبّق الترقية على النسخة المعزولة وقارن جداول المستخدمين والمساهمات والجلسات والمراجعات والمجتمع والصور.
3. بعد الموافقة على الترحيلات المحددة، نفذ `apply-photo-schema.ps1`. قد يرفض الإصدار القديم إعادة الإقلاع أمام V25 بسبب التحقق الصارم، لذلك نسّق تبديل الإصدار في نافذة الصيانة نفسها. لا تُعطّل التحقق أو تغيّر سجل Flyway.
4. بعد إذن الدمج والنشر، انشر البناء الموافق لـV25 مرة واحدة. تحقّق من الصحة وملفات JPEG المطابقة قبل تطبيق أي صفّ يشير إليها. نفّذ `photo-preview` ثم `photo-apply` لكل دفعة بعد موافقتها، وتحقّق من أن المعاينة المتكررة تعيد `UNCHANGED`. نفّذ فحصًا حيًا محدودًا للحسابات التجريبية المصرّح بها مع التحقق من الصور والأغلفة والاستمرار بعد إنشاء نسخة تطبيق جديدة، دون اختبار حمل إنتاجي.
