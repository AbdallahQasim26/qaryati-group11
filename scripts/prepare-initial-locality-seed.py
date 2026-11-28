"""Assemble a review package or materialize an explicitly approved V1 locality seed."""
import argparse
from datetime import date
import hashlib
import json
from pathlib import Path


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def write_new(path, dataset):
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("x", encoding="utf-8", newline="\n") as output:
        json.dump(dataset, output, ensure_ascii=False, indent=2)
        output.write("\n")


def assemble(inputs, title):
    rows = {}
    sources = {}
    identifiers = {}
    for path in inputs:
        dataset = read(path)
        if dataset["schemaVersion"] != 1:
            raise ValueError("Only V1 locality batches can be combined")
        for source in dataset["sources"]:
            key = source["key"]
            if key in sources and sources[key] != source:
                raise ValueError(f"Conflicting source versions: {key}")
            sources[key] = source
        for row in dataset["localities"]:
            key = row["key"]
            if key in rows or row.get("verifiedOn") or (row.get("coordinates") or {}).get("verified"):
                raise ValueError(f"Repeated or already reviewed identity: {key}")
            for identifier in row["externalIds"]:
                external = (identifier["provider"], identifier["value"])
                if external in identifiers:
                    raise ValueError(f"Repeated provider identifier: {external}")
                identifiers[external] = key
            rows[key] = row
    return dict(schemaVersion=1,title=title,sources=list(sources.values()),localities=list(rows.values()))


def release(raw, approved_hash, reviewed_on):
    if hashlib.sha256(raw).hexdigest() != approved_hash:
        raise ValueError("The approved review-package SHA-256 does not match the file")
    if date.fromisoformat(reviewed_on) > date.today():
        raise ValueError("Verification date must not be in the future")
    dataset = json.loads(raw)
    if dataset["schemaVersion"] != 1:
        raise ValueError("Unsupported input version")
    for row in dataset["localities"]:
        coordinates = row.get("coordinates")
        if row.get("verifiedOn") or (coordinates and coordinates.get("verified")):
            raise ValueError("Expected an unapproved review package")
        row["verifiedOn"] = reviewed_on
        if coordinates:
            coordinates["verified"] = True
    return dataset


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    draft = commands.add_parser("assemble", help="Combine curator-selected review packages")
    draft.add_argument("--title", default="Qaryati initial geographic seed")
    draft.add_argument("--input", type=Path, nargs="+", required=True)
    approved = commands.add_parser("release", help="Finalize a package only after explicit approval of all included fields")
    approved.add_argument("--review", type=Path, required=True)
    approved.add_argument("--approved-review-sha256", required=True)
    approved.add_argument("--approved-on", required=True)
    for command in (draft, approved):
        command.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        if args.command == "assemble":
            result = assemble(args.input, args.title)
        else:
            result = release(args.review.read_bytes(), args.approved_review_sha256, args.approved_on)
        write_new(args.output, result)
        print(hashlib.sha256(args.output.read_bytes()).hexdigest())
    except (OSError, ValueError, KeyError) as error:
        parser.error(str(error))
