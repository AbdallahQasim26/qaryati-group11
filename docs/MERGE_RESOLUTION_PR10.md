# تقرير حل تعارضات Qaryati — PR #10

تاريخ التحقق: 2026-11-02. الفرع المحلي: `feature/qaryati-next-development`.

## الحالة التي وُجدت

كان هناك دمج محلي قيد التنفيذ من `fdd4e15` وفيه 24 ملفًا متعارضًا. لم يُنفذ reset أو stash أو abort، ولم تُحذف تغييرات المستخدم. حُفظت نسخة من الملفات والفهرس وحالة الدمج في المجلد المتجاهل:

`target/merge-safety-20261102-201253/`

بعد `git fetch origin` ظهر أن المصدر البعيد تقدم إلى `f05a059` وأن `origin/main` تقدم إلى `5e2b3db`، وهو commit بعنوان `Merge pull request #10`. أي إن PR #10 دُمج بالفعل أثناء تقدم العمل البعيد، لكن الملفات المحلية ظلت في حالة تعارض. احتفظ الحل البعيد بعدة ملفات من تنفيذ واحد، فغابت عنه بعض سلوكيات التنفيذ الآخر، ومنها جلسة التنقل وصفحة الدليل المتوافقة معها.

سبب التعارض الأصلي أن الفرعين نفذا ميزات المقارنة والمفضلة والإحصائيات والتنقل بصورة مستقلة انطلاقًا من أساس مشترك. لذلك ظهرت تعارضات تعديل/تعديل وإضافة/إضافة، مع صيغتي تخزين للمفضلة وعقدين لحقول الإحصائيات.

## الملفات الـ24 التي كانت متعارضة

```text
docs/API.md
scripts/browser-smoke.mjs
src/main/java/com/group11/qaryati/auth/SecurityConfig.java
src/main/java/com/group11/qaryati/statistics/StatisticsController.java
src/main/java/com/group11/qaryati/statistics/StatisticsService.java
src/main/java/com/group11/qaryati/village/VillageRepository.java
src/main/java/com/group11/qaryati/village/VillageService.java
src/main/resources/static/compare.html
src/main/resources/static/css/map.css
src/main/resources/static/css/site.css
src/main/resources/static/favorites.html
src/main/resources/static/index.html
src/main/resources/static/js/compare.js
src/main/resources/static/js/favorites.js
src/main/resources/static/js/home.js
src/main/resources/static/js/review.js
src/main/resources/static/js/site.js
src/main/resources/static/js/statistics.js
src/main/resources/static/js/village.js
src/main/resources/static/map.html
src/main/resources/static/review.html
src/main/resources/static/statistics.html
src/main/resources/static/village.html
src/test/java/com/group11/qaryati/StatisticsApiTests.java
```

## كيفية دمج السلوكيات

| المجال والملفات الرئيسية | الحل المتكامل |
| --- | --- |
| `SecurityConfig.java` | السماح بـ GET لصفحة `villages.html` والصفحات العامة والإحصائيات، مع الإبقاء على Bearer authentication وفحوص الصلاحيات ورفض بقية الطلبات. لم تُمنح صلاحيات اعتمادًا على التخزين في المتصفح. |
| `site.js` و`review.js` و`review.html` | الاحتفاظ بجلسة sessionStorage داخل التبويب، واستعادتها وفحصها عبر `/auth/me`، ومسحها عند 401 أو الخروج. الاحتفاظ بتأكيد قرارات المراجعة وتغيير الأدوار، وإظهار الحقول المتغيرة، وحماية الطلبات من تغير الجلسة. |
| الرئيسية والدليل وCSS | إبقاء البحث المضمن في الرئيسية و`/#discover`، وإضافة ملخص الإحصائيات والبحث والرأس والتذييل الموحدين. إبقاء `/villages.html` مع البحث المؤجل واستعادة الفلاتر من الرابط. |
| `compare.html` و`compare.js` | عرض جميع سجلات السكان بسنواتها ومصادرها، والأوصاف التاريخية والمعالم والزراعة والخدمات. الاحتفاظ بتحذير اختلاف أحدث سنتين، ودعم الرابطين `first/second` و`a/b`، ومنع مقارنة القرية بنفسها، وإلغاء الطلب عند تغيير الاختيار أو إعادة التعيين. |
| المفضلة و`favorite-store.js` | مخزن واحد يقرأ مصفوفات IDs ومصفوفات `{id,nameAr}` القديمة، ويكتب IDs عامة فقط. يبقي التفضيلات مؤقتًا في ذاكرة الصفحة عند فشل التخزين مع رسالة صريحة، ويعالج البيانات التالفة والسجلات غير المتاحة. ملف `favorite-store.js` مدخل توافق ولا ينشئ مخزنًا ثانيًا. |
| `StatisticsService.java` و`StatisticsOverview.java` | endpoint واحد واستعلامات تجميع ضمن snapshot للقراءة فقط. الإبقاء على حقول الفرعين بأسماء توافق متساوية، وعدّ القرى الفريدة والسجلات والمصادر والروابط المرجعية، والتجميع حسب السنة والمحافظة. |
| `statistics.html` و`statistics.js` | الاحتفاظ برسوم أعداد السجلات حسب السنة، وتغطية الإحداثيات، وروابط المحافظات وجداولها، وإضافة رسم اتجاه سكان القرية فقط عند توفر سنتين مختلفتين. إصلاح محور الرسم عندما تكون كل أعداد السكان صفرًا دون اختلاق قيم للسكان. |
| `VillageRepository.java` و`VillageService.java` | توحيد مطابقة العربية والإنجليزية وتهجئات العربية والهروب من الرموز `%` و`_` و`!`، مع إبقاء allowlist للترتيب والترقيم وعقد البحث الحالي. |
| ملف القرية والخط الزمني | الاحتفاظ بعكس ترتيب الأحداث، وإبقاء غير المؤرخ في النهاية، وتوسيع الأوصاف والمصادر، وروابط المفضلة والمقارنة والخريطة واقتراح تعديل لقرية محددة. |
| الخريطة وCSS | الاحتفاظ بتنفيذ Leaflet/MapLibre الواحد، والبحث والفلاتر والاكتشاف القريب وروابط الملفات والمقارنة والمصادر، والتسميات العربية ونسب البيانات. |
| الاختبارات والتوثيق | الاحتفاظ بحالات الاختبار في الفرعين وتكييف محددات الواجهة مع التنفيذ المدمج. أُضيف `StatisticsContractTests.java` لحفظ اختبارات العقد الآخر والتحقق من تطابق أسماء التوافق. لم تُعطّل اختبارات للحصول على النجاح. |

## قاعدة البيانات والأسرار

- V1–V8 محفوظة دون أي تغيير مقارنةً بـ `origin/main`؛ V8 إضافة موجودة في main وليست migration جديدة أُنشئت لحل التعارض.
- كل اختبارات الكتابة تعمل في cluster مؤقت داخل `target/` بعد التحقق من PID ومجلد البيانات وهوية التشغيل.
- لم تُقرأ بيانات اتصال `.env`، ولم تُستخدم قاعدة المطور أو Neon، ولم يُنفذ clean أو حذف لـ target بأكمله.
- واجهت إحدى جولات التشغيل class مولدًا من IDE بصيغة Java 25 بينما المشروع Java 21. أُعيد بناء ملفات `.class` المولدة فقط باستخدام Java 21، دون تغيير المصدر أو إعدادات المستخدم أو قواعد البيانات.
- `.env` متجاهل وغير متعقب؛ `.env.example` الموجود سابقًا هو ملف البيئة المتعقب. بقي `.vscode/launch.json` غير متعقب وخارج ملفات الدمج المرحلية.

## التحقق

الأوامر:

```powershell
.\mvnw.cmd -DskipTests compile

Get-ChildItem src/main/resources/static/js -Recurse -Filter '*.js' |
  ForEach-Object { node --check $_.FullName; if ($LASTEXITCODE -ne 0) { throw 'Invalid JavaScript' } }

$env:QARYATI_BROWSER_REAL_TILES = '1'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests

git diff --check
git diff --cached --check
git ls-files -u
```

نتيجة Java النهائية: **76 اختبارًا ناجحًا، 0 فشل، 0 أخطاء، 0 متخطى**. نجح Maven verify وتجميع JAR. تشمل الاختبارات Flyway V8، المصادقة والصلاحيات والمراجعة، الإحصائيات وعقديها، والبحث والخريطة.

نتيجة المتصفح النهائية: **55 فحصًا ناجحًا، 0 فشل**، بما فيها تحميل الخريطة الحقيقية وتسمياتها العربية ونسب المصادر، واستمرار الدخول بعد التنقل والتحديث، والتحقق من تزوير الدور، والمقارنة والمفضلة والخط الزمني وحالات الفشل وإعادة المحاولة والجوال. تحققت أيضًا حالة رسم سجلات سكان كلها صفر دون إحداثيات SVG غير صالحة.

السجل النهائي: `target/merge-verification.log`. الصور: `target/browser-results/`. كلاهما متجاهل من Git. لم تُعد هذه المهمة تشغيل تطبيق المطور أو تطبق V8 على قاعدة المطور؛ التشغيل الذي نفذته الاختبارات يستخدم قاعدة مؤقتة فقط.

## Git والخطوة التالية

حلّت جميع مداخل التعارض في الفهرس، ولم يُنشأ commit أو push. بقي HEAD الأصلي `3a57852` دون تغيير. عُدّل مرجع **الدمج المعلّق فقط** من `fdd4e15` إلى أحدث `origin/main` وهو `5e2b3db`، بعد التحقق أن الأخير يحتوي أصل الدمج السابق والمصدر البعيد `f05a059`. يضمن هذا أن commit الذي ينشئه المستخدم يشمل التاريخ البعيد الحالي ويمكن دفعه دون force push. لم يُنقل فرع main.

لأن PR #10 دُمج بالفعل، لا يمكن تحديثه بطلب دمج جديد في نفس PR. بعد إنهاء commit ودفع المصدر، افتح **PR متابعة إلى main** لمراجعة إصلاح التكامل.

الأوامر التالية للمستخدم فقط، ولم ينفذها الوكيل:

```powershell
git fetch origin
git status
git diff --cached --check

# توقف إذا تغير main منذ التحقق؛ لا تنفذ commit أو push عند فشل هذا الشرط.
if ((git rev-parse MERGE_HEAD) -ne (git rev-parse origin/main)) {
    throw 'origin/main changed; integrate and retest before committing'
}

git commit -m "Integrate Qaryati features and resolve merge conflicts"
if ($LASTEXITCODE -ne 0) { throw 'Merge commit failed' }

git merge-base --is-ancestor origin/feature/qaryati-next-development HEAD
if ($LASTEXITCODE -ne 0) { throw 'Remote source advanced; do not force push' }

git push origin feature/qaryati-next-development
```

بعد الدفع، افتح مقارنة GitHub بين `main` و`feature/qaryati-next-development` وأنشئ PR متابعة. لا حاجة إلى `git add .`؛ ملفات الحل مرحلية بالفعل، وملف VS Code المحلي خارجها.

## الحالة النهائية

```text
MERGE CONFLICTS RESOLVED: YES
ALL TESTS PASSING: YES
SAFE TO UPDATE PULL REQUEST: NO
```

القيمة الأخيرة تخص **PR #10 نفسه لأنه دُمج بالفعل**. الكود المدمج محليًا جاهز لإنهاء commit ودفع المصدر دون force، ثم إنشاء PR متابعة إلى main. لم يُنفذ أي commit أو push أو دمج إلى فرع main محليًا بواسطة الوكيل.
