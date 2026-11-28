"""Build review-only V1 batches from the existing coverage research snapshots.

The curated crosswalk below is an editorial input. Raw provider files remain
under target and the generated rows deliberately lack verification dates.
"""
import argparse
from collections import Counter, defaultdict
from datetime import date
import importlib.util
import json
import math
from pathlib import Path
import re
import time
from urllib.parse import urlencode

GAZA = {
    "24552681": ("Q33510326", "TOWN"), "24552695": ("Q803986", "CITY"),
    "24552740": ("Q74176", "CITY"), "24552755": ("Q2914814", "CAMP"),
    "24552790": ("Q1015472", None), "24602775": ("Q2829277", "CAMP"),
    "24602825": ("Q47492", "CITY"), "24602900": ("Q310110", "TOWN"),
    "24603045": ("Q6305155", None), "24653065": ("Q2918829", "CAMP"),
    "24653070": ("Q126389723", None), "24703420": ("Q309348", "CITY"),
    "24703425": ("Q1983186", "CITY"), "24703430": ("Q1814855", "TOWN"),
    "24703445": ("Q3303148", "CITY"), "24703470": ("Q1814882", "VILLAGE"),
    "24703485": ("Q4702406", "TOWN"), "24753500": ("Q59624", None),
    "24753505": ("Q59769", "TOWN"), "24753495": ("Q2037471", "CAMP"),
    "24753490": ("Q172343", "CITY"), "24653140": ("Q2928440", "CAMP"),
    "24653180": ("Q59623", "TOWN"), "24653200": ("Q3021326", "CAMP"),
    "24653210": ("Q3079750", "CAMP"), "24653215": ("Q126389804", "TOWN"),
    "24653240": ("Q557383", "CITY"), "24653250": ("Q4702965", "VILLAGE"),
    "24653275": ("Q7959265", "TOWN"), "24703370": ("Q1814845", None),
    "24703410": ("Q6400104", "CAMP"),
}
GAZA_HELD = {
    "24602945": ("المغراقة", "Al Mughraqa", "https://www.ochaopt.org/content/strengthening-resilience-through-water-sanitation-and-hygiene-interventions",
                 "OCHA confirms the locality also called Abu Middein. Q573785 and Q126877407 describe different scopes. Hold the crosswalk and coordinates."),
    "24653145": ("البريج", "Al Bureij", "https://www.pcbs.gov.ps/Downloads/book2426.pdf",
                 "The census distinguishes this locality from the camp. Q2928440 is the camp. Hold the town Wikidata identifier and point."),
}
GOVERNORATES = {"2455": "North Gaza", "2460": "Gaza", "2465": "Deir al-Balah",
                "2470": "Khan Yunis", "2475": "Rafah"}
CURRENT_1948 = {
    "Q430776": "CITY", "Q168245": "CITY", "Q168330": "CITY", "Q990657": "CITY",
    "Q2568887": "CITY", "Q612483": "TOWN", "Q1527236": "VILLAGE",
    "Q2633158": "TOWN", "Q152659": "CITY", "Q1022481": "CITY",
    "Q167617": "CITY", "Q2915655": "TOWN",
}
# This is the historical *subdistrict*, kept separate from a modern region.
HISTORICAL_1948 = {
    "Q2904390": ("kafr-birim", "Safad", "17034"),
    "Q18192054": ("safuriyya", "Nazareth", "17130"),
    "Q2100836": ("al-tantura", "Haifa", "16895"),
    "Q2914542": ("al-birwa", "Acre", "16798"),
    "Q2915875": ("al-bassa", "Acre", "16794"),
    "Q2776471": ("balad-al-shaykh", "Haifa", "16929"),
    "Q3775368": ("al-lajjun", "Jenin", "16833"),
    "Q556637": ("bayt-jibrin", "Hebron", "16940"),
    "Q2917375": ("al-dawayima", "Hebron", "16803"),
    "Q2899514": ("bayt-mahsir", "Jerusalem", "16943"),
    "Q4703091": ("al-qubayba-ramle", "Ramle", "17059"),
}
PCBS_LAYER = ("https://services8.arcgis.com/x3OYmfTujNHGdoex/ArcGIS/rest/services/"
              "Dissmenation_layer/FeatureServer/0")
PCBS_REPORT = "https://www.pcbs.gov.ps/Downloads/book2498.pdf"
RAFAH_CROSSWALK = "https://www.pcbs.gov.ps/Portals/_Rainbow/Documents/rafa.htm"
SHOKA = "https://www.jsc-krm.ps/en/Home/MunicipalitiesDetails/1035/%D9%87%D8%A7%D9%84%D8%A9-%D8%B3%D9%84%D8%A7%D9%85-%D9%86%D8%B5%D8%B1-%D8%AC%D8%A8%D8%A7%D8%B1%D8%A9"
UNRWA = "https://www.unrwa.org/where-we-work/our-locations/gaza-strip"
CBS = "https://www.cbs.gov.il/he/mediarelease/doclib/2024/230/24_24_230t1.pdf"
ARMISTICE = "https://digitallibrary.un.org/record/411908"
POM = "https://github.com/PalOpenMaps/pom-data/blob/55fe58c45d53f7bce6045659e19286d30c544288/data/places/"
HELD_ALIASES = {
    "Q33510326": {"المسلخ"}, "Q2914814": {"Jabalia"}, "Q2918829": {"النصيرات"},
    "Q309348": {"حي الأمل", "مخيم خانيونس"}, "Q3079750": {"Maghazi"},
    "Q430776": {"الناصرة في المسيحية"}, "Q556637": {"بيت غوفرين", "Eleutheropolis", "Mint of Eleutheropolis"},
}


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def write(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def refresh_evidence(research):
    """Retrieve only the curated evidence, using the existing bounded provider client."""
    spec = importlib.util.spec_from_file_location("coverage_discovery", Path(__file__).with_name("stage-locality-coverage.py"))
    discovery = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(discovery)
    ids = sorted({qid for qid, _ in GAZA.values()} | CURRENT_1948.keys() | HISTORICAL_1948.keys() | {"Q2599091"})
    entities = {}
    for index in range(0, len(ids), 12):
        batch_ids = ids[index:index+12]
        query = dict(action="wbgetentities", ids="|".join(batch_ids), props="info|labels|aliases|claims|sitelinks",
                     languages="en|ar", sitefilter="enwiki|arwiki", format="json")
        response = discovery.fetch("https://www.wikidata.org/w/api.php?" + urlencode(query))["entities"]
        if set(response) != set(batch_ids) or any("missing" in item for item in response.values()):
            raise ValueError("The reviewed Wikidata identity set was not returned in full")
        entities.update(response)
        time.sleep(.35)
    polygons = discovery.arcgis(where="REGIONCODE='2'", outFields="LOCCODE", returnGeometry="true", outSR="4326")
    historic = []
    for slug, _, _ in HISTORICAL_1948.values():
        historic.append(discovery.fetch(discovery.POM + discovery.POM_COMMIT + "/data/places/" + slug + ".json"))
        time.sleep(.35)
    research.mkdir(parents=True, exist_ok=True)
    write(research / "entities.json", entities)
    write(research / "gaza-polygons.json", polygons)
    write(research / "pom-details.json", historic)


def source(key, title, publisher, url, day, license_name="Citation only"):
    return dict(key=key, title=title, publisher=publisher, url=url, retrievedOn=day, license=license_name)


def wikidata(qid, entity, day):
    return source(qid, f"Wikidata {qid} revision {entity['lastrevid']}", "Wikidata contributors",
                  f"https://www.wikidata.org/w/index.php?title={qid}&oldid={entity['lastrevid']}", day, "CC0 1.0")


def claim_point(entity):
    points = [claim.get("mainsnak", {}).get("datavalue", {}).get("value")
              for claim in entity.get("claims", {}).get("P625", []) if claim["rank"] != "deprecated"]
    if len(points) != 1 or not isinstance(points[0], dict):
        return None
    point = points[0]
    if not str(point.get("globe", "")).endswith("/Q2") or not 0 < point.get("precision", 0) <= .003:
        return None
    latitude, longitude = point["latitude"], point["longitude"]
    return (longitude, latitude) if math.isfinite(latitude) and math.isfinite(longitude) and abs(latitude) <= 90 and abs(longitude) <= 180 else None


def within_rings(point, rings):
    x, y = point
    inside = False
    for ring in rings:
        for (a, b), (c, d) in zip(ring, ring[1:]):
            if (b > y) != (d > y) and x < (c - a) * (y - b) / (d - b) + a:
                inside = not inside
    return inside


def row(entity, qid, region, type_name, status, evidence, governorate=None, historical_district=None):
    ar, en = (entity["labels"][lang]["value"].strip() for lang in ("ar", "en"))
    aliases = []
    for lang, canonical in (("ar", ar), ("en", en)):
        alternates = sorted({alias["value"].strip() for alias in entity.get("aliases", {}).get(lang, [])})
        aliases.extend(dict(name=name, language=lang, source=qid) for name in alternates
                       if name and name != canonical and len(name) <= 180 and name not in HELD_ALIASES.get(qid, set())
                       and bool(re.search("[\u0600-\u06ff]", name)) == (lang == "ar"))
    return dict(key=qid, nameAr=ar, nameEn=en, governorate=governorate,
                historicalDistrict=historical_district, geographicRegion=region,
                localityType=type_name, historicalStatus=status, verifiedOn=None,
                identitySource=qid, classificationSource=evidence, aliases=aliases,
                externalIds=[dict(provider="WIKIDATA", value=qid, source=qid)])


def coordinate(candidate, point, qid, kind, note):
    if point:
        candidate["coordinates"] = dict(latitude=round(point[1], 6), longitude=round(point[0], 6),
                                        source=qid, verified=False, kind=kind, note=note)


def batch(title, sources, rows):
    return dict(schemaVersion=1, title=title, sources=list(sources.values()), localities=rows)


def contribution_draft(candidate, sources):
    """The existing public contribution contract can represent Gaza identities."""
    if candidate["geographicRegion"] != "GAZA_STRIP" or not candidate["governorate"]:
        raise ValueError("Explicit 1948 classification requires the reviewed offline workflow")
    fields = ("nameAr", "nameEn", "governorate", "localityType", "historicalStatus")
    citation = sources[candidate["classificationSource"]]
    identity_url = sources[candidate["identitySource"]]["url"]
    note = f"Compare the sources and confirm the identity and scope before independent review. Wikidata: {identity_url}"
    return dict(changeType="CREATE", draft={key:candidate[key] for key in fields if candidate[key] is not None},
                evidence=dict(title=citation["title"], publisher=citation["publisher"], url=citation["url"], note=note))


def match_audit(candidates, gaza_rows, historical_rows):
    """Audit discovery hints without silently resolving names to a locality."""
    by_key = {candidate["key"]: candidate for candidate in candidates}
    resolved = {f"PCBS:{item['value']}": row["key"] for row in gaza_rows
                for item in row["externalIds"] if item["provider"] == "PCBS"}
    resolved.update({"POM:" + fields[0]: qid for qid, fields in HISTORICAL_1948.items()
                     if qid in {row["key"] for row in historical_rows}})
    resolved.update({"POM:iqrit":"Q2915678", "POM:lifta":"Q2599091"})
    visited = set()
    groups = []
    for start in by_key:
        if start in visited or not by_key[start]["otherNameMatches"]:
            continue
        component = set()
        queue = [start]
        while queue:
            key = queue.pop()
            if key in component:
                continue
            component.add(key)
            queue.extend(by_key[key]["otherNameMatches"])
        visited.update(component)
        links = {key:resolved[key] for key in sorted(component) if key in resolved}
        groups.append(dict(candidates=sorted(component), corroborated=links,
                           unresolved=sorted(component - links.keys())))
    comparisons = []
    for key, row in by_key.items():
        if row["state"] != "POTENTIAL_MATCH":
            continue
        comparisons.append(dict(candidate=key, stableEvidence=resolved.get(key),
                                existingNameKeys=row["baselineMatches"], existingProximityKeys=row.get("baselineNearby", []),
                                action="KEEP_EXISTING" if key in {"POM:iqrit","POM:lifta"} else "REVIEW"))
    return dict(comparisons=comparisons, nameGroups=groups,
                byComparisonAction=dict(Counter(row["action"] for row in comparisons)),
                candidatesInNameGroups=len(visited), nameGroupCount=len(groups))


def prepare(discovery, research, destination):
    envelope = read(discovery / "candidates.json")
    day = date.fromisoformat(envelope["retrievedOn"]).isoformat()
    pcbs = {item["LOCCODE"]: item for item in read(discovery / "pcbs-snapshot.json") if item["REGIONCODE"] == "2"}
    if set(pcbs) != set(GAZA) | set(GAZA_HELD):
        raise ValueError("The current PCBS Gaza codes differ from the reviewed crosswalk")
    entities = read(research / "entities.json")
    polygons = {item["attributes"]["LOCCODE"]: item["geometry"]["rings"]
                for item in read(research / "gaza-polygons.json")["features"]}
    pom = {item["properties"]["slug"]: item for item in read(research / "pom-details.json")}
    destination.mkdir(parents=True, exist_ok=True)
    evidence = {}
    sources, rows = {}, []
    for code, (qid, type_name) in GAZA.items():
        data = entities[qid]
        pcbs_key = "pcbs-" + code
        classification = "unrwa" if type_name == "CAMP" else pcbs_key
        candidate = row(data, qid, "GAZA_STRIP", type_name, "CURRENT", classification,
                        GOVERNORATES[pcbs[code]["GOVCODE"]])
        sources[qid] = wikidata(qid, data, day)
        sources[pcbs_key] = source(pcbs_key, f"PCBS Localities_LIST2017 — LOCCODE {code}",
                                   "Palestinian Central Bureau of Statistics", PCBS_LAYER + f"/{pcbs[code]['OBJECTID']}", day)
        if type_name == "CAMP":
            sources["unrwa"] = source("unrwa", "UNRWA Gaza Strip — eight refugee camps", "UNRWA", UNRWA, day)
        if code=="24753500":
            sources["rafah-crosswalk"] = source("rafah-crosswalk", "PCBS Rafah locality crosswalk for Al-Nnaser (Al Bayuk)",
                                                "Palestinian Central Bureau of Statistics", RAFAH_CROSSWALK, day)
            candidate["classificationSource"] = "rafah-crosswalk"
        elif code=="24753505":
            sources["shoka-local"] = source("shoka-local", "Al Shoka municipal locality profile", "Joint Service Council",
                                            SHOKA, day)
            candidate["classificationSource"] = "shoka-local"
        candidate["externalIds"].append(dict(provider="PCBS", value=code, source=pcbs_key))
        point = claim_point(data)
        matched = point and within_rings(point, polygons[code])
        coordinate(candidate, point if matched else None, qid, "CURRENT",
                   "Single Wikidata Earth point enclosed by matching PCBS 2017 area; pending review.")
        evidence[qid] = dict(reference=code, official=PCBS_REPORT,
                             independent=sources[candidate["classificationSource"]]["url"],
                             coordinateCheck="PCBS_CONTAINS_POINT" if matched else "WITHHELD",
                             articles={key:data["sitelinks"][key]["title"] for key in ("arwiki","enwiki") if key in data["sitelinks"]})
        rows.append(candidate)
    write(destination / "gaza-candidates.json", batch("Gaza 2017 candidates — human review required", sources, rows))
    gaza_rows = rows
    # Separate payloads preserve one independent decision per identity.
    write(destination / "gaza-contribution-drafts.json",
          {entry["key"]: contribution_draft(entry, sources) for entry in rows})

    sources, rows = {"cbs":source("cbs", "CBS local authority identity table", "Central Bureau of Statistics", CBS, day)}, []
    for qid, type_name in CURRENT_1948.items():
        data = entities[qid]
        sources[qid] = wikidata(qid, data, day)
        candidate = row(data, qid, "PALESTINE_1948", type_name, "CURRENT", "cbs")
        coordinate(candidate, claim_point(data), qid, "CURRENT",
                   "Wikidata locality point and CBS identity; map position pending independent review.")
        evidence[qid] = dict(official=CBS, geographicReference=ARMISTICE)
        rows.append(candidate)
    for qid, (slug, district, palquest_id) in HISTORICAL_1948.items():
        data, place = entities[qid], pom[slug]
        if place["properties"]["subdistrict_1945"] != district:
            raise ValueError(f"Historical subdistrict differs for {qid}")
        palquest = "palquest-" + palquest_id
        sources[qid] = wikidata(qid, data, day)
        sources[palquest] = source(palquest, "PalQuest locality profile — " + slug, "Institute for Palestine Studies",
                                   f"https://www.palquest.org/en/node/{palquest_id}", day)
        candidate = row(data, qid, "PALESTINE_1948", "VILLAGE", "DEPOPULATED", palquest,
                        historical_district=district)
        candidate["externalIds"].append(dict(provider="PALQUEST", value=palquest_id, source=palquest))
        point = claim_point(data)
        # A second point is a consistency check, not an alternate import source.
        p = place["geometry"]["coordinates"]
        close = point and math.hypot((p[0]-point[0])*.85,p[1]-point[1])*111 < 1
        coordinate(candidate, point if close else None, qid, "HISTORICAL",
                   "Wikidata point agrees within 1 km of the referenced historical index; pending review.")
        evidence[qid] = dict(historicalIndex=POM + slug + ".json", geographicReference=ARMISTICE,
                             coordinateCheck="HISTORICAL_INDEX_AGREEMENT" if close else "WITHHELD")
        rows.append(candidate)
    write(destination / "palestine-1948-candidates.json", batch("1948-area candidates — human review required", sources, rows))

    lifta = entities["Q2599091"]
    survey = "https://hadashot.iaa.org.il/report_detail_eng.aspx?id=1619"
    lifta_sources = {
        "Q2599091": wikidata("Q2599091", lifta, day),
        "lifta-survey": source("lifta-survey", "Jerusalem, Lifta, Survey (2010)",
                             "Israel Antiquities Authority", survey, day),
    }
    correction = row(lifta, "Q2599091", "PALESTINE_1948", "VILLAGE", "DEPOPULATED",
                     "lifta-survey", historical_district="Jerusalem")
    correction["aliases"] = []  # This is only a region addition to the existing identity.
    write(destination / "lifta-correction.json", batch("Lifta region — human review required", lifta_sources, [correction]))
    evidence["Q2599091"] = dict(official=survey, geographicReference="https://unispal.un.org/pdfs/OCHA_SpFocus-EJer.pdf",
                               additional="https://whc.unesco.org/en/tentativelists/6061/",
                               authority="Existing Wikidata identifier; western outskirts of Jerusalem.",
                               coordinateCheck="WITHHELD_EXISTING_DISAGREEMENT")
    write(destination / "evidence.json", evidence)

    all_rows = envelope["candidates"]
    audit = match_audit(all_rows, gaza_rows, rows)
    write(destination / "identity-audit.json", audit)
    write(destination / "unresolved.json", dict(
        gaza=[dict(code=code, nameAr=ar, nameEn=en, governorate=GOVERNORATES[pcbs[code]["GOVCODE"]],
                   geographicRegion="GAZA_STRIP", source=PCBS_LAYER + f"/{pcbs[code]['OBJECTID']}",
                   evidence=authority, reason=reason)
              for code, (ar,en,authority,reason) in GAZA_HELD.items()],
        existingMatches=[dict(candidate="POM:iqrit", existing="Q2915678", action="KEEP_EXISTING",
                              reason="PalQuest lists Galilee district and Acre subdistrict; Qaryati stores the subdistrict."),
                         dict(candidate="POM:lifta", existing="Q2599091", action="REGION_CORRECTION_ONLY")],
        homonyms=[dict(candidates=["POM:al-qubayba-ramle", "POM:al-qubayba-hebron", "POM:al-qubayba-jerusalem"],
                       reason="Three distinct places, preserve documented subdistrict identities.")],
        historicalHeld=[dict(candidates=["POM:ayn-hawd", "POM:ayn-hawd-new", "POM:burayka"],
                             reason="Historical village, contemporary locality, and alternate usage require a separate identity crosswalk.")],
        stagingScope=dict(candidateRows=len(all_rows),
                          possibleBaselineMatches=sum(c["state"]=="POTENTIAL_MATCH" for c in all_rows),
                          rowsWithNameOverlap=sum(bool(c["otherNameMatches"]) for c in all_rows),
                          distinctConnectedNameGroups=audit["nameGroupCount"])))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--refresh-evidence", action="store_true",
                        help="Fetch reviewed Wikidata record IDs and reference geometry into the local research folder")
    for flag, default in (("discovery", "target/coverage-research"), ("research", "target/coverage-review"),
                          ("output", "target/coverage-review/next")):
        parser.add_argument("--" + flag, type=Path, default=Path(default))
    options = parser.parse_args()
    if options.refresh_evidence:
        refresh_evidence(options.research)
    prepare(options.discovery, options.research, options.output)
