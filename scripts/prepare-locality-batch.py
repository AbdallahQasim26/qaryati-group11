"""Build the curated, reviewable batch from already-downloaded CC0 snapshots.
No database access. Run research-localities.py first. Never silently refresh a release.
"""
import collections
import json
import pathlib
import re
import unicodedata

ROOT = pathlib.Path('target/locality-research')
DEST = pathlib.Path('data/localities')
DAY = '2026-11-02'
ENTITIES = json.loads((ROOT / 'wikidata.json').read_text(encoding='utf8'))['entities']
RELATED = json.loads((ROOT / 'related.json').read_text(encoding='utf8'))['entities']
SEEDS = {'Q2918480', 'Q2915285', 'Q246369', 'Q286871', 'Q5252508'}
HISTORICAL = {
    'Q2599091': ('Jerusalem', '17085/lifta', 1948,
        'تهجير سكان لفتا', 'توثق بالكوست تهجير سكان لفتا خلال أحداث 1947–1948، وتصف بقاء مبانٍ من القرية.'),
    'Q2915678': ('Acre', None, None, None, None),
}

def claims(entity, prop):
    return [c for c in entity.get('claims', {}).get(prop, [])
            if c.get('rank') != 'deprecated' and 'datavalue' in c.get('mainsnak', {})]

def values(entity, prop):
    return [c['mainsnak']['datavalue']['value'] for c in claims(entity, prop)]

def label(entity, lang):
    return entity.get('labels', {}).get(lang, {}).get('value')

def simple(text):
    return ''.join(c for c in unicodedata.normalize('NFC', text) if not unicodedata.combining(c))

if __name__ == '__main__':
    sources, rows, review, evidence = [], [], [], []
    for q, entity in ENTITIES.items():
        if not q.startswith('Q') or not label(entity, 'ar'):
            continue
        if q == 'Q2293751':
            review.append(dict(entity=q, name=label(entity, 'ar'), reason='Modern and historical/depopulated classifications share one entity; separate locations require manual research.'))
            continue
        regions = [label(RELATED.get(v['id'], {}), 'en') for v in values(entity, 'P131')]
        governorates = [r.removesuffix(' Governorate') for r in regions if r and r.endswith(' Governorate')]
        if q not in HISTORICAL and len(governorates) != 1:
            review.append(dict(entity=q, reason='No unique modern governorate'))
            continue
        type_labels = {label(RELATED.get(v['id'], {}), 'en') for v in values(entity, 'P31')}
        types = set()
        for t, result in [('city','CITY'), ('big city','CITY'), ('town','TOWN'), ('village','VILLAGE'), ('hamlet','HAMLET')]:
            if t in type_labels:
                types.add(result)
        locality_type = next(iter(types)) if len(types) == 1 else None
        if locality_type is None:
            review.append(dict(entity=q, fact='localityType', reason='Only a generic settlement classification is available; type is null pending a more specific source.'))
        if len(types) > 1:
            review.append(dict(entity=q, reason='Conflicting locality types'))
            continue
        url = f'https://www.wikidata.org/w/index.php?title={q}&oldid={entity["lastrevid"]}'
        sources.append(dict(key=q, title=f'Wikidata {q}, revision {entity["lastrevid"]}',
                            publisher='Wikidata contributors', url=url, retrievedOn=DAY, license='CC0-1.0'))
        aliases = []
        for lang in ['ar', 'en']:
            canonical = simple(label(entity, lang) or '')
            for alias in entity.get('aliases', {}).get(lang, [])[:6]:
                name = simple(alias['value'])
                if name != canonical and len(name) <= 180 and (name, lang) not in [(a['name'], a['language']) for a in aliases]:
                    aliases.append(dict(name=name, language=lang, source=q))
        historical = q in HISTORICAL
        row = dict(key=q, nameAr=simple(label(entity, 'ar')), nameEn=label(entity, 'en'),
                   governorate=None if historical else {'Quds':'Jerusalem', 'Ramallah and al-Bireh':'Ramallah and Al-Bireh'}.get(governorates[0], governorates[0]),
                   historicalDistrict=HISTORICAL[q][0] if historical else None,
                   localityType=locality_type, historicalStatus='DEPOPULATED' if historical else 'CURRENT',
                   verifiedOn=DAY, identitySource=q, classificationSource=q,
                   externalIds=[dict(provider='WIKIDATA', value=q, source=q)], aliases=aliases,
                   coordinates=None, population=[], history=[])
        coordinates = values(entity, 'P625')
        if q not in SEEDS and len(coordinates) == 1:
            c = coordinates[0]
            assert c['globe'].endswith('/Q2') and 29 <= c['latitude'] <= 34 and 34 <= c['longitude'] <= 36
            row['coordinates'] = dict(latitude=round(c['latitude'],6), longitude=round(c['longitude'],6),
                source=q, verified=True, kind='HISTORICAL' if historical else 'CURRENT',
                note='Single non-deprecated Earth P625 statement checked against the locality identity and region; rounded to six decimals. Source verification, not a field survey. Precision retained in bundled evidence.')
        elif q not in SEEDS and len(coordinates)>1:
            review.append(dict(entity=q, fact='coordinates', reason='Multiple non-deprecated P625 statements; coordinates withheld, identity retained.'))
        if q == 'Q2599091':
            _, path, year, title, description = HISTORICAL[q]
            row['classificationSource']='palquest-lifta'  # Also supports the Jerusalem historical district.
            # The POM locality JSON consulted on DAY maps a different point (~0.3 km).
            # Preserve the historical identity, but do not silently choose either point.
            row['coordinates']=None
            review.append(dict(entity=q,fact='coordinates',reason='The consulted Palestine Open Maps point differs from Wikidata by about 0.3 km. Historical point withheld pending positional review; POM compiled-data reuse rights also unresolved.'))
            sources.append(dict(key='palquest-lifta', title='PalQuest: Lifta — Occupation and Depopulation',
                publisher='Institute for Palestine Studies', url='https://www.palquest.org/en/place/'+path,
                retrievedOn=DAY, license='Citation only; original factual summary; no source prose reproduced'))
            row['history'] = [dict(year=year, title=title, description=description, source='palquest-lifta')]
        # One CC0 population statement, independently checked in official PCBS Table 29, p.120.
        # Other records are omitted: census values must not be inferred from generic population claims.
        if q == 'Q246369':
            matches = [c for c in claims(entity,'P1082') if c['mainsnak']['datavalue']['value']['amount']=='+13477'
                       and any(v.get('datavalue',{}).get('value',{}).get('time','').startswith('+2017') for v in c.get('qualifiers',{}).get('P585',[]))]
            assert len(matches)==1 and matches[0].get('references')
            row['population']=[dict(count=13477,year=2017,type='CENSUS',source=q,
                notes='تعداد 2017، وليس عدد السكان الحالي. بيان ويكي بيانات المرتبط بنتائج PCBS الأولية؛ طوبق مع ملخص النتائج النهائية PCBS، جدول 29، ص120: https://www.pcbs.gov.ps/Downloads/book2383.pdf')]
        rows.append(row)
        evidence.append(dict(id=q, lastrevid=entity['lastrevid'], retrievedOn=DAY, labels=entity['labels'],
            aliases=entity.get('aliases',{}), claims={p:entity.get('claims',{}).get(p,[]) for p in ['P31','P131','P625','P1082']}))
    DEST.mkdir(parents=True,exist_ok=True)
    review.append(dict(entity='Q2599091',fact='historical event day',
        reason='PalQura Lifta header/passage gives 1948-12-28; consulted PalQuest account dates the cafe attack 1947-12-28 and depopulation by early 1948. No day-level date imported; 1948 depopulation summary only.'))
    (DEST/'evidence').mkdir(exist_ok=True)
    def write(path, value):
        path.write_text(json.dumps(value,ensure_ascii=False,indent=2)+'\n',encoding='utf8')
    write(DEST/'starter-2026-11-02.json',dict(schemaVersion=1,title='Qaryati curated starter, 2026-11-02; partial coverage',sources=sources,localities=rows))
    write(DEST/'manual-review.json',review)
    write(DEST/'evidence/wikidata-2026-11-02.json',dict(license='CC0-1.0',entities=evidence,
        classificationLabels={q:e.get('labels',{}) for q,e in RELATED.items()}))
    print('Prepared',len(rows),'records;',dict(collections.Counter(r['localityType'] or 'UNKNOWN' for r in rows)),
          dict(collections.Counter(r['historicalStatus'] for r in rows)),'coordinates',sum(r['coordinates'] is not None for r in rows),
          'population',sum(len(r['population']) for r in rows),'review items',len(review))
