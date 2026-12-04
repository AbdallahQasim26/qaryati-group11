"""Stage manually selected Commons photographs and attributed JPEG derivatives for review."""
import argparse
from collections import defaultdict
import hashlib
from html.parser import HTMLParser
import json
from pathlib import Path
import re
import time
from urllib.parse import parse_qsl, urlsplit, urlunsplit
from urllib.request import Request, urlopen

def read(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


class PlainText(HTMLParser):
    def __init__(self):
        super().__init__()
        self.parts = []

    def handle_data(self, data):
        self.parts.append(data)


def plain(html):
    parser = PlainText()
    parser.feed(html)
    return " ".join(" ".join(parser.parts).split())


LICENSES = {
    f"CC {family.upper()} {version}": f"/licenses/{family}/{version}/"
    for family, versions in (("by", ("2.0", "3.0", "4.0")), ("by-sa", ("2.0", "3.0", "4.0")))
    for version in versions
}
LICENSES["CC0 1.0"] = "/publicdomain/zero/1.0/"
LICENSES["CC BY-SA 2.5"] = "/licenses/by-sa/2.5/"


def download(original, width, cache):
    path = urlsplit(original)
    if path.scheme != "https" or path.netloc != "upload.wikimedia.org" or path.query or path.fragment:
        raise ValueError("Unexpected Commons original")
    prefix = "/wikipedia/commons/"
    if not path.path.startswith(prefix):
        raise ValueError("Unexpected Commons image path")
    tail = path.path.removeprefix(prefix)
    filename = tail.rsplit("/", 1)[-1]
    url = f"https://thumb.wikimedia.org{prefix}thumb/{tail}/{width}px-{filename}"
    staged = cache / (hashlib.sha256(url.encode()).hexdigest() + ".download")
    if staged.exists():
        return staged.read_bytes()
    request = Request(url, headers={"User-Agent": "Qaryati-locality-research/1.0 (https://github.com/AbdallahQasim26/qaryati-group11)"})
    with urlopen(request, timeout=15) as response:
        if urlsplit(response.url).hostname not in {"thumb.wikimedia.org", "upload.wikimedia.org"}:
            raise ValueError("Unexpected download redirect")
        data = response.read(1_500_001)
        if response.headers.get_content_type() != "image/jpeg" or len(data) > 1_500_000 or not data.startswith(b"\xff\xd8\xff"):
            raise ValueError("Expected a bounded JPEG thumbnail")
    staged.write_bytes(data)
    time.sleep(.4)
    return data


def stage(inventory, snapshot, checkpoint, selections, output, cache, day):
    cache.mkdir(parents=True, exist_ok=True)
    index = {row["id"]: row for row in inventory["rows"]}
    external = {row["values"]["external_id"]: row["values"]["village_id"] for row in snapshot["records"]
                if row["entity"] == "locality_external_ids" and row["values"]["provider"] == "WIKIDATA"}
    metadata = {row["values"]["village_id"]: row["values"] for row in snapshot["records"] if row["entity"] == "locality_metadata"}
    grouped = defaultdict(list)
    rejected = []
    sources = {}
    for number, selected in enumerate(selections.splitlines(), 1):
        if not selected.strip():
            continue
        target, title, taken, kind, caption = selected.split("|", 4)
        id_text, _, assigned_order = target.partition("@")
        id_ = int(id_text)
        try:
            candidate = next(c for c in checkpoint[id_text]["commons"].values() if c["title"] == "File:" + title)
            rights = candidate["metadata"]
            license_name = rights["LicenseShortName"]
            license_name = "CC0 1.0" if license_name == "CC0" else license_name
            license_path = LICENSES[license_name]
            stated_license = urlsplit(rights["LicenseUrl"])
            normalized_path = re.sub(r"/deed(?:\.[a-z-]+)?/?$", "/", stated_license.path)
            if stated_license.hostname != "creativecommons.org" or normalized_path.rstrip("/") != license_path.rstrip("/"):
                raise ValueError("License identifier and URL differ")
            if candidate["mime"] != "image/jpeg":
                raise ValueError("Asset is not JPEG")
            author = plain(rights["Artist"])
            if not author or len(author) > 180 or rights.get("Restrictions", "").strip():
                raise ValueError("Author or reuse restriction requires a separate review")
            page_url = candidate["descriptionurl"]
            if urlsplit(page_url).hostname != "commons.wikimedia.org":
                raise ValueError("No stable source file page")
            raw_url = urlsplit(candidate["url"])
            if any(key not in {"utm_source", "utm_campaign", "utm_content"} for key, _ in parse_qsl(raw_url.query)):
                raise ValueError("Unexpected original URL query")
            original = urlunsplit(raw_url._replace(query=""))
            cover = download(original, 960, cache)
            thumb = download(original, 330, cache)
            digest = hashlib.sha256(cover).hexdigest()
            (cache / (digest + ".jpg")).write_bytes(cover)
            (cache / (digest + "-330.jpg")).write_bytes(thumb)
            source = f"commons-{candidate['pageId']}"
            sources[source] = dict(key=source, title=title, publisher="Wikimedia Commons", url=page_url,
                                   retrievedOn=day, license=license_name)
            grouped[id_].append(dict(assetKey=digest, title=title, author=author,
                                     originalUrl=original, license=license_name,
                                     licenseUrl="https://creativecommons.org" + license_path, altText=caption,
                                     caption=caption, takenWhen=taken or None, photoKind=kind,
                                     displayOrder=int(assigned_order) if assigned_order else len(grouped[id_]), source=source))
            print(f"{number}: {id_} staged", flush=True)
        except (KeyError, ValueError, OSError, StopIteration) as error:
            rejected.append({"id": id_, "title": title, "reason": str(error)})
            print(f"{number}: {id_} held: {error}", flush=True)
    localities = []
    for id_, photos in sorted(grouped.items()):
        row = index[id_]
        qid = row["wikidata"]
        entity = checkpoint[str(id_)]["wikidata"]
        sources[qid] = dict(key=qid, title=f"Wikidata {qid}, revision {entity['revision']}",
                            publisher="Wikidata contributors", retrievedOn=day, license="CC0 1.0",
                            url=f"https://www.wikidata.org/w/index.php?title={qid}&oldid={entity['revision']}")
        meta = metadata[external[qid]]
        localities.append(dict(key=qid, nameAr=row["nameAr"], nameEn=row["nameEn"], governorate=row["governorate"],
                              geographicRegion=meta["geographic_region"], localityType=meta["locality_type"],
                              historicalDistrict=meta["historical_district"], historicalStatus=meta["historical_status"],
                              verifiedOn=None, identitySource=qid, classificationSource=qid,
                              externalIds=[dict(provider="WIKIDATA", value=qid, source=qid)], photos=photos))
    result = dict(schemaVersion=1, title="Locality photographs — independent review", sources=list(sources.values()),
                  localities=localities)
    output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    (cache / "held.json").write_text(json.dumps(rejected, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"{len(localities)} localities, {sum(map(len, grouped.values()))} photographs, {len(rejected)} held")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("inventory", "snapshot", "checkpoint", "selections", "output", "cache"):
        parser.add_argument(name, type=Path)
    parser.add_argument("--retrieved-on", required=True)
    args = parser.parse_args()
    stage(read(args.inventory), read(args.snapshot), read(args.checkpoint), args.selections.read_text(encoding="utf-8-sig"),
          args.output, args.cache, args.retrieved_on)
