"""Stage source-dated 2015 infrastructure facts from exact PCBS locality rows."""
import argparse
from html.parser import HTMLParser
import json
from pathlib import Path

from importlib.util import module_from_spec, spec_from_file_location


def import_script(filename):
    spec = spec_from_file_location(filename, Path(__file__).with_name(filename + ".py"))
    module = module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


census = import_script("prepare-census-enrichment")
history = import_script("prepare-historical-enrichment")
BASE = "https://www.pcbs.gov.ps/Portals/_Rainbow/Documents/"
STATUSES = {"Available", "Not Available"}
HEADER = ["Existence of solidwaste collection", "Availability of Wastewater network",
          "Availability of Electricity network", "Availability of water network",
          "Locality Code", "Locality Name", "Governorate"]
GOVERNORATES = {name: name for name in census.GOVERNORATES.values()}
GOVERNORATES.update({"Jericho and Al Aghwar": "Jericho", "Deir al Balah": "Deir al-Balah",
                     "Qalqiliya": "Qalqilya"})


class Cells(HTMLParser):
    def __init__(self):
        super().__init__()
        self.rows = []
        self.row = []
        self.cell = None

    def handle_starttag(self, tag, attrs):
        if tag == "tr":
            self.row = []
        elif tag == "td":
            self.cell = []

    def handle_data(self, data):
        if self.cell is not None:
            self.cell.append(data)

    def handle_endtag(self, tag):
        if tag == "td" and self.cell is not None:
            self.row.append(" ".join("".join(self.cell).split()))
            self.cell = None
        elif tag == "tr" and self.row:
            self.rows.append(self.row)


def rows_from(folder):
    index = {}
    sources = []
    for path in sorted(folder.glob("pcbs-2015-*.html")):
        number = int(path.stem.removeprefix("pcbs-2015-"))
        html = path.read_bytes().decode("cp1256")
        parser = Cells()
        parser.feed(html)
        rows = [row for row in parser.rows if len(row) == 7 and row[4].isdigit() and set(row[:4]) <= STATUSES]
        if not rows:
            continue
        govs = {row[6] for row in rows}
        if len(govs) != 1 or HEADER not in parser.rows:
            raise ValueError(f"Unrecognized governorate table: {path.name}")
        governorate = govs.pop()
        if governorate not in GOVERNORATES:
            print(f"Held unrecognized governorate wording: {governorate}")
            continue
        source = f"pcbs-infrastructure-2015-{number:02}"
        sources.append(dict(key=source, publisher="Palestinian Central Bureau of Statistics",
                            url=f"{BASE}LOC%20E{number}A%202015.htm", license="Citation only",
                            title=f"PCBS Locality Community Survey 2015, {governorate}: infrastructure services"))
        for waste, sewer, electricity, water, code, name, _ in rows:
            status = (source, name, waste, sewer, electricity, water)
            key = (GOVERNORATES[governorate], code)
            if key in index and index[key][1:] != status[1:]:
                raise ValueError(f"Conflicting services observations for locality {key}")
            index[key] = status
    return index, sources


def curated(inventory, geography, index, sources, supplement, selected_codes):
    districts = {}
    for place in geography:
        districts.setdefault(census.GOVERNORATES.get(place["GOVCODE"]), []).append(place)
    supplements = {item["qid"]: item for item in supplement["localities"]}
    for row in inventory["rows"]:
        if row["historicalStatus"] != "CURRENT" or not row["governorate"]:
            continue
        known = row.get("pcbs") or selected_codes.get(row["wikidata"])
        if known and (len(known) not in (5, 6, 8) or not known.isdigit()):
            raise ValueError(f"Invalid PCBS locality code for {row['wikidata']}")
        matches = [item for item in districts.get(row["governorate"], []) if
                   (item["LOCCODE"].endswith(known) if known else
                    census.identity(item["NAMEAR"]) == census.identity(row["nameAr"]) or
                    census.identity(item["NAMEEN"]) == census.identity(row["nameEn"]))]
        if len(matches) != 1:
            continue
        code = matches[0]["LOCCODE"][-6:].lstrip("0")
        evidence = index.get((row["governorate"], code))
        if not evidence:
            continue
        source, name, *status = evidence
        if (not known and census.identity(name) != census.identity(matches[0]["NAMEEN"])):
            continue
        terms = ("خدمة جمع النفايات", "شبكة الصرف الصحي", "شبكة الكهرباء", "شبكة المياه العامة")
        options = {"Available": "متوفرة", "Not Available": "غير متوفرة"}
        details = "، ".join(f"{term} {options[value]}" for term, value in zip(terms, status))
        paragraph = f"وفق مسح التجمعات المحلية لعام 2015 للتجمع ذي الرمز {code}، كانت {details}. تعكس البيانات سنة المسح."
        item = supplements.setdefault(row["wikidata"], {"qid": row["wikidata"]})
        item.setdefault("facts", []).append(dict(kind="FACILITY", name="خدمات البنية التحتية في 2015",
                                                 category="بنية تحتية", description=paragraph, source=source))
    return {"sources": supplement["sources"] + sources, "localities": list(supplements.values())}


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    for name in ("snapshot", "inventory", "wiki", "geography", "tables", "supplement", "output"):
        cli.add_argument(name, type=Path)
    cli.add_argument("--retrieved-on", required=True)
    cli.add_argument("--selected-codes", type=Path)
    args = cli.parse_args()
    inventory = history.read(args.inventory)
    index, sources = rows_from(args.tables)
    selected_codes = history.read(args.selected_codes) if args.selected_codes else {}
    selected = curated(inventory, history.read(args.geography), index, sources,
                       history.read(args.supplement), selected_codes)
    result = history.stage(history.read(args.snapshot), inventory, history.read(args.wiki), {},
                           selected, args.retrieved_on)
    text = json.dumps(result, ensure_ascii=False, indent=2) + "\n"
    args.output.write_text(text, encoding="utf-8", newline="\n")
    print(len(result["localities"]), {key: sum(len(row[key]) for row in result["localities"])
                                      for key in ("population", "history", "facts")})


