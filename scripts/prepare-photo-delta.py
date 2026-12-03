"""Build an incremental V3 photo release from an explicitly approved review package."""

import argparse
import hashlib
import json
import shutil
import uuid
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
NAMESPACE = uuid.UUID("9afe55a1-d9e8-4caf-997f-b700e505b524")
PHOTO_FIELDS = {
    "assetKey": "asset_key", "title": "title", "author": "author", "originalUrl": "original_url",
    "licenseUrl": "license_url", "license": "license", "altText": "alt_text", "caption": "caption",
    "takenWhen": "taken_when", "photoKind": "photo_kind", "displayOrder": "display_order",
}


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def read(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def write(path, value):
    with path.open("x", encoding="utf-8", newline="\n") as output:
        json.dump(value, output, ensure_ascii=False, indent=2)
        output.write("\n")


def row(entity, identity, values):
    return dict(entity=entity, key=str(uuid.uuid5(NAMESPACE, f"{entity}:{identity}")), values=values, ancestors=[])


def prepare(args):
    package_hash = digest(args.review)
    review, approval, manifest = map(read, (args.review, args.approval, args.manifest))
    if approval.get("reviewSha256") != package_hash or manifest.get("reviewSha256") != package_hash:
        raise ValueError("Review and approval checksums must match the exact package")
    if digest(args.manifest) != args.manifest_sha256:
        raise ValueError("The image manifest must match the separately recorded review checksum")
    for field in ("reviewer", "role"):
        if not isinstance(approval.get(field), str) or not approval[field].strip():
            raise ValueError("An actual, identified reviewer and role are required")
    decision = date.fromisoformat(approval["decidedOn"])
    if decision < date.fromisoformat(manifest["retrievedOn"]) or decision > date.today():
        raise ValueError("The decision date must follow collection and cannot be in the future")
    choices = approval["acceptedAssetKeys"]
    if not isinstance(choices, list) or not choices or len(choices) != len(set(choices)):
        raise ValueError("Supply a nonempty list of individually approved asset keys")
    sources = {source["key"]: source for source in review["sources"]}
    photos = {photo["assetKey"]: (locality, photo)
              for locality in review["localities"] for photo in locality["photos"]}
    staged = {item["fullSha256"]: item for item in manifest["staged"]}
    if not set(choices) <= photos.keys() & staged.keys():
        raise ValueError("An approved asset is absent from the reviewed package or manifest")
    catalog = read(args.baseline)
    if catalog["schemaVersion"] != 3 or catalog["kind"] != "qaryati-public":
        raise ValueError("An existing V3 catalog is required for stable locality anchors")
    villages = {item["key"]: item for item in catalog["records"] if item["entity"] == "villages"}
    citations = {item["values"]["url"]: item for item in catalog["records"] if item["entity"] == "sources"}
    rows, assets = {}, []
    for key in sorted(choices):
        locality, photo = photos[key]
        item = staged[key]
        if item["localityKey"] != locality["key"] or item["photo"] != photo:
            raise ValueError("Manifest differs from reviewed locality or photo")
        for name, expected in ((f"{key}.jpg", key), (f"{key}-330.jpg", item["thumbnailSha256"])):
            path = args.assets / name
            if digest(path) != expected:
                raise ValueError(f"Asset checksum mismatch: {name}")
            assets.append(path)
        anchor = villages[locality["key"]]
        if (anchor["values"]["name_ar"], anchor["values"]["name_en"]) != (locality["nameAr"], locality["nameEn"]):
            raise ValueError("Reviewed locality anchor differs from the catalog")
        rows[anchor["key"]] = anchor
        source = sources[photo["source"]]
        citation = citations.get(source["url"])
        if citation is None:
            citation = row("sources", source["url"], dict(title=source["title"], publisher=source["publisher"],
                           url=source["url"], published_year=None))
            metadata = row("source_metadata", source["url"], dict(source_id=citation["key"],
                           retrieved_on=source["retrievedOn"], license=source["license"]))
            rows[metadata["key"]] = metadata
        rows[citation["key"]] = citation
        values = {column: photo[field] for field, column in PHOTO_FIELDS.items()}
        values.update(village_id=anchor["key"], source_id=citation["key"], verified_on=decision.isoformat())
        record = row("village_photos", photo["originalUrl"], values)
        if record["key"] in rows:
            raise ValueError("Duplicate approved original URL")
        rows[record["key"]] = record

    args.output.mkdir(parents=True, exist_ok=False)
    delta = args.output / "photo-delta.v3.json"
    write(delta, dict(schemaVersion=3, kind="qaryati-public", records=sorted(
        rows.values(), key=lambda record: (record["entity"], record["key"]))))
    destination = args.output / "assets"
    destination.mkdir()
    for path in assets:
        shutil.copyfile(path, destination / path.name)
    write(args.output / "release-receipt.json", dict(reviewSha256=package_hash,
          approvalSha256=digest(args.approval), deltaSha256=digest(delta), approvedPhotos=len(choices),
          affectedLocalities=sum(record["entity"] == "villages" for record in rows.values())))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("review", "approval", "manifest", "assets", "output"):
        parser.add_argument(f"--{option}", type=Path, required=True)
    parser.add_argument("--manifest-sha256", required=True)
    parser.add_argument("--baseline", type=Path, default=ROOT / "data/shared/public.json")
    options = parser.parse_args()
    try:
        prepare(options)
    except (OSError, ValueError, KeyError, TypeError) as error:
        parser.exit(1, f"Photo release blocked: {error}\n")
