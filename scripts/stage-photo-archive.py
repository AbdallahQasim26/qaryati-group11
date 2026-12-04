"""Prepare an independent review package and its local JPEGs without publishing any data."""
import argparse
import hashlib
import json
from collections import defaultdict
from pathlib import Path
import runpy
import subprocess
from urllib.parse import urlencode, urlsplit
from urllib.request import Request, urlopen


ROOT = Path(__file__).resolve().parents[1]
PUBLISHED = ROOT / "data/shared/public.json"
COMMONS = runpy.run_path(str(ROOT / "scripts/prepare-photo-enrichment.py"))
USER_AGENT = "Qaryati-locality-research/1.0 (https://github.com/AbdallahQasim26/qaryati-group11)"


def read(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def write(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")


def fetch(url, hosts, limit):
    if urlsplit(url).scheme != "https" or urlsplit(url).hostname not in hosts:
        raise ValueError("Unexpected download source")
    with urlopen(Request(url, headers={"User-Agent": USER_AGENT}), timeout=20) as response:
        if urlsplit(response.url).hostname not in hosts or urlsplit(response.url).scheme != "https":
            raise ValueError("Unexpected download redirect")
        data = response.read(limit + 1)
        if len(data) > limit:
            raise ValueError("Download exceeds size limit")
        return data


def metadata(entries, out):
    titles = ["File:" + entry["file"] for entry in entries if "file" in entry]
    if not titles:
        return {}
    cache = out / "commons.json"
    if not cache.exists():
        query = urlencode(dict(action="query", prop="imageinfo", iiprop="url|mime|extmetadata",
                               iiextmetadatafilter="Artist|LicenseShortName|LicenseUrl|Restrictions|DateTimeOriginal|GPSLatitude|GPSLongitude",
                               titles="|".join(titles), format="json"))
        cache.write_bytes(fetch("https://commons.wikimedia.org/w/api.php?" + query, {"commons.wikimedia.org"}, 2_000_000))
    return {page["title"]: page for page in read(cache)["query"]["pages"].values()}


def commons_photo(entry, pages, cache):
    page = pages["File:" + entry["file"]]
    record = page["imageinfo"][0]
    meta = {key: value["value"] for key, value in record["extmetadata"].items()}
    license_name = meta["LicenseShortName"]
    path = COMMONS["LICENSES"][license_name]
    license_url = "https://creativecommons.org" + path
    declared = urlsplit(meta["LicenseUrl"])
    if declared.scheme != "https" or declared.hostname != "creativecommons.org" or declared.path.rstrip("/") != path.rstrip("/"):
        raise ValueError("Commons license path does not match the displayed license")
    creator = COMMONS["plain"](meta["Artist"])
    if not creator or meta.get("Restrictions", "").strip() or record["mime"] != "image/jpeg":
        raise ValueError("Commons author, restrictions, or format requires another review")
    original = record["url"].split("?")[0]
    page_url = record["descriptionurl"]
    if urlsplit(page_url).hostname != "commons.wikimedia.org":
        raise ValueError("Incorrect Commons catalog URL")
    return dict(title=entry["file"], author=creator, catalog=page_url, originalUrl=original,
                license=license_name, licenseUrl=license_url, publisher="Wikimedia Commons", kind="DOCUMENTARY",
                sourceKey=f"commons-{page['pageid']}"), COMMONS["download"](original, 960, cache), COMMONS["download"](original, 330, cache)


def archive_photo(entry, cache, ffmpeg):
    identifier, accession = entry["id"], entry["accession"]
    if entry["archive"] == "LoC":
        catalog = entry.get("catalog", f"https://www.loc.gov/pictures/item/{identifier}/")
        original = f"https://cdn.loc.gov/service/pnp/matpc/{accession[:3]}00/{accession}v.jpg"
        hosts = {"cdn.loc.gov", "tile.loc.gov"}
        right, rights_url = "No known restrictions (LoC)", "https://hdl.loc.gov/loc.pnp/res.258.mats"
        publisher, reference = "Library of Congress", "LC-DIG-matpc-" + accession
    elif entry["archive"] == "AWM":
        catalog = f"https://www.awm.gov.au/collection/{identifier}"
        original = f"https://s3-ap-southeast-2.amazonaws.com/awm-media/collection/{accession}/screen/{entry['screen']}.JPG"
        hosts = {"s3-ap-southeast-2.amazonaws.com"}
        right, rights_url = "Public domain (AWM)", "https://www.awm.gov.au/about/organisation/corporate/copyright"
        publisher, reference = "Australian War Memorial", accession
    else:
        raise ValueError("Unknown institutional collection")
    input_path = cache / (str(identifier) + ".jpg")
    if not input_path.exists():
        prior = ROOT / "target/photo-archive" / (reference + ".jpg")
        data = prior.read_bytes() if entry["archive"] == "LoC" and prior.exists() else fetch(original, hosts, 12_000_000)
        if not data.startswith(b"\xff\xd8\xff"):
            raise ValueError("The institutional derivative is not JPEG")
        input_path.write_bytes(data)

    def derivative(size):
        output = cache / f"{identifier}-{size}.jpg"
        if not output.exists():
            subprocess.run([ffmpeg, "-v", "error", "-nostdin", "-i", str(input_path),
                            "-frames:v", "1", "-vf", f"scale='min({size},iw)':-1",
                            "-map_metadata", "-1", "-q:v", "3", "-y", str(output)], check=True)
        return output.read_bytes()

    return dict(title=f"{entry['title']} [{reference}]", author=entry["creator"], catalog=catalog, originalUrl=original,
                license=right, licenseUrl=rights_url, publisher=publisher, kind="ARCHIVAL",
                sourceKey=f"{entry['archive'].lower()}-{identifier}"), derivative(960), derivative(330)


def main(selection, out, ffmpeg, day, prior_review=None, review_title=None):
    out.mkdir(parents=True, exist_ok=True)
    cache, assets = out / "downloads", out / "assets"
    cache.mkdir(exist_ok=True)
    assets.mkdir(exist_ok=True)
    entries = read(selection)
    pages = metadata(entries, out)
    rows = read(PUBLISHED)["records"]
    index = {row["key"]: row for row in rows}
    records = defaultdict(list)
    for row in rows:
        records[row["entity"]].append(row)
    source_metadata = {row["values"]["source_id"]: row["values"] for row in records["source_metadata"]}
    localities, sources, staged, held = {}, {}, [], []
    prior = {row["key"]: row["photos"] for row in read(prior_review)["localities"]} if prior_review else {}
    original_urls = {row["values"]["original_url"] for row in records["village_photos"]}
    original_urls.update(photo["originalUrl"] for photos in prior.values() for photo in photos)

    def citation(key):
        values = index[key]["values"]
        meta = source_metadata.get(key, {})
        sources.setdefault(key, dict(key=key, title=values["title"], publisher=values["publisher"],
                                    url=values["url"], retrievedOn=meta.get("retrieved_on", day),
                                    license=meta.get("license", "See source")))
        return key

    for entry in entries:
        village, = [row for row in records["villages"] if row["values"]["name_en"] == entry["locality"]]
        key, values = village["key"], village["values"]
        try:
            info, full, thumb = (commons_photo(entry, pages, cache) if "file" in entry
                                 else archive_photo(entry, cache, ffmpeg))
        except (OSError, KeyError, ValueError, subprocess.CalledProcessError) as error:
            held.append(dict(locality=entry["locality"], title=entry.get("title", entry.get("file")), reason=str(error)))
            continue
        if prior_review and info["originalUrl"] in original_urls:
            held.append(dict(locality=entry["locality"], title=info["title"], reason="Already present in the catalog or previous review"))
            continue
        original_urls.add(info["originalUrl"])
        if key not in localities:
            meta, = [row["values"] for row in records["locality_metadata"] if row["values"]["village_id"] == key]
            external = [row["values"] for row in records["locality_external_ids"] if row["values"]["village_id"] == key]
            localities[key] = dict(key=key, nameAr=values["name_ar"], nameEn=values["name_en"], governorate=values["governorate"],
                                   geographicRegion=meta["geographic_region"], localityType=meta["locality_type"],
                                   historicalDistrict=meta["historical_district"], historicalStatus=meta["historical_status"],
                                   verifiedOn=None, identitySource=citation(meta["identity_source_id"]),
                                   classificationSource=citation(meta["classification_source_id"]),
                                   externalIds=[dict(provider=row["provider"], value=row["external_id"],
                                                     source=citation(row["source_id"])) for row in external], photos=[])
        baseline_orders = [row["values"]["display_order"] for row in records["village_photos"] if row["values"]["village_id"] == key]
        baseline_orders.extend(photo["displayOrder"] for photo in prior.get(key, ()))
        pos = max(baseline_orders, default=-1) + 1 + len(localities[key]["photos"])
        digest, thumb_hash = map(lambda asset: hashlib.sha256(asset).hexdigest(), (full, thumb))
        (assets / f"{digest}.jpg").write_bytes(full)
        (assets / f"{digest}-330.jpg").write_bytes(thumb)
        sources[info["sourceKey"]] = dict(key=info["sourceKey"], title=info["title"], publisher=info["publisher"],
                                          url=info["catalog"], retrievedOn=day, license=info["license"])
        photo = dict(assetKey=digest, title=info["title"], author=info["author"], originalUrl=info["originalUrl"],
                     license=info["license"], licenseUrl=info["licenseUrl"], altText=entry["ar"], caption=entry["ar"],
                     takenWhen=entry["date"], photoKind=info["kind"], displayOrder=pos, source=info["sourceKey"])
        localities[key]["photos"].append(photo)
        staged.append(dict(localityKey=key, locality=entry["locality"], arabic=values["name_ar"], context=entry["context"],
                           catalog=info["catalog"], evidence=entry["evidence"], fullSha256=digest,
                           thumbnailSha256=thumb_hash, photo=photo))

    package = out / "phase2.review.json"
    write(package, dict(schemaVersion=1, title=review_title or "Qaryati historical photography phase 2 — independent review",
                        sources=list(sources.values()), localities=list(localities.values())))
    write(out / "phase2-manifest.json", dict(retrievedOn=day, reviewSha256=hashlib.sha256(package.read_bytes()).hexdigest(),
                                            staged=staged, held=held))
    print(f"{len(staged)} photographs for {len(localities)} localities; {len(held)} held")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--selection", type=Path, default=ROOT / "docs/photography/phase2-selection.json")
    parser.add_argument("--output", type=Path, default=ROOT / "target/photo-phase2")
    parser.add_argument("--ffmpeg", required=True)
    parser.add_argument("--retrieved-on", required=True)
    parser.add_argument("--after-review", type=Path, help="Reserve gallery positions already allocated by another pending review")
    parser.add_argument("--review-title", help="Label a review whose scope or cover policy changed")
    args = parser.parse_args()
    if not args.output.resolve().is_relative_to(ROOT / "target"):
        parser.error("Draft assets must remain inside target/")
    main(args.selection, args.output, args.ffmpeg, args.retrieved_on, args.after_review, args.review_title)
