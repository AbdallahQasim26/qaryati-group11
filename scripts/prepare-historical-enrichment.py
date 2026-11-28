"""Stage historical source observations and separately curated public profile facts."""
import argparse
from collections import defaultdict
import json
from pathlib import Path
import re

POM_DATA = "https://github.com/PalOpenMaps/pom-data/blob/55fe58c45d53f7bce6045659e19286d30c544288/data/places/"


def read(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def stage(snapshot, inventory, wiki, historic, curated, retrieved_on):
    tables = defaultdict(list)
    for record in snapshot["records"]:
        tables[record["entity"]].append(record)
    villages = {record["key"]: record["values"] for record in tables["villages"]}
    metadata = {record["values"]["village_id"]: record["values"] for record in tables["locality_metadata"]}
    external = {record["values"]["external_id"]: record["values"]["village_id"]
                for record in tables["locality_external_ids"] if record["values"]["provider"] == "WIKIDATA"}
    published_years, published_events = defaultdict(set), defaultdict(set)
    for row in tables["village_population"]:
        values = row["values"]
        published_years[values["village_id"]].add(values["reference_year"])
    for row in tables["village_history_events"]:
        values = row["values"]
        published_events[values["village_id"]].add(values["event_year"])
    sources = {}
    rows = []
    manual = {record["qid"]:record for record in curated["localities"]}
    candidates = {key: value for key, value in historic.items() if len(value) == 1}
    candidate_ids = set(candidates) | set(manual)
    for live in inventory["rows"]:
        qid = live["wikidata"]
        if qid not in candidate_ids:
            continue
        key = external[qid]
        village, meta = villages[key], metadata[key]
        snapshot = wiki[str(live["id"])]["wikidata"]
        if snapshot["id"] != qid or not snapshot["revision"]:
            raise ValueError(f"Missing canonical entity evidence for {qid}")
        facts = manual.get(qid, {})
        population = [record for record in facts.get("population", []) if record["year"] not in published_years[key]]
        history = [event for event in facts.get("history", []) if event["year"] not in published_events[key]]
        place = candidates.get(qid, [{}])[0]
        slug = place.get("slug")
        if (slug and re.fullmatch("[a-z0-9-]+", slug) and meta["historical_status"] == "DEPOPULATED"
                and (meta["historical_district"] == place.get("subdistrict_1945"))
                and "Depopulated" in place.get("status","")):
            citation = "pom-" + slug
            sources[citation] = dict(key=citation, title=f"Palestine Open Maps: {place['name_en']}",
                                     retrievedOn=retrieved_on, license="Citation only",
                                     publisher="Palestine Open Maps", url=POM_DATA + slug + ".json")
            for year in (1922, 1931, 1945):
                count = place.get(f"pop_{year}")
                if type(count) is int and count > 0 and year not in published_years[key]:
                    census = year < 1945
                    notes = "تعداد الانتداب البريطاني كما نقله أرشيف خرائط فلسطين المفتوحة." if census else "تقدير إحصاءات القرى لعام 1945، كما نقله أرشيف خرائط فلسطين المفتوحة."
                    population.append(dict(count=count, year=year, type="CENSUS" if census else "ESTIMATE", source=citation, notes=notes))
            if re.fullmatch(r"194[89]-\d\d-\d\dT.*", place.get("end") or ""):
                year = int(place["end"][:4])
                if year not in published_events[key]:
                    history.append(dict(year=year, title="تهجير التجمع", source=citation,
                                        description=f"يؤرخ أرشيف خرائط فلسطين المفتوحة تهجير {village['name_ar']} في عام {year}."))
        if not population and not history and not facts.get("facts"):
            continue
        sources[qid] = dict(key=qid, title=f"Wikidata {qid}, revision {snapshot['revision']}",
                            publisher="Wikidata contributors", retrievedOn=retrieved_on, license="CC0 1.0",
                            url=f"https://www.wikidata.org/w/index.php?title={qid}&oldid={snapshot['revision']}")
        rows.append(dict(key=qid, nameAr=village["name_ar"], nameEn=village["name_en"],
                         governorate=village["governorate"], historicalDistrict=meta["historical_district"],
                         geographicRegion=meta["geographic_region"], localityType=meta["locality_type"],
                         historicalStatus=meta["historical_status"], verifiedOn=None, identitySource=qid,
                         classificationSource=qid, externalIds=[dict(provider="WIKIDATA", value=qid, source=qid)],
                         population=population, history=history, facts=facts.get("facts", [])))
    sources.update({entry["key"]: dict(entry, retrievedOn=retrieved_on) for entry in curated["sources"]})
    used = {row["key"] for row in rows}
    used.update(record["source"] for row in rows for name in ("population", "history", "facts") for record in row[name])
    return dict(schemaVersion=1, title="Historical observations and sourced public profile facts — independent review",
                sources=[sources[key] for key in sorted(used)], localities=rows)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("snapshot", "inventory", "wiki", "historic", "curated", "output"):
        parser.add_argument(name, type=Path)
    parser.add_argument("--retrieved-on", required=True)
    args = parser.parse_args()
    result = stage(*(read(path) for path in (args.snapshot, args.inventory, args.wiki, args.historic, args.curated)), args.retrieved_on)
    args.output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(len(result["localities"]), {key: sum(len(row[key]) for row in result["localities"]) for key in ("population", "history", "facts")})
