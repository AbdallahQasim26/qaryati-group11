"""Read-only research for the locality importer and the independent contribution queue."""
import argparse
import collections
import datetime
import hashlib
import json
import math
import pathlib
import re
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request

PCBS = 'https://services8.arcgis.com/x3OYmfTujNHGdoex/ArcGIS/rest/services/Dissmenation_layer/FeatureServer/0'
POM = 'https://raw.githubusercontent.com/PalOpenMaps/pom-data/'
POM_COMMIT = '55fe58c45d53f7bce6045659e19286d30c544288'
GAZA = {'2455': 'North Gaza', '2460': 'Gaza', '2465': 'Deir al-Balah',
        '2470': 'Khan Yunis', '2475': 'Rafah'}
HELD_STATUSES = {'Depopulated', 'Depopulated & appropriated', 'Depopulated & built over'}
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAX_RESPONSE = 8 * 1024 * 1024
NEARBY_KM = 0.25
WIKI_CATEGORIES = {
    'WIKIPEDIA_AR': ('ar', ('تصنيف:قرى قطاع غزة',)),
    'WIKIPEDIA_EN': ('en', ('Category:Cities in the Gaza Strip', 'Category:Villages in the Gaza Strip',
                          'Category:Palestinian refugee camps in the Gaza Strip')),
}


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


OPENER = urllib.request.build_opener(NoRedirect())


def fetch(url):
    for attempt in range(3):
        try:
            request = urllib.request.Request(url, headers={
                'Accept': 'application/json',
                'User-Agent': 'Qaryati-locality-research/1.0 (https://github.com/AbdallahQasim26/qaryati-group11)',
            })
            with OPENER.open(request, timeout=20) as response:
                body = response.read(MAX_RESPONSE + 1)
            if len(body) > MAX_RESPONSE:
                raise ValueError('Provider response exceeded size limit')
            return json.loads(body)
        except urllib.error.HTTPError as error:
            if error.code not in {429, 502, 503, 504} or attempt == 2:
                raise
            retry = error.headers.get('Retry-After')
            if retry and (not retry.isdecimal() or int(retry) > 15):
                raise
            time.sleep(int(retry) if retry else 2 ** attempt)
        except (TimeoutError, urllib.error.URLError):
            if attempt == 2:
                raise
            time.sleep(2 ** attempt)


def arcgis(**query):
    response = fetch(PCBS + '/query?' + urllib.parse.urlencode({'f': 'json', **query}))
    if 'error' in response:
        raise ValueError(f"PCBS query returned code {response['error'].get('code')}")
    return response


def pcbs_rows(batch):
    count = arcgis(where='1=1', returnCountOnly='true')['count']
    if not isinstance(count, int) or not 0 < count <= 10000:
        raise ValueError('Unexpected PCBS record count')
    rows = []
    while len(rows) < count:
        page = arcgis(where='1=1', orderByFields='OBJECTID ASC', resultOffset=len(rows),
                      resultRecordCount=batch, outFields='OBJECTID,REGIONCODE,GOVCODE,LOCCODE,NAMEAR,NAMEEN',
                      returnGeometry='false')['features']
        if not page or len(page) > batch:
            raise ValueError('PCBS returned an incomplete page')
        rows.extend(item['attributes'] for item in page)
        if len(rows) < count:
            time.sleep(0.25)
    ids = [item['OBJECTID'] for item in rows]
    if len(rows) != count or any(a >= b for a, b in zip(ids, ids[1:])):
        raise ValueError('PCBS inventory changed during retrieval; retry before staging')
    return rows


def normalize(value):
    value = unicodedata.normalize('NFKC', value or '').lower().translate(
        str.maketrans('أإآٱىة', 'اااايه'))
    return re.sub(r'[^\w]|_', '', re.sub('[ـًٌٍَُِّْٰ\u200b-\u200f]', '', value))


def names(*values):
    return {key for value in values if (key := normalize(value))}


def wikipedia_categories(language, categories, batch):
    rows = {}
    for category in categories:
        continuation = {}
        seen = set()
        for _ in range(50):
            query = dict(action='query', list='categorymembers', cmtitle=category,
                         cmtype='page', cmlimit=min(batch, 100), format='json', **continuation)
            response = fetch(f'https://{language}.wikipedia.org/w/api.php?' + urllib.parse.urlencode(query))
            for member in response['query']['categorymembers']:
                rows[member['pageid']] = member
            continuation = response.get('continue', {})
            if not continuation:
                break
            token = continuation.get('cmcontinue')
            if not isinstance(token, str) or token in seen or set(continuation) != {'continue', 'cmcontinue'}:
                raise ValueError('Invalid or repeated Wikipedia continuation')
            seen.add(token)
            time.sleep(0.25)
        else:
            raise ValueError('Wikipedia continuation exceeded the page limit')
    return list(rows.values())


def provider_point(item):
    geometry = item.get('geometry') or {}
    pair = geometry.get('coordinates')
    if geometry.get('type') != 'Point' or not isinstance(pair, list) or len(pair) != 2:
        return None
    lon, lat = pair
    if all(type(n) in (float, int) and math.isfinite(n) for n in pair) and -180 <= lon <= 180 and -90 <= lat <= 90:
        return {'longitude': lon, 'latitude': lat}
    return None


def nearby(point, other):
    latitude, longitude = map(math.radians, (point['latitude'], point['longitude']))
    other_latitude, other_longitude = map(math.radians, (other['latitude'], other['longitude']))
    haversine = math.sin((latitude - other_latitude) / 2) ** 2 + (
        math.cos(latitude) * math.cos(other_latitude) * math.sin((longitude - other_longitude) / 2) ** 2)
    distance = 12742 * math.asin(math.sqrt(min(1, haversine)))
    return distance <= NEARBY_KM


def historical_details(candidates, limit, failures):
    selected = sorted((row for row in candidates if row.get('historicalCandidate')),
                      key=lambda row: (row['key'] != 'POM:iqrit', row['key']))
    details = {}
    for row in selected[:limit]:
        slug = row['key'].split(':', 1)[1]
        try:
            place = fetch(POM + POM_COMMIT + '/data/places/' + slug + '.json')
            prop = place['properties']
            if prop.get('slug') != slug:
                raise ValueError('Historical detail identity differs from index')
            details[row['key']] = {
                'district1945': prop.get('district_1945'), 'group1945': prop.get('grp_1945'),
                'populations': {year: prop.get('pop_' + year) for year in ('1922', '1931', '1945')
                                if type(prop.get('pop_' + year)) is int and prop['pop_' + year] >= 0},
                'source': POM + POM_COMMIT + '/data/places/' + slug + '.json',
            }
        except (OSError, ValueError, KeyError, TypeError) as error:
            failures[row['key']] = f'{type(error).__name__}: {error}'
        time.sleep(0.25)
    return details


def classify_candidates(pcbs, pom, baseline):
    index = collections.defaultdict(set)
    external_ids = collections.defaultdict(set)
    baseline_points = {}
    for row in baseline:
        for name in names(row.get('nameAr'), row.get('nameEn'),
                          *(alias['name'] for alias in row.get('aliases') or [])):
            index[name].add(row['key'])
        for identifier in row.get('externalIds') or []:
            external_ids[identifier['provider'] + ':' + identifier['value']].add(row['key'])
        if coordinates := row.get('coordinates'):
            baseline_points[row['key']] = coordinates
    candidates = []
    counts = collections.Counter()
    duplicates = set()
    seen = set()

    def add(provider, key, arabic, english, **data):
        if (not key or not isinstance(arabic, str) or len(arabic.strip()) > 150
                or not re.search('[\u0600-\u06ff]', arabic)
                or (english is not None and (not isinstance(english, str) or len(english.strip()) > 150))):
            counts['invalid'] += 1
            return
        identity = provider + ':' + key
        if identity in seen:
            duplicates.add(identity)
            return
        seen.add(identity)
        keys = names(arabic, english)
        matches = sorted({baseline_key for name in keys for baseline_key in index[name]})
        exact = sorted(external_ids[identity])
        point = data.get('providerPoint')
        near = sorted(key for key, existing in baseline_points.items() if point and nearby(point, existing))
        candidates.append(dict(key=identity, nameAr=arabic.strip(), nameEn=(english or '').strip() or None,
                               state='POTENTIAL_MATCH' if matches or exact or near else 'PENDING_VERIFICATION',
                               baselineMatches=matches, baselineExternalIdMatches=exact, baselineNearby=near, **data))

    for row in pcbs:
        if not isinstance(row, dict):
            counts['invalid'] += 1
            continue
        region = {'1': 'WEST_BANK', '2': 'GAZA_STRIP'}.get(row.get('REGIONCODE'))
        if not region:
            counts['invalid'] += 1
            continue
        code = row.get('LOCCODE')
        if not isinstance(code, str) or not re.fullmatch(r'[0-9]{8}', code):
            counts['invalid'] += 1
            continue
        add('PCBS', code, row.get('NAMEAR'), row.get('NAMEEN'), region=region, governorateCode=row.get('GOVCODE'),
            governorate=GAZA.get(row.get('GOVCODE')), source=PCBS)

    for item in pom:
        prop = item.get('properties') if isinstance(item, dict) else None
        if not isinstance(prop, dict):
            counts['invalid'] += 1
            continue
        if prop.get('group') != 'Palestinian':
            continue
        slug = prop.get('slug', '')
        if not isinstance(slug, str) or not re.fullmatch(r'[a-z0-9-]{1,160}', slug):
            counts['invalid'] += 1
            continue
        # The catalogue spans multiple geographies. Its point is not a regional classification.
        add('POM', slug, prop.get('name_ar'), prop.get('name_en'), source='https://palopenmaps.org/en/places/' + slug,
            providerPoint=provider_point(item),
            providerStatus=prop.get('status'), providerType=prop.get('type'),
            historicalCandidate=prop.get('status') in HELD_STATUSES, region=None)

    for identity in duplicates:
        for candidate in candidates:
            if candidate['key'] == identity:
                candidate['state'] = 'IDENTIFIER_CONFLICT'
    counts['repeatedExternalIdentifiers'] = len(duplicates)
    same_name = collections.defaultdict(set)
    for candidate in candidates:
        for name in names(candidate['nameAr'], candidate['nameEn']):
            same_name[name].add(candidate['key'])
    for candidate in candidates:
        peers = set()
        for name in names(candidate['nameAr'], candidate['nameEn']):
            peers.update(same_name[name])
        peers.discard(candidate['key'])
        candidate['otherNameMatches'] = sorted(peers)
    counts['withOtherNameMatches'] = sum(bool(row['otherNameMatches']) for row in candidates)
    return candidates, counts


def potential_district_disagreements(candidates, baseline, details):
    baseline_by_key = {item['key']: item for item in baseline}
    disagreements = []
    for candidate in candidates:
        identifier = candidate['key']
        evidence = details.get(identifier)
        if not evidence or not evidence['district1945']:
            continue
        for match in candidate['baselineMatches']:
            documented = baseline_by_key[match].get('historicalDistrict')
            if documented and normalize(documented) != normalize(evidence['district1945']):
                disagreements.append({'candidate': identifier, 'baseline': match,
                                      'providerDistrict1945': evidence['district1945'], 'baselineDistrict': documented})
    return disagreements


def write_json(file, data):
    file.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')


def gaza_contribution(envelope, key, evidence_note):
    candidate = next((row for row in envelope['candidates'] if row['key'] == key), None)
    if (candidate is None or candidate['state'] != 'PENDING_VERIFICATION'
            or candidate['otherNameMatches'] or candidate['region'] != 'GAZA_STRIP'
            or not re.fullmatch(r'PCBS:[0-9]{8}', key)
            or GAZA.get(candidate['governorateCode']) != candidate['governorate']):
        raise ValueError('This candidate requires manual identity reconciliation; no new-locality draft was generated')
    note = f"PCBS Localities_LIST2017, LOCCODE {key[5:]}, retrieved {envelope['retrievedOn']}. {evidence_note.strip()}"
    if not evidence_note.strip() or len(note) > 4000:
        raise ValueError('A claim-specific evidence note is required (4000 characters including the source reference)')
    return {
        'changeType': 'CREATE',
        'draft': {'nameAr': candidate['nameAr'], 'nameEn': candidate['nameEn'],
                  'governorate': candidate['governorate']},
        'evidence': {'title': 'PCBS Localities_LIST2017', 'publisher': 'Palestinian Central Bureau of Statistics',
                     'url': PCBS, 'note': note},
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--batch-size', type=int, default=200)
    parser.add_argument('--historical-details', type=int, default=0, help='Bounded samples from the pinned POM inventory')
    parser.add_argument('--baseline', type=pathlib.Path, default=ROOT / 'data/localities/starter-2026-11-02.json',
                        help='Reviewed locality batch v1 to compare against')
    parser.add_argument('--output', type=pathlib.Path, default=ROOT / 'target' / 'coverage-research')
    parser.add_argument('--draft', metavar='PCBS:LOCCODE', help='Write a Gaza contribution draft from an existing local snapshot')
    parser.add_argument('--evidence-note', help='Claim-specific note from the operator who checked the sources and live identity candidates')
    options = parser.parse_args()
    if not 1 <= options.batch_size <= 1000:
        parser.error('batch-size must be between 1 and 1000')
    if not 0 <= options.historical_details <= 50:
        parser.error('historical-details must be between 0 and 50')
    output = options.output
    output.mkdir(parents=True, exist_ok=True)
    if options.draft:
        if not options.evidence_note:
            parser.error('--draft requires --evidence-note')
        try:
            envelope = json.loads((output / 'candidates.json').read_text(encoding='utf-8'))
            draft = gaza_contribution(envelope, options.draft, options.evidence_note)
        except (OSError, ValueError, KeyError) as error:
            parser.error(str(error))
        draft_path = output / ('contribution-' + options.draft[5:] + '.json')
        write_json(draft_path, draft)
        print(draft_path)
        return 0
    baseline = json.loads(options.baseline.read_text(encoding='utf-8'))['localities']
    datasets = {}
    failures = {}
    retrieved = {}
    providers = {'PCBS': lambda: pcbs_rows(options.batch_size),
                 'POM': lambda: fetch(POM + POM_COMMIT + '/data/places.json')['features'],
                 'WIKIDATA': lambda: fetch('https://www.wikidata.org/wiki/Special:EntityData/Q2915678.json')['entities']}
    for provider, (language, categories) in WIKI_CATEGORIES.items():
        providers[provider] = lambda language=language, categories=categories: wikipedia_categories(language, categories, options.batch_size)
    for name, provider in providers.items():
        try:
            data = datasets[name] = provider()
            raw = output / f'{name.lower()}-snapshot.json'
            write_json(raw, data)
            retrieved[name] = {'records':len(data), 'sha256':hashlib.sha256(raw.read_bytes()).hexdigest()}
        except (OSError, ValueError, KeyError, TypeError) as error:
            failures[name] = f'{type(error).__name__}: {error}'
    candidates, counts = classify_candidates(datasets.get('PCBS', []), datasets.get('POM', []), baseline)
    details = historical_details(candidates, options.historical_details, failures)
    for row in candidates:
        if row['key'] in details:
            row['historicalEvidence'] = details[row['key']]
    date = datetime.datetime.now(datetime.timezone.utc).date().isoformat()
    write_json(output / 'candidates.json', {'retrievedOn':date, 'candidates':candidates})
    report = {'retrievedOn':date, 'baseline':options.baseline.name,
              'baselineSha256':hashlib.sha256(options.baseline.read_bytes()).hexdigest(),
              'pomRevision':POM_COMMIT, 'retrieved':retrieved, 'failures':failures, **counts,
              'byState':dict(collections.Counter(row['state'] for row in candidates)),
              'byRegion':dict(collections.Counter(row['region'] or 'UNCLASSIFIED' for row in candidates)),
              'gazaByGovernorate':dict(collections.Counter(row['governorate'] or 'UNCLASSIFIED'
                  for row in candidates if row['region'] == 'GAZA_STRIP')),
              'baselineNameMatches':len({match for row in candidates for match in row['baselineMatches']}),
              'baselineExternalIdMatches':sum(bool(row['baselineExternalIdMatches']) for row in candidates),
              'withNearbyBaseline':sum(bool(row['baselineNearby']) for row in candidates),
              'historicalCandidates':sum(row.get('historicalCandidate', False) for row in candidates),
              'pomByProviderType':dict(collections.Counter(row.get('providerType') or 'UNCLASSIFIED'
                  for row in candidates if row['key'].startswith('POM:'))),
              'pomByProviderStatus':dict(collections.Counter(row.get('providerStatus') or 'UNCLASSIFIED'
                  for row in candidates if row['key'].startswith('POM:'))),
              'historicalDetailSamples':len(details),
              'historicalSampleDistricts':dict(collections.Counter(row['district1945'] or 'UNCLASSIFIED' for row in details.values())),
              'potentialDistrictDisagreements':potential_district_disagreements(candidates, baseline, details),
              'withProviderPoint':sum(row.get('providerPoint') is not None for row in candidates),
              'approvedForPublication':0}
    write_json(output / 'report.json', report)
    print(json.dumps(report, ensure_ascii=True))
    return 0 if candidates else 1


if __name__ == '__main__':
    raise SystemExit(main())
