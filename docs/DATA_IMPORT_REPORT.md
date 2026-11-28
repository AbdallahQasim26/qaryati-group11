# تقارير دمج بيانات التجمعات الفلسطينية

## الدفعة الأولية لمراجعة المسؤول

اعتمد **عبدالله قاسم، مسؤول المشروع ومراجع البيانات المخوّل،** الدفعة في **2026-11-28**. شمل قراره الصريح الهويات الـ111 وتصحيح تصنيف لفتا والنقاط الـ52 المرفقة، بعد تحديد بصمة حزمة المراجعة. بقيت الحالات غير المحسومة خارج الإصدار. بصمة ملف الإصدار المعتمد `5d5467f2d486319914ea0092d1385041c5f050d6d0996b0af1198cd6042b5c72`. [الدفعة المعتمدة](../data/localities/initial-seed-approved.json)

أعيد أخذ نسخة PostgreSQL احتياطية خاصة، وتحقّق فهرسها عبر `pg_restore --list`. طبّق تشغيل Spring Boot ترحيل V21 على `localhost:5432/qaryati_test_db` مع تعطيل تهيئة حساب المسؤول. نفّذ المستورد المعاينة النهائية دون كتابة، ثم أضاف 111 هوية وحدّث سجل لفتا بالمعرّف 37. تخطّت إعادة التطبيق جميع الصفوف الـ112 دون إضافات أو تعديلات. تطابقت بصمات الصفوف وأعدادها في 16 جدولًا محميًا، بما فيها الحسابات وتجزئات كلمات المرور والجلسات والمساهمات والمراجعات. المفضلة مخزّنة في المتصفح، وجرى فحصها في سياق متصفح مستقل.

أُعيد تشغيل الموقع على `http://localhost:8081/`. ظهر العدد **149** في الإحصاءات والدليل وواجهة الخريطة، مقابل **38** قبل الاستيراد. راقب الفحص الكاش مفعّلًا بعد تسخين الاستعلامات وظهرت النتائج الجديدة بعد نحو **1.9 ثانية** من عودة أداة الاستيراد. ثبّت الفحص الحي عمل البحث بالعربية والإنجليزية ومرشحات المنطقة والمحافظة والقضاء التاريخي، وصفحات غزة وحيفا ولفتا، والمفضلة والمقارنة. عُرض 24 موقعًا مسندًا في غزة و32 في الضفة و29 في أراضي 1948. أظهرت طبقة الأسماء العربية 49 تسمية عربية في مساحة العرض المختبرة.

| المنطقة | التجمعات | المواقع المسندة |
| --- | ---: | ---: |
| الضفة الغربية | 51 | 32 |
| قطاع غزة | 31 | 24 |
| أراضي 1948 | 67 | 29 |
| الإجمالي | **149** | **85** |

يتوزع النوع في الدفعة الأولى إلى 42 مدينة و40 بلدة و43 قرية و15 مخيمًا ونوع آخر واحد و8 بلا نوع، ويبلغ عدد التجمعات المصنفة مهجّرة 33. بلغت بصمة لقطة V3 السابقة `0d3431bfec212aaffd21952d3c6bd9d4e2509bc02856fb705b17993e7c07036c`. تحلّ محلها لقطة إصدار المدن وحارس المبيّنة أدناه.

نجح استيراد ملف V3 المصدّر فعليًا في قاعدة معزولة بعد الترحيلات. في قاعدة معزولة ثانية تضم الدفعة القديمة، أوقفت المعاينة الاستيراد المباشر بسبب تصنيف لفتا دون سجل مزامنة مشترك. بعد تطبيق V1 المعتمدة، نجح V3 في القاعدة الثانية أيضًا. تخطّت إعادة استيراد V3 جميع صفوف النقل الـ1,906 دون تغيير في الحالتين.

تعرض [دفعة المراجعة](../data/localities/initial-seed-2026-11-28.review.json) 111 هوية جديدة وتصحيحًا لسجل لفتا القائم. تقدّم 31 هوية في غزة، و65 هوية إضافية في أراضي 1948، و15 في الضفة الغربية. تشمل الدفعة 52 نقطة مرشّحة. يشمل التوسّع في الضفة سبعة مخيمات، وتبقى بعض المواقع بلا إحداثيات عند غياب مطابقة مستقلة كافية.

تأكدت المعاينة الفعلية للقراءة فقط من أن قاعدة التطوير `qaryati_test_db` على loopback تضم 38 هوية، وأن V21 هو الترحيل الوحيد المعلّق. نتج عن المعاينة 111 إضافة محتملة، ومطابقة لفتا، وصفر أخطاء أو تعارضات. خُصص الاسم البديل للطيبة في المثلث بعد ظهور التباس مع الطيبة في رام الله على مخطط V20. حُفظت نسخة PostgreSQL احتياطية خارج المستودع، في مجلد خاص بحساب Windows، وتحقق `pg_restore --list` من ملفها. هذا الفحص يتحقق من فهرس النسخة؛ لم تُستعد بيانات التطوير الخاصة في الاختبارات.

بصمة حزمة المراجعة الحالية `6e92d8a9d40cdb454059d67c593545d4a9bb06d492d5c0538738d30c271c81a3`. ملف المراجعة يبقي تاريخ التحقق فارغًا والنقاط غير معتمدة. لا يصلح للتطبيق المباشر. تستخدم الإضافات من Wikidata البيانات المنظمة تحت CC0. استُخدمت جداول الإحصاء الفلسطيني والأونروا والمراجع البلدية وPalQuest وفهرس خرائط فلسطين المفتوحة للمطابقة والاستشهاد. روعي الفصل بين مدينة وبلدة ومخيم، وبين يافا نفسها والبلدية الموحّدة، وبين القضاء التاريخي والمنطقة الجغرافية الحديثة. بقيت المغراقة والبريج خارج هذه النسخة. بقيت قيسارية وعين حوض وعين كارم والمالحة خارج هذه الدفعة إلى أن تتضح حدود الهوية التاريخية مقابل الموقع أو التجمع الحديث.

رفع التطبيق التجريبي على PostgreSQL معزول العدد من 38 إلى **149 سجلًا**. وصل التوزيع إلى 51 للضفة الغربية، و31 لقطاع غزة، و67 لأراضي 1948. شملت النتيجة 33 سجلًا مهجّرًا و85 موقعًا مسندًا في بيانات الاختبار، ببقاء الفرق واضحًا بين محاكاة الاعتماد والقرار الفعلي على بيانات التطوير. تخطّى الاستيراد المتكرر جميع الصفوف الـ112. اكتشف Playwright خطأً في SQL عند الجمع بين الاسم والمنطقة في الخريطة. أُصلح تركيب الاستعلام وأُضيف اختبار له في `VillageMapApiTests`. راجع [دليل الموافقة والاستيراد والمشاركة](DATA_IMPORT_GUIDE.md#initial-locality-release).

نجحت الجولة السابقة للاستيراد في 334 اختبار Java و129 فحص Playwright و9 اختبارات Python. ظهرت 31 نتيجة لغزة في الدليل والخريطة الحية في اختبار المعاينة المعزول، قبل التحقق من التطبيق المحلي الفعلي.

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
## Major cities and Haris, 2026-11-28

The local PostgreSQL audit confirmed Flyway V21, 149 localities and 85 verified locations. The audit covered 40 priority city names and Haris. Thirty-four identities were already searchable in Arabic and English with accessible profiles. Fifteen existing priority cities lacked a verified point. The public map returned 149 results with a limit of 1,000 and no truncation. Map pins are generated from the returned verified coordinates; its list can still include a locality without a pin.

The authorized reviewer, Abdullah Qasim (project lead and data reviewer), approved all seven new identities and all 63 points on 2026-11-28. Review SHA-256: `e69d13dcfafd2fef2090091284169e29d0837f32e29d0f391dd3955d226feba2`. Released V1 SHA-256: `13615edab4f411ef50f0ff63ba288c6eaa829bf6d89e62e9aef79465bbcc6780`. The local candidate and release previews each identified seven creations, 56 existing localities eligible for a point addition, zero ambiguous matches and zero validation errors.

- New identities: Haris, East Jerusalem, Lod, Ramla, Beersheba, Safed, and Tiberias. East Jerusalem uses the eastern-sector scope. The existing Jaffa entry represents Jaffa itself, not the full Tel Aviv–Yafo municipality.
- Points for existing priority cities: Nablus, Rafah, Deir al-Balah, Haifa, Jaffa, Acre, Nazareth, Umm al-Fahm, Sakhnin, Shefa-Amr, Rahat, Taibe, Tira, Kafr Qasim, and Baqa al-Gharbiyye. Nablus and Rafah use separately named GeoNames points tested against the matching PCBS census geometry.
- Eight existing locality points remain withheld: I'billin, the town of Al-Maghazi, the town of An-Nuseirat, Jatt, Nuseirat Camp, Askar Camp, Wadi as-Salqa, and Yafa an-Naseriyye. The town/camp identities require exact scope; Jatt has homonyms and a material distance discrepancy; the remaining points need stronger matching evidence or fall outside the named census geometry. Jabalia retains its existing unclassified type.
- Haris uses source-backed geography, a 2017 census observation (4,137), the 2024 Land Research Center event, and a credited photograph. A present-day population figure, conflicting area figures, and unsourced services or ancient history remain absent. The PCBS geometry is loaded when available from its original service; a pin still works when the service is unavailable.

The approved V1 release applied in one transaction to `localhost:5432/qaryati_test_db` after a verified private PostgreSQL backup and an isolated apply/reapply rehearsal. The database moved to 156 localities (53 West Bank, 31 Gaza, 72 in the 1948 region), with 148 verified points and 33 depopulated localities. Numeric IDs and canonical names remained stable for all 149 previous localities. Row counts and fingerprints matched across the 16 protected tables. The live application delivered updated counts without a restart and returned the intended profile for all 41 audited names in Arabic and English. Haris appeared on desktop and mobile with the actual PCBS polygon, photograph and source links. The public map represented all 148 points in its pins and clusters.

The exact [V3 snapshot](../data/shared/public.json) has SHA-256 `e89d9d18c850393761f34c3b7b702953811bb25dd7fa802813fe5447e3e01f23`. The same bytes passed offline validation and isolated tests for a fresh schema, an existing recipient of the previous V3 release, and a starter schema upgraded with both approved V1 files. Reimport reported all 2,238 portable rows unchanged in each case. See the [team commands](DATA_IMPORT_GUIDE.md#current-approved-v3-snapshot-for-the-team).

Verification completed with 334 Java tests, 9 Python tests, and 130 Playwright checks passing. The local V1 repeat preview reported 63 skips and zero additions, updates, conflicts or validation errors. The live map showed 52 West Bank points, 27 Gaza points and 69 points in the 1948 region. The Arabic layer rendered Arabic labels and the live Haris boundary remained visible above the mobile details sheet.

## Sourced locality profiles and photograph releases, 2026-11-28

The baseline and release each contained 156 public localities: 53 West Bank, 31 Gaza Strip and 72 in the 1948 region. The research inventory checked all 156 profiles and all their Wikidata identifiers. Published batches updated all 156 existing localities. They added no identities and preserved the existing numeric IDs. Images were staged from attributable original file pages, checked for scope and reuse rights, and decoded before independent review. The API serves same-origin 960- and 330-pixel JPEG derivatives and retains the original URL, author, licence, caption, date when supported, and archival classification.

### Release and independent review

Abdullah Qasim, project lead and authorized data reviewer, approved the following exact V1 review packages on 2026-11-28 without exclusions. Every published batch passed a read-only preview and an isolated apply-and-repeat check. The local application used Flyway V22 on localhost `qaryati_test_db` and the protected fingerprint check matched across 16 tables, including accounts, sessions, favorites, contributions and review history.

| Package | Reviewed SHA-256 | Published change |
| --- | --- | --- |
| [PCBS census](../data/localities/profile-census-2026-11-28.review.json) | `794d2d05cfcae0139536004b86b065bec1044252565be2584bbc86468d83a0de` | 69 census observations from the official 2017 table 29 |
| [Photographs 1](../data/localities/profile-photos-2026-11-28.review.json) | `f35a28a3931018f3bfc9c2aa3eab54cfa8181d94beaa6daae3f3561b2efc7679` | 36 photographs for 34 localities |
| [History and facilities](../data/localities/profile-history-2026-11-28.review.json) | `99cb6042f3bdfc5dc10deecd8d1d23b3576e93535dfc54f31a9786a6fda68748` | 93 historical population observations, 37 events and 10 land use, landmark and facility records for 40 localities |
| [Photographs 2](../data/localities/profile-photos-second-2026-11-28.review.json) | `9bd6341a74f4705ff16f7ee855e7fb71fca4093423063c134b40358a0d71a5d8` | 36 photographs for 35 localities |
| [CBS and UNESCO](../data/localities/profile-cbs-2026-11-28.review.json) | `17237344f789a4af426b5c689be28faaae8fc297a428e8127026440075afb480` | 70 dated 2021–2022 estimates, two events and two landmarks for 35 localities |
| [Photographs 3 and GeoNames](../data/localities/profile-photos-third-2026-11-28.review.json) | `8d7a05c64c3e6a062166f1efce670a9a11e9bdc16fbf1f8fdd032473a185c0b9` | 24 photographs and two verified points for 25 localities |
| [UNRWA camp profiles](../data/localities/profile-camps-2026-11-28.review.json) | `79651374dd4b1cead2bf583e34b528e0b6d6392551dd293790120707e71c5e32` | 12 founding events, 19 facilities and one livestock livelihood fact for 12 camps |
| [Photographs 4](../data/localities/profile-photos-fourth-2026-11-28.review.json) | `03375ccb601ca85010b30ff613cdbe7ae01fdba10a423c77f6646af1b638c642` | Seven covers for Rafah, Tubas, Awarta, Dheisheh, Kafr Kanna, Kafr Bir'im and Suhmata |
| [PCBS census supplement](../data/localities/profile-census-supplement-2026-11-28.review.json) | `17dc8282f18567e6c25ba72876dc396b2de5a580a77b12d267cd8265d419e1f7` | Six locality-level 2017 census observations after reconciling spellings and PCBS codes |
| [Historical and PCBS supplement](../data/localities/profile-historical-supplement-2026-11-28.review.json) | `7c57b69698b30eb674bd95fcfed62d09d5d8e62c25f93a8dbad6d6970da99e9b` | Five observations for al-Qubayba (Ramla), Jaffa, Umm an Nasr and Beach Camp, plus the al-Qubayba school event and two sourced facts |
| [PCBS 2015 infrastructure](../data/localities/profile-infrastructure-2026-11-28.review.json) | `6b53d8eb09eb31b7cbc82e80f0dc55f9f917188512e07dc398aaa237e78af3d8` | 82 dated infrastructure facts, the Al-Bayuk 2017 census row, and the documented use of its name in the 2007 official register |

The camp approval reply mentioned 99 facilities. The reviewed and generated packages contain exactly 19 (seven education and 12 health), with no additional records or population observations. Counts describe the source dates. Registered refugees are a different measure from the resident population. CBS population records preserve the publisher’s precision and the precise municipality or locality scope. Jaffa and East Jerusalem cannot inherit figures for wider municipal areas.

### Completeness from the local public API

A row counts localities with at least one published entry. The additions column counts newly approved individual records. Sources were already present for all localities. The per-locality audits are reproducible with `node scripts/audit-locality-profiles.mjs target/profile-completeness.json --photos`.

| Category | Before | After | Approved additions | Without coverage |
| --- | ---: | ---: | ---: | ---: |
| Locality descriptions | 40 | 40 | 0 | 116 |
| Name origins | 0 | 0 | 0 | 156 |
| Historical timeline | 7 | 60 | 53 | 96 |
| Population | 6 | 151 | 244 | 5 |
| Heritage landmarks | 4 | 9 | 6 | 147 |
| Agricultural and livestock activities | 4 | 7 | 4 | 149 |
| General economy in a dedicated field | 0 | 0 | 0 | 156 |
| Public facilities | 0 | 84 | 106 | 72 |
| Verified geographic points | 148 | 150 | 2 | 6 |
| Authentic cover photographs | 2 | 101 | 99 new covers | 55 |
| Localities with a multi-photo gallery | 0 | 4 | 4 additional images | 152 |
| Localities with archival photographs | 0 | 11 | 12 photos | 145 |
| Localities with sources | 156 | 156 | 208 additional portable source records | 0 |

The 2015 infrastructure records describe the availability of water, electricity, wastewater and waste collection in the source year. They describe neither current operating conditions nor the quality of any individual service. Five localities still lack published population series: Jish, Tira, East Jerusalem, Mashhad and Askar.

The live PCBS check matched a named polygon to a verified point for 70 of 79 eligible localities. Coverage before this release was not measured for that provider. The import adds no fabricated polygons. Historical localities, scope mismatches, and provider failures retain the map fallback and attribution. The directory and map offer all 156 localities; verified pins number 52, 27 and 71 respectively in the three regions.

The 103 released photo records add to two pre-existing authentic assets. Edge decoded all 206 new full and thumbnail URLs at the running site with zero failures. Of the 55 localities without covers, the research checkpoint contained no identified file for seven and no candidate with a licence URL for 16. The remaining 32 had file leads that still need a conclusive subject, scope or rights check. One explicitly checked fourth-batch file used a licence variant outside the current importer allowlist. Another three downloaded candidates were held after manual review for locality, attribution or date ambiguity. The photo pipeline reports rejected records per run. A catalog-wide count of unique licence rejections across research reruns was not retained.

### Verification and team synchronization

PostgreSQL tests reported 336 passing, with zero failures, errors or skips. The full isolated Edge/Playwright run passed 133 checks, including the live tile, Arabic label and PCBS boundary checks. The Python pipeline suite passed eleven. Separate live checks covered the two new map points, all 12 camp profiles, the CBS estimates on Haifa, all seven supplemental covers in the profile, directory and map, and all six supplemental census charts. They also verified the 82 dated PCBS service records, al-Qubayba’s school and crops, and Haris’s population, school, olive groves and gallery. The live browser covered directory, favorites, comparison and 390/768/1440-pixel layouts. It loaded OpenStreetMap tiles, displayed the Haris PCBS boundary on mobile, and returned 60 rendered place-label results from its Arabic layer without a Hebrew label in that check. The isolated browser suite also exercises controlled provider failures.

The exact V3 export SHA-256 is `85ff54b3c372a37f9326ecee0d153d38609b67bbaa5d4dfcf40032511e76cc3f`. It passed offline validation and was applied against the prior V3 team release and a fresh V22 schema. Applying it again left all 3,558 portable rows unchanged in both. Use the [PowerShell team import commands](DATA_IMPORT_GUIDE.md#current-approved-v3-snapshot-for-the-team) with the matching static assets. The shared snapshot contains public records only.
