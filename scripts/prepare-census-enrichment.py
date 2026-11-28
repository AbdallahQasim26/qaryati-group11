"""Stage source-scoped PCBS Table 29 observations for independently reviewed V1 import."""
import argparse
import json
from pathlib import Path
import re
import unicodedata

GOVERNORATES = {
    "1101": "Jenin", "1105": "Tubas", "1110": "Tulkarm", "1115": "Nablus",
    "1120": "Qalqilya", "1125": "Salfit", "1230": "Ramallah and Al-Bireh",
    "1235": "Jericho", "1240": "Jerusalem", "1345": "Bethlehem", "1350": "Hebron",
    "2455": "North Gaza", "2460": "Gaza", "2465": "Deir al-Balah",
    "2470": "Khan Yunis", "2475": "Rafah",
}


def read(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def identity(value):
    return "".join(char for char in unicodedata.normalize("NFKD", (value or "").casefold())
                   if char.isalnum()).translate(str.maketrans("أإآى", "اااي"))


def census(pages):
    result = {}
    pattern = re.compile(r"^[ \t]*(\S.*?)[ \t]{2,}([\d,]+)[ \t]+([\d,]+)[ \t]+([\d,]+)[ \t]+(\d{5,6})[ \t]+", re.M)
    columns = re.compile(r"[ \t]{2,}")
    for page in sorted(pages):
        data = page.read_text(encoding="utf-8")
        if "Population* in Palestine by Locality and Sex, 2017" not in data:
            continue
        rows = pattern.findall(data)
        lines = [columns.split(line.strip()) for line in data.splitlines()]
        for line, continuation in zip(lines, lines[1:]):
            if (len(line) == 3 and len(continuation) == 4 and re.fullmatch(r"\d{5,6}", line[1])
                    and all(re.fullmatch(r"[\d,]+", value) for value in continuation[1:])):
                name = f"{line[0]} {continuation[0]}"
                rows.append((name, *continuation[1:], line[1]))
        for name, female, male, total, code in rows:
            female, male, total = (int(x.replace(",", "")) for x in (female, male, total))
            if female + male != total or code in result:
                raise ValueError(f"Invalid or repeated Table 29 row {code}")
            result[code] = (name, total)
    if len(result) < 500:
        raise ValueError("Incomplete Table 29 extraction")
    return result


def prepare(inventory, snapshot, place_rows, population, evidence_index, day, reviewed_codes=None):
    by_entity = {}
    for row in snapshot["records"]:
        by_entity.setdefault(row["entity"], {})[row["key"]] = row["values"]
    sources = {}
    for key, entry in by_entity["sources"].items():
        if key in by_entity["source_metadata"]:
            metadata = by_entity["source_metadata"][key]
            sources[key] = dict(key=key, title=entry["title"], publisher=entry["publisher"], url=entry["url"],
                                retrievedOn=metadata["retrieved_on"], license=metadata["license"])
    source = "pcbs-census-2017"
    sources[source] = dict(key=source, title="PCBS Population, Housing and Establishments Census 2017, Table 29",
                           publisher="Palestinian Central Bureau of Statistics", retrievedOn=day,
                           license="Citation only", url="https://www.pcbs.gov.ps/Downloads/book2383.pdf")
    external = {row["external_id"]: row for row in by_entity["locality_external_ids"].values() if row["provider"] == "WIKIDATA"}
    localities = {row["village_id"]: row for row in by_entity["locality_metadata"].values()}
    used = {source}
    output, outcomes = [], []
    for live in inventory["rows"]:
        qid = live["wikidata"]
        match = external[qid]
        key = match["village_id"]
        village = by_entity["villages"][key]
        meta = localities[key]
        selected_code = (reviewed_codes or {}).get(qid)
        matches = [place for place in place_rows if GOVERNORATES.get(place["GOVCODE"]) == village["governorate"]
                   and place["LOCCODE"][-6:].lstrip("0") in population
                   and (place["LOCCODE"] == selected_code if selected_code else
                        identity(place["NAMEAR"]) == identity(live["nameAr"])
                        or identity(place["NAMEEN"]) == identity(live["nameEn"]))]
        if live.get("pcbs"):
            matches = [item for item in matches if item["LOCCODE"][-6:].lstrip("0") == live["pcbs"][-6:].lstrip("0")]
        reason = "outside scoped census dataset"
        if meta["historical_status"] == "CURRENT" and village["governorate"]:
            reason = "no unique locality-code match"
            if len(matches) == 1:
                code = matches[0]["LOCCODE"][-6:].lstrip("0")
                name, count = population[code]
                reason = "census and geographic inventory name differs"
                if identity(name) == identity(matches[0]["NAMEEN"]) or live.get("pcbs"):
                    prior = [record for record in by_entity["village_population"].values()
                             if record["village_id"] == key and record["reference_year"] == 2017]
                    reason = "existing same-year observation" if prior else "staged"
                    if prior and any(record["population_count"] != count for record in prior):
                        reason = "conflicting same-year count"
                    if not prior:
                        wiki = evidence_index[str(live["id"])]["wikidata"]
                        if wiki["id"] != qid or not wiki["revision"]:
                            raise ValueError(f"Missing retrieved stable identity for {qid}")
                        sources[qid] = dict(key=qid, title=f"Wikidata {qid}, revision {wiki['revision']}",
                                            publisher="Wikidata contributors", retrievedOn=day, license="CC0 1.0",
                                            url=f"https://www.wikidata.org/w/index.php?title={qid}&oldid={wiki['revision']}")
                        evidence = tuple(key if key in sources else qid for key in
                                         (meta["identity_source_id"], meta["classification_source_id"], match["source_id"]))
                        used.update(evidence)
                        output.append(dict(key=qid, nameAr=village["name_ar"], nameEn=village["name_en"],
                                           governorate=village["governorate"], historicalDistrict=meta["historical_district"],
                                           geographicRegion=meta["geographic_region"], localityType=meta["locality_type"],
                                           historicalStatus=meta["historical_status"], verifiedOn=None,
                                           identitySource=evidence[0], classificationSource=evidence[1],
                                           externalIds=[dict(provider="WIKIDATA", value=qid, source=evidence[2])],
                                           population=[dict(count=count, year=2017, type="CENSUS", source=source,
                                                            notes=f"الجدول 29، رمز التجمع {code} ({name})؛ كلا الجنسين.")]))
        outcomes.append(dict(id=live["id"], wikidata=qid, name=live["nameAr"], result=reason))
    return dict(schemaVersion=1, title="PCBS 2017 census observations — independent review",
                sources=[sources[key] for key in sorted(used)], localities=sorted(output, key=lambda row:row["key"])), outcomes


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("inventory", "snapshot", "pcbs_geography", "pages_dir", "evidence", "review", "outcomes"):
        parser.add_argument(name, type=Path)
    parser.add_argument("--retrieved-on", required=True)
    parser.add_argument("--selected-codes", type=Path,
                        help="JSON mapping candidate Wikidata IDs to full PCBS codes, for independent review")
    args = parser.parse_args()
    populations = census(args.pages_dir.glob("enrichment-census-*.txt"))
    selected = read(args.selected_codes) if args.selected_codes else {}
    review, outcomes = prepare(read(args.inventory), read(args.snapshot), read(args.pcbs_geography),
                               populations, read(args.evidence), args.retrieved_on, selected)
    if selected:
        review["localities"] = [row for row in review["localities"] if row["key"] in selected]
        if {row["key"] for row in review["localities"]} != selected.keys():
            raise ValueError("A selected census identity did not pass code, scope or conflict checks")
        used = {"pcbs-census-2017"} | {key for row in review["localities"] for key in
               (row["identitySource"], row["classificationSource"], row["externalIds"][0]["source"])}
        review["sources"] = [source for source in review["sources"] if source["key"] in used]
    for path, data in ((args.review, review), (args.outcomes, outcomes)):
        path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(f"{len(populations)} extracted census rows, {len(review['localities'])} staged observations")
