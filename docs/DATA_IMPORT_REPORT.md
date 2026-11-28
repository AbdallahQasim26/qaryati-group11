# تقارير دمج بيانات التجمعات الفلسطينية

## دفعات المراجعة الجغرافية

استُخدم الجرد السابق وملفات الأدلة بدل إعادة تنفيذه. توجد الملفات القابلة للمعاينة في [مجلد المراجعة](../data/localities/review-2026-11-28/).

| الملف | المحتوى | نقاط مرشّحة |
| --- | --- | ---: |
| `gaza-candidates.json` | 31 هوية. شمال غزة 5، غزة 4، دير البلح 10، خان يونس 8، رفح 4 | 24 |
| `palestine-1948-candidates.json` | 23 هوية، منها 12 معاصرة و11 مهجّرة | 20 |
| `lifta-correction.json` | إضافة تصنيف جغرافي للهوية القائمة `Q2599091` دون تغيير معرفها أو تاريخها | 0 |
| `gaza-contribution-drafts.json` | 31 مسودة لإرسال كل هوية على حدة إذا اختار المساهم مسار التحقق عبر الموقع | 0 |
| `unresolved.json` | المغراقة والبريج خارج دفعة غزة القابلة للاستيراد بانتظار فصل النطاقين. يبقى ربط عين حوض التاريخية والحديثة خارج الدفعة | 0 |

إجمالي المرشّحات الجديدة الجاهزة للمراجعة **54** بهويات خارجية مميزة، إضافة إلى تصحيح لفتا. الإحداثيات الـ44 المقترحة تظل غير موثّقة. لم تُعتمد إضافة جديدة. القرى المهجّرة في الدفعة موزعة على حيفا 2، عكا 2، الخليل 2، وكل من صفد والناصرة وجنين والقدس والرملة 1. حافظت إقرث على الهوية الحالية. بيّن مرجع PalQuest أن الجليل هو اللواء وعكا هي القضاء، فزالت شبهة أن اختلاف التسمية يشير إلى هويتين. بقيت إحداثيات لفتا خارج ملف التصحيح بسبب اختلاف النقاط السابقة. [PalQuest عن إقرث](https://www.palquest.org/en/place/17011/iqrit) · [المسح الأثري للفتا](https://hadashot.iaa.org.il/report_detail_eng.aspx?id=1619) · [خريطة خط الهدنة في القدس](https://unispal.un.org/pdfs/OCHA_SpFocus-EJer.pdf)

يسجّل `identity-audit.json` سبب التنبيه لكل واحدة من المطابقات المحتملة الـ78. حُسمت إقرث ولفتا كمرجعين لهويتين قائمتين، وتبقى 76 حالة للمراجعة الفردية. جُمّعت إشارات تداخل الأسماء الـ988 في 468 مجموعة مترابطة. تضم 22 إشارة مرتبطة بمعرّف معروف في الدفعة أو بالهويتين القائمتين، وتبقى 966 إشارة بحاجة إلى مطابقة. لا تعني المجموعة أن سجلاتها مكرّرة. القبيبة في الرملة والخليل والقدس مثال على تجمّعات متميزة ذات أسماء متشابهة.

تعتمد الدفعة على حقائق Wikidata المهيكلة تحت CC0، مع شواهد من الإحصاء الفلسطيني والأونروا وسجلات السلطات المحلية والمراجع التاريخية. أُبقيت نصوص المراجع وجداولها ومضلعاتها الخام في مواضعها الأصلية. تقيس مطابقة النقطة مع مضلع الإحصاء اتساقًا مكانيًا لعام 2017، ولا تثبت الإشغال الحالي أو حالة الموقع. [ترخيص Wikidata](https://www.wikidata.org/wiki/Wikidata:Licensing) · [جدول رفح](https://www.pcbs.gov.ps/Portals/_Rainbow/Documents/rafa.htm) · [مخيمات غزة لدى الأونروا](https://www.unrwa.org/where-we-work/our-locations/gaza-strip)

تتحقق المعاينة من البنية والتكرار دون الكتابة. تبقى المسودات من دون تاريخ اعتماد، ولذلك يرفضها الاستيراد العادي. تدعم اللقطة العامة V3 نقل التصنيف الجغرافي الصريح، وتستمر قراءة V2 مع الحفاظ على تصنيف موجود في القاعدة المستقبلة. يراجع التطبيق سجلات الاستيراد الملتزم بها كل ثانيتين افتراضيًا ويجدّد الكاش بينما يبقى مفعّلًا. راجع [دليل المعاينة والتطبيق ومشاركة الفريق](DATA_IMPORT_GUIDE.md).

- اكتمل إعداد ملفات المرشّحات والمطابقات، وإعادة توليد الملفات السبعة من المزودين والنسخة المثبّتة من الفهرس. تطابقت الملفات المولّدة بنيويًا مع الملفات المرفقة.
- اكتمل اختبار انتقال البيانات بين V2 وV3 باستعمال قواعد معزولة تختلف فيها معرّفات الصفوف، مع حفظ المنطقة وإبقاء علامة الإحداثيات غير الموثّقة كما هي. نجح الاستيراد المكرر من دون إنشاء نسخة إضافية.
- عالجت معاينة CLI المعزولة 31 صفًا لغزة و23 لأراضي 1948 بلا أخطاء بنيوية أو تعارض في القاعدة المختبرة. وجدت معاينة لفتا سجلًا قائمًا واقترحت تحديثًا واحدًا دون كتابة. أضاف الاستيراد التجريبي للدفعة السابقة 33 سجلًا مع حفظ خمسة، ثم تخطّى السجلات الـ38 في إعادة التطبيق. سُجلت مسودة مخيم جباليا في اختبار API كطلب معلّق دون نشر.
- نجح فحص حي للخريطة المعزولة. ظهر مضلّع بتير على سطح المكتب والهاتف، واشتغلت بلاطات الشوارع والتضاريس والأقمار الصناعية والخريطة المصغرة. أظهرت طبقة الأسماء العربية المتجهة 48 تسمية عربية وصفر تسمية عبرية في مساحة العرض المفحوصة.
- نجح 333 اختبار Java على PostgreSQL معزول، و128 فحص Playwright مع الكاش مفعّلًا، و9 اختبارات Python. شملت اختبارات المتصفح معاينة الدفعات، وتحديث نتائج الإحصاء والخريطة بعد الاستيراد من عملية منفصلة، وفتح علامة إقرث وعرض بطاقتها.
- بقيت الموافقة المستقلة على كل هوية وحقولها، وحسم المغراقة والبريج والتداخلات التاريخية، ثم معاينة نسخة اعتماد جديدة وتطبيق بصمتها بإذن صريح. لم يُجرَ اتصال كتابة بقاعدة التطوير.

## التوسّع الجغرافي في 2026-11-28

كان `feature/abdallah-qasim` مطابقًا لفرعه البعيد عند `93554a8`، ويحتوي `origin/main` عند `5e6728c`. لم يتطلب التزام دمج جديدًا. بقي ملف PDF غير المتتبّع محفوظًا. نُفّذت اختبارات التطبيق والاستيراد والقياس على PostgreSQL معزول دون استخدام قاعدة التطوير.

### خط الأساس المنشور

تضم قاعدة Flyway النظيفة خمسة تجمعات في الضفة الغربية، مع خمسة مواقع مسندة. الدفعة المراجعة الموجودة `starter-2026-11-02.json` تضم 38 هوية. حافظ الاستيراد الاختباري على السجلات الخمسة ومعرّفاتها وأضاف 33 هوية في القاعدة المعزولة. تكرار الاستيراد تخطّى السجلات الـ38. التوزيع بعد الدفعة 36 في الضفة وفق المحافظة المعاصرة، صفر في غزة، إقرث في نطاق أراضي 1948 عبر معرّفها المستقر، ولفتا غير مصنفة جغرافيًا في المرشح الحالي. الدفعة تصنّف 18 مدينة و8 بلدات و9 قرى و3 بلا نوع. الحالات 36 معاصرة و2 مهجّرة، إقرث في قضاء عكا ولفتا في قضاء القدس. غابت الأسماء البديلة من ملف الدفعة في 9 هويات، والقضاء التاريخي في 36. تضم الدفعة 28 زوج إحداثيات جديدًا، ويبلغ المجموع مع البذور 33 من 38. تحققت عينة حية من خمسة مضلّعات معاصرة عبر PCBS. جردت الواجهة صورة منشورة واحدة مدرجة لبتير.

### الاكتشاف والمطابقة

| البيان | العدد |
| --- | ---: |
| سجلات طبقة PCBS لعام 2017 | 593 |
| الضفة الغربية في طبقة PCBS | 560 |
| غزة في طبقة PCBS | 33 |
| فهرس Palestine Open Maps قبل تصفية المجموعة والأسماء | 2,490 |
| مرشّحات POM الموضوعة للمراجعة | 1,169 |
| إجمالي المرشّحات المعلّقة من المصدرين، قبل حسم التداخل | 1,762 |
| مطابقات اسمية محتملة مع الدفعة السابقة | 76 إشارة إلى 37 هوية |
| مؤشرات قرب حتى 250 مترًا من نقطة في الدفعة | 17، منها اثنتان أضافتا تنبيهًا بلا تطابق اسم |
| مجموع المطابقات المحتملة مع الدفعة | 78 |
| بلا تطابق مع الدفعة وفق البحث الأولي | 1,684، قبل التحقق من هوياتها |
| لها اسم مطابق لمرشّح آخر | 988 |
| معرّفات مكررة من المزود نفسه | 0 |
| مرفوضة لغياب اسم عربي أو معرّف صالح | 99 |
| مرشّحات بحالات تهجير حسب POM | 540 |
| أزواج إحداثيات صالحة من حيث النطاق في المرشّحات | 1,169 نقطة من POM، دون اعتمادها للنشر |
| إضافات جديدة معتمدة للنشر | 0 |

محافظات غزة في مرجع PCBS هي شمال غزة 5، غزة 5، دير البلح 11، خان يونس 8، ورفح 4. هذا جرد للمرجع المحدد لعام 2017. تحتفظ عينة POM باثني عشر سجلًا تفصيليًا وقيم السكان بتاريخها الأصلي عند توفرها. تسميات نطاقاتها 9 غزة، و2 Galilee، و1 Lydda على لسان المصدر. حُفظ اختلاف تسمية إقرث بين `Galilee` في عينة POM و`Acre` في الدفعة المراجعة للمطابقة البشرية. لا يُعدّ اختلاف مستوى التصنيف إثباتًا لتعارض الحقيقة التاريخية. لا يُستنتج نطاق أراضي 1948 من موقع تقريبي أو اسم قضاء. لا يوجد بعد عدد نهائي للهويات الجديدة الفريدة أو تغطية كاملة للأقضية.

يقتصر الترشيح الآلي من فهرس POM على السجلات التي تحمل المجموعة `Palestinian` في الفهرس. قد تكون هويات فلسطينية تاريخية ذات تصنيف حديث مختلف خارج هذا المسح. رقم 540 يصف حالات التهجير لدى المزود ضمن هذا النطاق.

سجل الجلب ومجاميع الأنواع والحالات كما سماها المزود وبصمات ملفات الأدلة في [تقرير الاكتشاف المهيكل](../data/localities/reports/coverage-discovery-2026-11-28.json). يبيّن [جرد المصادر](DATA_SOURCES.md#geographic-discovery-2026-11-28) نتائج طلبات PCBS وPOM وويكيبيديا العربية والإنجليزية وWikidata، وحدود الوصول والترخيص. بقيت مضلّعات PCBS ضمن التكامل الموجود، وجُردت صورة مرخّصة لمعْلم إقرث في Commons دون إضافة صورة جديدة إلى الموقع. لم تُعاد مشاركة أي دفعة خام أو بيانات حدود أو صور من الاكتشاف.

### التنفيذ وإعادة الإنتاج

أضاف V21 نوع المخيم وحقل المنطقة على بيانات التصنيف المرتبطة بهوية التجمع. يشارك الدليل والخريطة التصنيف عبر `geographicRegion`، وتُحسب خيارات المحافظة والقضاء وأعداد الإحداثيات من السجلات المنشورة. أضيف مسار اكتشاف محلي بترقيم صفحي، مهلات وإعادة محاولة محدودة، كشف تكرار ومطابقات وتقارير قابلة لإعادة الإنتاج. يصدر اختياريًا مسودة هوية لغزة للدمج في مسار المساهمات القائم. تظل الإضافات الآلية خارج قائمة النشر. تُراجع المطابقات والحقوق يدويًا؛ الدفعة المعتمدة تمر بالمعاينة والبصمة ومعاملة المستورد الحالية. السجل المعلّق يمكن إرساله عبر المساهمة المعتادة ومراجعته من شخص آخر.

يتبع عبد الله وقيس وأيهم وعلي الأوامر نفسها بعد توفر التغييرات في فرع مشترك. الأوامر الآتية تتحقق من الدفعة الموجودة في قاعدة اختبار مملوكة للأداة. تعرض نتيجة المعاينة والتطبيق وإعادة التطبيق دون فتح قاعدة التطوير.

```powershell
git fetch origin
git switch feature/abdallah-qasim
git pull --ff-only
python .\scripts\stage-locality-coverage.py --batch-size 150 --historical-details 12
python .\scripts\test_stage_locality_coverage.py
$env:QARYATI_CACHE_ENABLED = 'false'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
Remove-Item Env:QARYATI_CACHE_ENABLED
```

يشرح [دليل الاستيراد](DATA_IMPORT_GUIDE.md) المعاينة واعتماد البصمة وتبادل دفعات الإصدار الأول المراجعة. في تلك المرحلة لم تتضمن اللقطة العامة V2 التصريح الجغرافي الصريح. تعالج المتابعة أعلاه هذا القيد عبر V3. لا يتوفر استيراد جماعي عبر HTTP أو نشر آلي لبيانات المزود. تعرض [وثيقة الأداء](PERFORMANCE.md#geographic-filtering-benchmark-2026-11-28) نتائج HTTP و`EXPLAIN ANALYZE` وk6 مع حدود القياس.

### الاختبارات والملفات

- نجح 328 اختبار Java على PostgreSQL معزول، دون فشل أو تخطٍ. نجح 127 فحص Playwright على Edge، منها تصفية المنطقة، نتائج غزة الفارغة، الربط بين الدليل والخريطة، حفظ إقرث، المساهمة، مراجعة مستقلة ولوحة الإدارة. عُطّل التخزين المؤقت في عملية المتصفح المعزولة لتظهر تغييرات أداة الاستيراد التي تعمل في عملية منفصلة.
- نجحت سبعة اختبارات Python لأخطاء الترقيم ومعرّفات التحكم والتكرار والمطابقة والقرب وصياغة المسودة. ولّد أمر المسودة ملفًا محليًا من مرشّح PCBS حيّ للاختبار، دون إرساله أو اعتماده. تحقق Swagger Parser من تطابق ملفي OpenAPI وصحتهما.
- نجح فحص حيّ لبلاط الشوارع والتضاريس والأقمار الصناعية وخريطة بتير المصغّرة. ظهر مضلّع بتير من PCBS على الهاتف وسطح المكتب. أظهرت طبقة الأسماء العربية 48 نتيجة تسمية عربية وصفر تسمية عبرية في مساحة العرض المفحوصة.
- شملت الملفات الجديدة `stage-locality-coverage.py` واختباراته، وتقرير الاكتشاف المهيكل، و`GeographicRegion.java` وترحيل `V21__geographic_coverage.sql`. شملت التعديلات المستورد ونموذج التصنيف وفلترة الدليل والخريطة، صفحات HTML/JS/CSS ذات الصلة، ووثائق API وOpenAPI وERD والمعمارية والتتبّع والأداء والاستيراد، وأدوات اختبارات Java وPlaywright والقياس.
- ظل الفرع مطابقًا لفرعه البعيد في الالتزامات ويحتوي `origin/main`. التغييرات المحلية قيد المراجعة ولم تتضمن التزامًا أو دفعًا أو نشرًا.

## دفعة التجمعات الفلسطينية 2026-11-02

## 1. ملخص التنفيذ

أُضيف نموذج للتجمعات المعاصرة والتاريخية، ومستورد JSON قابل لإعادة الاستخدام، ودفعة موثقة من 38 هوية جغرافية، وربط بالبحث والخرائط والملفات والإحصاءات والمفضلة والمقارنة. بقي تصميم قريتي العربي RTL وخطوطه وألوانه وروابطه الأصلية. لا يجري استيراد البيانات عند تشغيل Spring Boot المعتاد.

عند الاستئناف كانت بنية النموذج وV9 والمستورد والدفعة وإسناد المصادر وتكامل API والواجهة والاختبارات موجودة بالفعل. استُعيدت حالة الملفات والمعاينات والاختبارات دون إعادة التنفيذ أو حذف التغييرات. استُكملت معالجة تفاعل مجموعات الخريطة: اختيار المكان يكشف علامته فورًا، ولا يعيد تكبير مؤجل لمنظر قديم بعد تغيير المرشح. ثم أُعيد التحقق الشامل على PostgreSQL معزول وEdge وChrome، وحُدثت معاينة التطوير للقراءة فقط والتقرير النهائي.

## 2. Git

الفرع: `feature/palestinian-localities-data`. نقطة الانطلاق `e73f5b1`؛ تم التأكد من مطابقة main مع GitHub عند البدء. التغييرات غير ملتزمة؛ لم يحدث commit أو push أو merge أو deploy أو إنشاء PR. يوجد 74 مسارًا متغيرًا/مضافًا في Git، منها `.vscode/launch.json` الذي كان موجودًا قبل هذه المهمة ولم يُعدّل. حُفظت حالة الملفات وتهيئتها الموجودة في index عند الاستئناف. القائمة الكاملة في نهاية هذا التقرير.

## 3. PostgreSQL والتطبيق الجاري

نجح الاتصال الفعلي باستعمال إعدادات `.env` إلى `localhost:5432/qaryati_test_db`، بالمستخدم المحلي المكوّن. نجحت المصادقة وصلاحيات القراءة والإضافة والتحديث. لم تُعرض كلمات المرور، ولم تُغيّر الأدوار أو كلمات المرور، ولم يُستخدم Neon.

قاعدة التطوير بقيت عند V8 وبخمسة سجلات؛ لم يُطبّق عليها استيراد أو ترحيل. جُددت المعاينة الفعلية للقراءة فقط بتاريخ 2026-11-03 في `data/localities/reports/development-preview-2026-11-02.json` مع حفظ اسم الملف السابق. أكد استعلام أخير داخل جلسة read-only: عدد السجلات 5، آخر ترحيل 8، وجدول تدقيق المستورد غير موجود. التطبيق الموجود أصلًا على 8081 حُفظ قيد التشغيل؛ اختبارات النسخة الجديدة استعملت تطبيقًا آخر وقواعد مؤقتة. تشمل الواجهة توافقًا مع استشهادات مواقع V7 الخمسة عندما تعمل مع API القديم؛ لا تتجاوز قيمة verified=false الصريحة.

## 4. المصادر التي استُخدمت فعلًا

جرت مراجعة ويكيبيديا العربية، وPalQura، وMawdoo3، وPCBS، وPalestine Open Maps، وPalQuest، وOpenStreetMap، وWikidata. كما روجعت مراجع UNESCO الخاصة بتدقيق V8. تاريخ جلب بيانات الدفعة ومراجعة المصادر: 2026-11-02. الروابط الفعلية وقيود الإتاحة والترخيص في [DATA_SOURCES.md](DATA_SOURCES.md).

المصدر المنظم القابل لإعادة الاستخدام هو بيانات Wikidata تحت CC0، مع نسخ أدلة تتضمن أرقام المراجعات ودقة الإحداثيات ومراجع البيانات. طُوبقت الأرقام السكانية المهمة مع PDF رسمي من PCBS. لم تُنسخ جداول PCBS أو أوصاف PalQura/Mawdoo3 أو مجموعة POM ذات حقوق إعادة استخدام غير محسومة. PalQuest أعاد 403 للطلبات المباشرة، واستُخدم النص المفهرس الذي أتاحته أداة البحث لكتابة ملخص أصلي قصير عن لفتا مع مرجعه.

## 5. الأعداد وفصل البيئات

| البيان | الملف المجهز | تجربة قاعدة نظيفة معزولة | ما أُضيف إلى التطوير |
| --- | ---: | ---: | ---: |
| الهويات الممثلة | 38 | 38 | 0؛ ما زالت السجلات الأصلية 5 |
| سجلات جديدة | 33 | 33 | 0 |
| مطابقات للسجلات الأصلية | 5 | 5، مع حفظ معرّفاتها | 0 تطبيقات |
| مدن | 18 | 18 | لم يُطبّق التصنيف |
| بلدات | 8 | 8 | لم يُطبّق التصنيف |
| قرى | 9 | 9 | لم يُطبّق التصنيف |
| نوع غير موثق | 3 | 3 | لم يُطبّق التصنيف |
| تجمعات مهجّرة | 2 | 2، ضمن القرى التسع | 0 |
| أزواج إحداثيات جديدة | 28 | 28، والمجموع 33 مع المواقع الأصلية | 0 |
| ملاحظة سكان جديدة | 1 | 1؛ المجموع 24 مع سجلات V8 | 0 |
| حدث تاريخي جديد | 1 | 1، عن لفتا بسنة 1948 فقط | 0 |
| روابط مصدر جديدة | 39 | 39 | 0 |
| أخطاء تحقق أو صفوف مرفوضة داخل الدفعة | 0 | 0 | لا يوجد تطبيق |

تغطي الدفعة 11 محافظة معاصرة وعينة تاريخية، ولا تمثل جميع التجمعات الفلسطينية. بعض اختبارات المتصفح تنشئ سجلين اصطناعيين إضافيين في قاعدتها المؤقتة؛ لذلك لا يُخلط مجموع تلك القاعدة بعد الاختبارات مع 38 سجلًا حقيقيًا في الدفعة.

المراجعة اليدوية: هوية واحدة مستبعدة مؤقتًا، هي الولجة؛ و9 مسائل حقائق على سجلات محتفظ بها: ثلاثة أنواع، وخمسة مواقع، ويوم حدث تاريخي واحد. المجموع 10 بنود في `manual-review.json`، وليس 10 تجمعات مرفوضة. لم تُحوّل نتائج بحث مفقودة لعنوانَي Bani Zeid وDeir Ghassana إلى سجلات موثقة.

## 6. تغييرات قاعدة البيانات

ترحيل جديد فقط: `V9__locality_classification_and_imports.sql`. لم تُعدّل V1–V8.

- جداول `locality_metadata` و`locality_external_ids` و`source_metadata` و`locality_import_runs`.
- مصدر اختياري للاسم؛ وطريقة الملاحظة السكانية؛ وعلامة التحقق ونوع الموقع المعاصر/التاريخي.
- السماح بمحافظة null للتجمع التاريخي؛ دون تغيير قيم السجلات القائمة أو شكل صف villages الذي تعتمد عليه بصمة طلبات التعديل.
- فهارس للأنواع والحالات والقضاء والأسماء المطبّعة والإحداثيات، ودالتان منفصلتان لتطبيع المطابقة والبحث مع حفظ الدلالة الحرفية للرموز الخاصة.

## 7. نظام الاستيراد

الافتراضي معاينة لا تكتب إلى قاعدة البيانات. التحقق يشمل أسماء Unicode والمصادر والتواريخ والإحداثيات والسنة السكانية وطريقة العد والمعرّفات الخارجية والتكرار. المطابقة بالمعرّفات أولًا، ثم هوية عربية وإنجليزية مؤهلة بالمنطقة؛ لا دمج تلقائي بالاسم وحده. تعارض القيم السكانية بين مصادر السنة نفسها يتطلب مراجعة أيضًا.

التطبيق يتطلب checksum الملف الذي روجع. يُعاد التخطيط داخل معاملة serializable مع أقفال، وتمنع أي مشكلة تحقق/التباس تطبيق الدفعة كاملة. لا تُستبدل الأسماء أو الأوصاف أو المواقع المعتمدة أو قيم السكان المنشورة. تكرار التطبيق يُنتج 38 SKIP دون تكرار البيانات؛ يضاف فقط سجل تدقيق نجاح جديد.

التعليمات الكاملة في [DATA_IMPORT_GUIDE.md](DATA_IMPORT_GUIDE.md). التنسيق المدعوم حاليًا JSON؛ لا يدّعي المستورد دعم CSV.

## 8. تكامل الموقع

الرئيسية والدليل والملف والخريطة والإحصاءات والمفضلة والمقارنة تدعم أنواع التجمعات. أُضيفت مرشحات النوع والحالة والقضاء التاريخي، وروابط اكتشاف وأعداد فعلية. بقيت الروابط القديمة ومعرّفات المفضلة. استعلامات الدليل مرقمة؛ وواجهة الخريطة محدودة بـ1000 نتيجة للصفحة، مع تجميع العلامات المتقاربة وإظهار المكان المختار. جرى حفظ attribution وضبط ارتفاع الخريطة حسب المساحة المتاحة.

يمكن اقتراح تعديل ومراجعته لتجمع تاريخي ذي محافظة مفقودة دون اختراع محافظة؛ يظل الحقل مطلوبًا للتجمعات المعاصرة والاقتراحات الجديدة. لم تتغير بنية cookie أو CSRF أو صلاحيات الأدوار. الفصل عن مخرجات IDE في `target/locality-build/` يمنع تعارض ملفات IDE مع هدف المشروع Java 25.

## 9. إسناد الحقائق

الأسماء المستوردة ومعرّفاتها لها مصادر. للتصنيف والهوية مرجع مستقل، وللإحداثيات مصدر وتاريخ جلب ونوع موقع وحالة تحقق. السكان يحتفظون بالقيمة والسنة والمصدر وطريقة العد؛ أُضيف فقط رقم بيت فوريك 13,477 لتعداد 2017 بعد مطابقته مع PCBS. ليس رقمًا للسكان الحاليين. الحدث التاريخي يحمل مرجعه ووصفًا أصليًا موجزًا، ولا يُستنتج يوم غير مثبت.

## 10. تدقيق V8

يشمل [V8_DATA_AUDIT.md](V8_DATA_AUDIT.md) كل مجموعات الادعاءات: 23 ملاحظة سكان و13 حدثًا و5 معالم و4 سجلات زراعة. تأكدت الأرقام الخمسة لسنة 2017 من جدول PCBS النهائي، وتأكد حدثا UNESCO لبتير 2014 وسبسطية 2026 من المصادر الرسمية. بقيت تفاصيل عثمانية وأرقام أقدم وأوصاف معمارية بحاجة إلى المراجع الأصلية. لم يُستبدل رقم دير استيا 3,696 بالرقم المختلف 3,599 الذي ظهر في Wikidata.

## 11. نتائج الاختبارات

التحقق النهائي بتاريخ 2026-11-03:

| الفحص | النتيجة الفعلية |
| --- | --- |
| Maven verify وتجميع Java 25، في جولتي Edge وChrome | 111 اختبارًا في كل جولة: 0 فشل، 0 أخطاء، 0 تخطٍّ |
| اختبارات المستورد المستهدفة، ضمن المجموع | 22 تكاملًا + 2 تحليل/تطبيع؛ كلها نجحت |
| بقية اختبارات backend، ضمن المجموع | 87؛ كلها نجحت |
| Edge | 74 فحص متصفح ناجحًا، 0 فشل |
| Chrome | 73 فحص متصفح ناجحًا، 0 فشل |
| التطبيق الأصلي على 8081، ضمن جولة Edge | 9 فحوص إضافية للقراءة فقط؛ كلها نجحت |
| axe-core 4.11.0، الهاتف واللوحي وسطح المكتب | 0 مخالفات مسجلة لقواعد WCAG 2.2 AA والقواعد المشمولة |
| التطبيق الفعلي للدفعة في PostgreSQL مؤقت | 38 معالجة: 33 جديدة و5 مطابقات؛ 0 خطأ و0 التباس |
| إعادة تطبيق الدفعة | 38 SKIP؛ 0 إضافة أو تحديث أو تكرار حقائق/مصادر |
| علامات التعارض وgit diff --check | لا علامات تعارض؛ نجح الفحص |

حُفظت تقارير عامة قابلة للمراجعة: [التطبيق المعزول](../data/localities/reports/isolated-applied-2026-11-03.json)، و[إعادة التطبيق](../data/localities/reports/isolated-repeat-2026-11-03.json)، و[معاينة التطوير](../data/localities/reports/development-preview-2026-11-02.json). معرّفات السجلات الجديدة في تقارير الاختبار تخص قواعدها المؤقتة. تطابق التقارير الثلاثة بصمة الدفعة `a1b84e094ca1631c326882465a32b50d1f342956e74cc61e0eb30d8912cfde61`.

السجلات والصور التفصيلية محلية ومهملة في Git: `target/locality-resumed-edge-final.log` و`target/locality-resumed-chrome-final.log`، و`target/browser-results-edge-resumed-final/` و`target/browser-results-chrome-resumed-final/`. توقفت كل قاعدة مؤقتة مملوكة للمشغّل بعد اختباراتها؛ بقي التطبيق الأصلي قيد التشغيل.

الأوامر المستعملة:

```powershell
$env:QARYATI_BROWSER_CHANNEL='msedge'
$env:QARYATI_BROWSER_PORT='8081'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
$env:QARYATI_BROWSER_CHANNEL='chrome'
Remove-Item Env:QARYATI_BROWSER_PORT -ErrorAction SilentlyContinue
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
```

تشمل الاختبارات ترقية V8→V9 وتطبيق CLI فعليًا على قاعدة مستقلة، ومعاينة V8 دون ترحيل، والتكرار والتراجع عند خطأ قاعدة البيانات وتعارض المصادر، وحفظ الحسابات والمراجعات، والبحث والفلاتر والصفحات والخريطة، وتسجيل الدخول والخروج والكوكيز وCSRF والأدوار. تشمل اختبارات المتصفح عروض الهاتف واللوحي وسطح المكتب وقواعد axe لـWCAG 2.2 AA؛ لا تعادل المراجعة الآلية ضمان الوصول الشامل لكل مستخدم.

## 12. الملفات المهمة

- `data/localities/starter-2026-11-02.json`، و`evidence/`، و`manual-review.json`، و`reports/`.
- `src/main/java/com/group11/qaryati/locality/`؛ وتعديلات خدمات وDTOs الدليل والملف والخريطة والإحصاءات والمراجعة.
- ترحيل V9 الجديد؛ وصفحات وJavaScript وCSS الواجهة الحالية.
- `scripts/import-localities.ps1`، و`scripts/research-localities.py`، و`scripts/prepare-locality-batch.py`، و`scripts/locality-browser-checks.mjs`، وتحديث مشغلات التنفيذ والاختبار.
- `LocalityImportTests.java` و`LocalityParsingTests.java` وتحديث عقود الاختبارات القائمة للحقول والصفوف الجديدة.
- توثيق المصادر والنموذج والدليل والتقرير وتدقيق V8، وتحديث README وAPI.
- Leaflet.markercluster 1.5.3 محليًا مع رخصة MIT؛ لا يتطلب تحميل مكتبة جديدة من CDN أثناء استخدام الموقع.

## 13. الحدود والمسائل المتبقية

الولجة تحتاج فصل هويتها المعاصرة والتاريخية. أنواع سبسطية وبيتين وبورين تبقى null. مواقع نابلس وبيتين وعابود وبورين متعددة في المصدر؛ وموقع لفتا يختلف بين المصدرين، فحُجبت الإحداثيات الخمسة. خلاف اليوم الخاص بلفتا غير محسوم؛ لا يتضمن الحدث يومًا محددًا. حقوق إعادة استخدام مجموعات PCBS/POM والنصوص المحمية لم تُفترض. تبقى بعض ادعاءات V8 بحاجة إلى أصول أقوى، ولم يُجر استيراد شامل أو تحديث سكاني إلى الحاضر.

## 14. الإجراء الآمن التالي

راجع أولًا الملف والمصادر والمعاينة الفعلية:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1 -Report target/locality-import-preview.json
Get-Content -LiteralPath .\target\locality-import-preview.json -Encoding UTF8
```

وفقط بعد المراجعة والموافقة، أمر تطبيق هذه الدفعة بالتحديد:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1 -Apply -Migrate -ApproveSha256 a1b84e094ca1631c326882465a32b50d1f342956e74cc61e0eb30d8912cfde61 -Report target/locality-import-applied.json
```

هذا الأمر لم يُنفذ على التطوير. `-Migrate` يسمح بترحيل V9 فقط؛ الترحيل ومعاملة البيانات منفصلان. بعد تطبيق معتمد، أوقف نسخة التطبيق القديمة من واجهة تشغيلها المعتادة ثم أعد تشغيلها لتحميل backend الجديد:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1 -DisableBootstrap
```

لا يوقف أي من مشغلات الاختبار التطبيق الموجود أصلًا على 8081، ولا يُنشئ المستورد حسابات أو يغيّر جلساتها.

## 15. الحالة النهائية

```text
IMPLEMENTATION COMPLETE: YES
VERIFIED DATASET READY: YES
IMPORTER WORKING: YES
ISOLATED DATABASE TEST PASSING: YES
ALL JAVA TESTS PASSING: YES
BROWSER CHECKS PASSING: YES
READY FOR REVIEW: YES

LOCAL POSTGRESQL CONNECTION: PASS
DATA MODEL READY: YES
IMPORT PIPELINE READY: YES
ISOLATED IMPORT SUCCESSFUL: YES
CITY AND TOWN SUPPORT: YES
HISTORICAL LOCALITIES SUPPORTED: YES
MAP INTEGRATION: YES
SOURCE ATTRIBUTION: YES
ALL TESTS PASSING: YES
LOCAL DEVELOPMENT DATABASE MODIFIED: NO
```

## 16. قائمة مسارات Git عند التسليم

تتضمن القائمة الملف السابق `.vscode/launch.json` كما وُجد، دون تعديله. لا تشمل مخرجات `target/` المهملة في Git.

```text
.vscode/launch.json
README.md
data/localities/README.md
data/localities/evidence/wikidata-2026-11-02.json
data/localities/manual-review.json
data/localities/reports/development-preview-2026-11-02.json
data/localities/reports/isolated-applied-2026-11-03.json
data/localities/reports/isolated-repeat-2026-11-03.json
data/localities/starter-2026-11-02.json
docs/API.md
docs/DATA_IMPORT_GUIDE.md
docs/DATA_IMPORT_REPORT.md
docs/DATA_SOURCES.md
docs/LOCALITY_DATA_MODEL.md
docs/V8_DATA_AUDIT.md
pom.xml
scripts/browser-smoke.mjs
scripts/import-localities.ps1
scripts/locality-browser-checks.mjs
scripts/milestone-browser-checks.mjs
scripts/prepare-locality-batch.py
scripts/research-localities.py
scripts/run-local.ps1
scripts/test-local.ps1
src/main/java/com/group11/qaryati/locality/ImportDataset.java
src/main/java/com/group11/qaryati/locality/ImportReport.java
src/main/java/com/group11/qaryati/locality/LocalityImportCli.java
src/main/java/com/group11/qaryati/locality/LocalityImporter.java
src/main/java/com/group11/qaryati/locality/LocalityMetadata.java
src/main/java/com/group11/qaryati/review/EditDtos.java
src/main/java/com/group11/qaryati/review/EditRequestService.java
src/main/java/com/group11/qaryati/statistics/StatisticsOverview.java
src/main/java/com/group11/qaryati/statistics/StatisticsService.java
src/main/java/com/group11/qaryati/village/Village.java
src/main/java/com/group11/qaryati/village/VillageController.java
src/main/java/com/group11/qaryati/village/VillageRepository.java
src/main/java/com/group11/qaryati/village/VillageResponse.java
src/main/java/com/group11/qaryati/village/VillageService.java
src/main/java/com/group11/qaryati/village/details/PopulationRecord.java
src/main/java/com/group11/qaryati/village/details/VillageProfileResponse.java
src/main/java/com/group11/qaryati/village/details/VillageProfileService.java
src/main/java/com/group11/qaryati/village/map/VillageMapController.java
src/main/java/com/group11/qaryati/village/map/VillageMapDtos.java
src/main/java/com/group11/qaryati/village/map/VillageMapService.java
src/main/resources/db/migration/V9__locality_classification_and_imports.sql
src/main/resources/static/compare.html
src/main/resources/static/css/map.css
src/main/resources/static/css/site.css
src/main/resources/static/favorites.html
src/main/resources/static/index.html
src/main/resources/static/js/compare.js
src/main/resources/static/js/favorites.js
src/main/resources/static/js/home.js
src/main/resources/static/js/map.js
src/main/resources/static/js/review.js
src/main/resources/static/js/site.js
src/main/resources/static/js/statistics.js
src/main/resources/static/js/vendor/leaflet.markercluster/MIT-LICENCE.txt
src/main/resources/static/js/vendor/leaflet.markercluster/MarkerCluster.css
src/main/resources/static/js/vendor/leaflet.markercluster/README.md
src/main/resources/static/js/vendor/leaflet.markercluster/leaflet.markercluster.js
src/main/resources/static/js/vendor/leaflet.markercluster/leaflet.markercluster.js.map
src/main/resources/static/js/village.js
src/main/resources/static/js/villages.js
src/main/resources/static/map.html
src/main/resources/static/review.html
src/main/resources/static/statistics.html
src/main/resources/static/village.html
src/main/resources/static/villages.html
src/test/java/com/group11/qaryati/LocalityImportTests.java
src/test/java/com/group11/qaryati/QaryatiApplicationTests.java
src/test/java/com/group11/qaryati/StatisticsContractTests.java
src/test/java/com/group11/qaryati/VillageMapApiTests.java
src/test/java/com/group11/qaryati/locality/LocalityParsingTests.java
```
