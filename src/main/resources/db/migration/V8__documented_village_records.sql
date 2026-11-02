-- Documented population, history, landmark and agriculture records for the five seed villages.
-- Every value was read from the cited Wikipedia revision on 2026-11-02. Each page attributes its
-- figures to the original census named in the notes, so check those before relying on a number.
-- Only related tables change: edit_requests.base_hash hashes the villages row, so pending proposals stay valid.
-- A record is skipped if its village no longer has its seed names and governorate.

CREATE TEMPORARY TABLE seed_village_sources (name_en TEXT PRIMARY KEY, name_ar TEXT NOT NULL, governorate TEXT NOT NULL, title TEXT NOT NULL, url TEXT NOT NULL) ON COMMIT DROP;
INSERT INTO seed_village_sources VALUES
    ('Sebastia', 'سبسطية', 'Nablus', 'Wikipedia: Sebastia, Nablus (revision 1374931220)', 'https://en.wikipedia.org/w/index.php?title=Sebastia,_Nablus&oldid=1374931220'),
    ('Battir', 'بتير', 'Bethlehem', 'Wikipedia: Battir (revision 1373993325)', 'https://en.wikipedia.org/w/index.php?title=Battir&oldid=1373993325'),
    ('Beit Furik', 'بيت فوريك', 'Nablus', 'Wikipedia: Beit Furik (revision 1374136932)', 'https://en.wikipedia.org/w/index.php?title=Beit_Furik&oldid=1374136932'),
    ('Burqin', 'برقين', 'Jenin', 'Wikipedia: Burqin, Palestine (revision 1374148465)', 'https://en.wikipedia.org/w/index.php?title=Burqin,_Palestine&oldid=1374148465'),
    ('Deir Istiya', 'دير استيا', 'Salfit', 'Wikipedia: Deir Istiya (revision 1383061134)', 'https://en.wikipedia.org/w/index.php?title=Deir_Istiya&oldid=1383061134');

-- A source is added only for a village that still matches, so a changed village gets no citation at all.
INSERT INTO sources (title, publisher, url)
SELECT s.title, 'Wikipedia contributors', s.url
FROM seed_village_sources s
JOIN villages v ON v.name_en = s.name_en AND v.name_ar = s.name_ar AND v.governorate = s.governorate;

CREATE TEMPORARY TABLE seed_villages ON COMMIT DROP AS
SELECT v.id AS village_id, s.name_en, c.id AS source_id
FROM seed_village_sources s
JOIN villages v ON v.name_en = s.name_en AND v.name_ar = s.name_ar AND v.governorate = s.governorate
JOIN sources c ON c.url = s.url;

INSERT INTO village_sources (village_id, source_id, reference_note)
SELECT village_id, source_id, 'تاريخ الاسترجاع: 2026-11-02. تنسب الصفحة أرقامها إلى التعدادات المذكورة في كل سجل.'
FROM seed_villages;

INSERT INTO village_population (village_id, population_count, reference_year, source_id, notes)
SELECT s.village_id, r.population_count, r.reference_year, s.source_id, r.notes
FROM seed_villages s
JOIN (VALUES
    ('Sebastia', 572, 1922, 'تعداد فلسطين 1922'),
    ('Sebastia', 1020, 1945, 'إحصاءات القرى 1945'),
    ('Sebastia', 1345, 1961, 'التعداد الأردني 1961'),
    ('Sebastia', 3205, 2017, 'التعداد الفلسطيني 2017، نتائج أولية'),
    ('Battir', 542, 1922, 'تعداد فلسطين 1922'),
    ('Battir', 1050, 1945, 'إحصاءات القرى 1945'),
    ('Battir', 1321, 1961, 'التعداد الأردني 1961'),
    ('Battir', 3967, 2007, 'التعداد الفلسطيني 2007'),
    ('Battir', 4696, 2017, 'التعداد الفلسطيني 2017، نتائج أولية'),
    ('Beit Furik', 744, 1922, 'تعداد فلسطين 1922'),
    ('Beit Furik', 1240, 1945, 'إحصاءات القرى 1945، ويشمل خربة كفر بيتا'),
    ('Beit Furik', 1997, 1961, 'التعداد الأردني 1961'),
    ('Beit Furik', 13477, 2017, 'التعداد الفلسطيني 2017، نتائج أولية'),
    ('Burqin', 883, 1922, 'تعداد فلسطين 1922'),
    ('Burqin', 1540, 1945, 'إحصاءات القرى 1945'),
    ('Burqin', 2055, 1961, 'التعداد الأردني 1961'),
    ('Burqin', 5685, 2007, 'التعداد الفلسطيني 2007'),
    ('Burqin', 7126, 2017, 'التعداد الفلسطيني 2017، نتائج أولية'),
    ('Deir Istiya', 674, 1922, 'تعداد فلسطين 1922'),
    ('Deir Istiya', 1190, 1945, 'إحصاءات القرى 1945'),
    ('Deir Istiya', 1641, 1961, 'التعداد الأردني 1961'),
    ('Deir Istiya', 2802, 1997, 'التعداد الفلسطيني 1997'),
    ('Deir Istiya', 3696, 2017, 'التعداد الفلسطيني 2017، نتائج أولية')
) AS r(name_en, population_count, reference_year, notes) ON r.name_en = s.name_en;

INSERT INTO village_history_events (village_id, event_year, title, description, source_id)
SELECT s.village_id, r.event_year, r.title, r.description, s.source_id
FROM seed_villages s
JOIN (VALUES
    ('Sebastia', CAST(NULL AS INTEGER), 'توسيع المدينة في العصر الروماني', 'في العصر الروماني المبكر وسّع هيرودس الكبير المدينة وحصّنها، وسمّاها سبسطية تكريمًا للإمبراطور أوغسطس.'),
    ('Sebastia', 1517, 'ضمها إلى الدولة العثمانية', 'ضُمّت سبسطية إلى الدولة العثمانية مع سائر فلسطين.'),
    ('Sebastia', 1596, 'ذكرها في السجلات الضريبية العثمانية', 'ظهرت في السجلات الضريبية ضمن ناحية جبل سامي في سنجق نابلس، وفيها 20 أسرة و3 عزّاب.'),
    ('Sebastia', 2026, 'إدراجها في قائمة التراث العالمي', 'أدرجتها اليونسكو موقعًا للتراث العالمي، وصنّفتها فورًا ضمن قائمة التراث المعرض للخطر.'),
    ('Battir', 1596, 'ذكرها في السجلات الضريبية العثمانية', 'ظهرت في السجلات الضريبية ضمن ناحية القدس، وفيها 24 أسرة وعازبان.'),
    ('Battir', 2014, 'إدراجها في قائمة التراث العالمي', 'أدرجت اليونسكو موقع «فلسطين: أرض الزيتون والكروم، المشهد الثقافي لجنوب القدس، بتير» في قائمة التراث العالمي، وفي قائمة التراث المعرض للخطر منذ العام نفسه.'),
    ('Beit Furik', 1517, 'ضمها إلى الدولة العثمانية', 'ضُمّت القرية إلى الدولة العثمانية مع سائر فلسطين.'),
    ('Beit Furik', 1596, 'ذكرها في السجلات الضريبية العثمانية', 'ظهرت باسم «بيت فوريك» ضمن ناحية جبل قبال في سنجق نابلس، وفيها 68 أسرة.'),
    ('Burqin', 1517, 'ضمها إلى الدولة العثمانية', 'ضُمّت القرية إلى الدولة العثمانية مع سائر فلسطين.'),
    ('Burqin', 1596, 'ذكرها في السجلات الضريبية العثمانية', 'ظهرت باسم «بروقين» ضمن ناحية جبل سامي في لواء نابلس، وفيها 23 أسرة و4 عزّاب.'),
    ('Burqin', 1863, 'زيارة فيكتور غيران', 'قدّر الرحالة الفرنسي فيكتور غيران عدد سكانها بنحو ألف نسمة، ولاحظ فيها نحو 30 صهريجًا محفورًا.'),
    ('Deir Istiya', 1394, 'وقف على الحرم الإبراهيمي', 'أمر السلطان المملوكي برقوق بأن تقدم القرية العدس وزيت الزيتون والطحين وقفًا على الحرم الإبراهيمي في الخليل.'),
    ('Deir Istiya', 1596, 'ذكرها في السجلات الضريبية العثمانية', 'ظهرت باسم «دير إستيا» ضمن ناحية جبل قبال في سنجق نابلس، وفيها 133 أسرة و12 عازبًا.')
) AS r(name_en, event_year, title, description) ON r.name_en = s.name_en;

INSERT INTO village_landmarks (village_id, name, category, description, source_id)
SELECT s.village_id, r.name, r.category, r.description, s.source_id
FROM seed_villages s
JOIN (VALUES
    ('Sebastia', 'مسجد النبي يحيى', 'ديني', 'مسجد القرية الرئيسي قرب الساحة العامة، ويقوم داخل بقايا كاتدرائية صليبية.'),
    ('Battir', 'المدرجات الزراعية ونظام الري', 'تراث زراعي', 'مدرجات من صنع الإنسان تُروى بتحويل الماء يدويًا عبر بوابات. وتعود الشبكة إلى العصر الروماني وما زالت مستخدمة، وتغذيها سبعة ينابيع.'),
    ('Battir', 'نبع عين البلد', 'طبيعي', 'نبع القرية، وهو محاط ببيت للنبع.'),
    ('Burqin', 'كنيسة القديس جاورجيوس', 'ديني', 'كنيسة للروم الأرثوذكس من العصر البيزنطي، وتُعرف أيضًا بكنيسة البرص العشرة.'),
    ('Deir Istiya', 'مسجد دير استيا', 'ديني', 'يقع وسط القرية، ويتكون من ثلاثة أروقة في كل منها ثلاث بلاطات.')
) AS r(name_en, name, category, description) ON r.name_en = s.name_en;

INSERT INTO village_agriculture (village_id, item_name, description, source_id)
SELECT s.village_id, r.item_name, r.description, s.source_id
FROM seed_villages s
JOIN (VALUES
    ('Battir', 'الزراعة في المدرجات', 'تحيط المدرجات الزراعية بنواة القرية التاريخية.'),
    ('Beit Furik', 'الزيتون', 'وصف فيكتور غيران القرية عام 1870 بأن حزامًا من الزيتون يحيط بها.'),
    ('Burqin', 'الزيتون', 'ذكر مسح غرب فلسطين عام 1882 وجود الزيتون قرب القرية.'),
    ('Deir Istiya', 'الزيتون', 'وصفها مسح غرب فلسطين عام 1882 بأنها محاطة ببساتين الزيتون، والزراعة عماد اقتصاد القرية.')
) AS r(name_en, item_name, description) ON r.name_en = s.name_en;
