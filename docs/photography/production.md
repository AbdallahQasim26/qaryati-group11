# تحديث الصور في الإنتاج

تضيف هذه الدفعة صفوف صور ومراجعها اللازمة فقط، وتغيّر اختيار الغلاف عبر سياسة العرض في التطبيق. قاعدة البيانات المنشورة أكدت V23 في الفحص السابق. نسخة العمل الحالية تضم V24 من تغيير مستقل. قارِن سجل البيئة فعليًا بالإصدار المزمع نشره. إن بقي الإنتاج عند V23، فابنِ تغييرات الصور وحدها على أساس الإصدار المنشور المتوافق مع V23 وأعد اختبار ذلك البناء. لا يتطلب تحديث الصور ترحيلًا.

## قرار الصور وتجهيز الحزمة

البصمة المعروضة على المراجع لملف `phase2.review.json` هي `da7a815bb3c0bde425e7eb56aac4315815e847e4679b7e7e804d8748f718827b`. بصمة `phase2-manifest.json` للنسخ الكاملة والمصغّرة والسياق هي `36ea43cdd4d3b971b5b98274701449264ba0f09c81caf9c34fd0981619519ef1`. يراجع شخص مخوّل مستقل الحزمة ولوحة الصور ويحدد مفاتيح الصور المقبولة والاستثناءات. سجّل قراره الفعلي في ملف محمي خارج المستودع. مفاتيح الملف هي `reviewSha256` و`reviewer` و`role` و`decidedOn` بصيغة ISO و`acceptedAssetKeys`. سجل القرار دليل المراجعة البشرية. السكربت يقارن البصمات ولا يتحقق من هوية الشخص بنفسه.

```powershell
$reviewDir = (Resolve-Path 'target/photo-phase2').Path
$release = Join-Path $reviewDir 'approved-release'
$manifestSha = '36ea43cdd4d3b971b5b98274701449264ba0f09c81caf9c34fd0981619519ef1'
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

بعد إذن القراءة، استخدم الجلسة الآمنة وإعداد `$expectedTarget` من [دليل النشر](../DEPLOYMENT_GUIDE.md#examine-and-initialize-the-cloud-database). أدخل بيانات الاعتماد في الطرفية الخاصة. ثبّت المسار من لوحة Neon وتحقق من TLS وسجل Flyway والعدادات. إذا وُجد ترحيل معلّق أو فشل تطابق النسخة، أوقف الإجراء. أنشئ تقريرًا محليًا خاصًا خارج المستودع في مجلد مشفّر موجود مسبقًا.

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

يتطلب رفع الصور واختيار الغلاف من الموقع ترحيل `V25__managed_locality_photos.sql`. يبقى ترحيل V24 الخاص بالملفات الشخصية مستقلًا في التاريخ. إن أثبت الفحص أن الإنتاج ما زال عند V23، فلا يُنشر هذا البناء حتى تُراجع V24 على حدة ويُوافق عليها صراحة ضمن الترقية المنسَّقة. إذا اقتصر الإذن على الصور الثابتة، يُبنى إصدارها على أساس متوافق مع V23 دون مكوّن الإدارة الجديد. إذا ثبت أن V24 مطبقة وبصمتها صحيحة، تكون V25 وحدها معلّقة. اختبارات PostgreSQL تنطلق من مخطط V23 وتسجل سجلات عيّنة قبل ترقية معزولة.

بعد إذن القراءة، شغّل `diagnose` و`inspect` كما في الدليل أعلاه مستخدمًا JAR الإصدار المحدد، وثبّت المهاجرات المتوقعة، وتحقق من النسخة المشفرة واستعادتها محليًا. بعد **موافقة صريحة على المهاجرات المحددة** وإيقاف الكتابات:

```powershell
$backupHash = Read-Host 'Enter the SHA-256 recorded when this backup was created'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\apply-photo-schema.ps1 `
    -Jar $jar -ExpectedTarget $expectedTarget -ExpectedCurrent 24 -Backup $backup -BackupSha256 $backupHash
```

استعمل البصمة التي سُجّلت وقت إنشاء النسخة عند المقارنة. إذا أثبت الفحص V23 وصدر اعتماد منفصل لـV24، استخدم `-ExpectedCurrent 23 -AuthorizeV24`. يسجل السكربت حالة كل ترحيل مطبّق ويوقف الإجراء عند غياب التحقق من بصمات Flyway أو تغيّر قائمة الترحيلات المتوقعة أو عدم مطابقة النسخة المشفرة.

تأكد من أن سجل Flyway يطابق الإصدار دون فشل أو معلَّقات، ثم انشر فقط البناء الموافق، بعد إذن مستقل. اختبر صحة الخدمة ثم واجهات الرفع والمراجعة والغلاف ببيانات اختبار مصرح بها. لا ترفع صورًا اختبارية على الإنتاج بغير إذن منفصل. نفّذ نشر صور الأرشيف بالدفعات المعتمدة فقط عبر مسار `photo-preview` و`photo-apply` في القسم السابق. بصمة الحزمة الإضافية `dabaa77efa7b0c143cc2580bd49eff3d1e31c15a6057ef4d54c8d6af62f9e874` وبصمة المانيفست `23ee75d60e9c6e3ec191fc63544bdfed386bf06bef9f4924deb3e46ef7895231`. استخدم `target/photo-supplement` بدل مجلد المرحلة الثانية عند تجهيز تلك الدفعة. تخطيط مراتبها يتجنب مراتب الحزمة الأولى، وتقرر المعاينات المستقلة ما يصلح فعليًا للكتابة في قاعدة الهدف.

أغلق جلسة الطرفية الآمنة عند نهاية كل مرحلة. احتفظ بنسخة من إيصالات القرارات والبصمات وتقارير الفحص في المسار المشفر خارج Git، وانشر الأصول الثابتة قبل السجلات التي تشير إليها. تابع التحقق من بقاء الصور المرفوعة بعد تشغيل نسخة تطبيق جديدة تتصل بقاعدة البيانات نفسها.
