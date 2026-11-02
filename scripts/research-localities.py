"""Opt-in research only. Fetch a small explicit Wikidata allowlist; never imports a DB.
Raw responses stay in ignored target/. Curated evidence is CC0 structured data.
"""
import json
import pathlib
import urllib.parse
import urllib.request

TITLES = [
    'Ramallah', 'Nablus', 'Hebron', 'Jenin', 'Tulkarm', 'Qalqilya', 'Salfit',
    'Jericho', 'Bethlehem', 'Tubas (city)', 'Al-Bireh', 'Beit Jala', 'Beit Sahour',
    'Birzeit', 'Abu Dis', 'Al-Eizariya', 'Beitunia', 'Dura, Hebron', 'Yatta, Hebron',
    'Halhul', 'Anabta', 'Bani Zeid', 'Beit Furik', 'Burqin, Palestine',
    'Deir Istiya', 'Battir', 'Sebastia, Nablus', 'Wadi Fukin', 'Al-Walaja',
    'Ein Qiniya', 'Deir Ghassana', 'Beitin', 'Aboud', 'Taybeh, Ramallah',
    'Qaryut', 'Burin, Nablus', 'Deir al-Hatab',
    'Duma, Nablus', 'Awarta', 'Lifta', 'Iqrit',
]
OUT = pathlib.Path('target/locality-research')
OUT.mkdir(parents=True, exist_ok=True)

def get(params):
    url = 'https://www.wikidata.org/w/api.php?' + urllib.parse.urlencode(params)
    request = urllib.request.Request(url, headers={'User-Agent': 'Qaryati-locality-research/1.0 (academic; small allowlist)'})
    with urllib.request.urlopen(request, timeout=45) as response:
        return json.load(response)

if __name__ == '__main__':
    result = get(dict(action='wbgetentities', sites='enwiki', titles='|'.join(TITLES),
                      props='labels|aliases|claims|info', languages='ar|en', format='json', redirects='yes'))
    (OUT / 'wikidata.json').write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8')
    entities = result['entities']
    related = set()
    for entity in entities.values():
        for prop in ['P31', 'P131']:
            for claim in entity.get('claims', {}).get(prop, []):
                value = claim.get('mainsnak', {}).get('datavalue', {}).get('value', {})
                if isinstance(value, dict) and 'id' in value:
                    related.add(value['id'])
    labels = get(dict(action='wbgetentities', ids='|'.join(sorted(related)), props='labels|claims', languages='ar|en', format='json'))
    (OUT / 'related.json').write_text(json.dumps(labels, ensure_ascii=False, indent=2), encoding='utf-8')
    for q, entity in entities.items():
        def values(prop):
            return [c.get('mainsnak', {}).get('datavalue', {}).get('value') for c in entity.get('claims', {}).get(prop, []) if c.get('rank') != 'deprecated']
        def label(qid):
            return labels['entities'].get(qid, {}).get('labels', {}).get('en', {}).get('value', qid)
        print(q, entity.get('labels', {}).get('en', {}).get('value'), entity.get('labels', {}).get('ar', {}).get('value'),
              'types=', [label(v['id']) for v in values('P31') if isinstance(v, dict)],
              'regions=', [label(v['id']) for v in values('P131') if isinstance(v, dict)], 'coordinates=', len(values('P625')))
