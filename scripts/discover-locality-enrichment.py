"""Collect review evidence by stable ID. The checkpoint is never publishable input."""
import argparse
import json
from pathlib import Path
import time
from urllib.parse import urlencode
import importlib.util

spec = importlib.util.spec_from_file_location("discovery", Path(__file__).with_name("stage-locality-coverage.py"))
discovery = importlib.util.module_from_spec(spec)
spec.loader.exec_module(discovery)


def api(host, **query):
    result = discovery.fetch(f"https://{host}/w/api.php?" + urlencode(
        dict(format="json", formatversion=2, maxlag=5, **query)))
    if "error" in result:
        raise ValueError(result["error"].get("code", "MediaWiki API error"))
    return result


def collect(inventory, output, selected_files=None):
    work = json.loads(inventory.read_text(encoding="utf-8"))["rows"]
    progress = json.loads(output.read_text(encoding="utf-8")) if output.exists() else {}

    def save():
        partial = output.with_suffix(".tmp")
        partial.write_text(json.dumps(progress, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        partial.replace(output)

    def batches(rows, size):
        for start in range(0, len(rows), size):
            yield rows[start:start + size]

    for group in batches([row for row in work if "wikidata" not in progress.get(str(row["id"]), {})], 10):
        ids = [row["wikidata"] for row in group if row.get("wikidata")]
        found = api("www.wikidata.org", action="wbgetentities", ids="|".join(ids), props="info|claims|sitelinks",
                    sitefilter="enwiki|arwiki|commonswiki")["entities"] if ids else {}
        for row in group:
            entity = found.get(row.get("wikidata"), {})
            claims = entity.get("claims", {})
            item = progress.setdefault(str(row["id"]), {})
            item["wikidata"] = {"id": entity.get("id"), "revision": entity.get("lastrevid"), **{
                field: [entry["mainsnak"]["datavalue"]["value"] for entry in claims.get(code, [])
                        if entry["rank"] != "deprecated" and "datavalue" in entry["mainsnak"]]
                for field, code in {"images": "P18", "categories": "P373", "population": "P1082"}.items()},
                "articles": {key: value["title"] for key, value in entity.get("sitelinks", {}).items()}}
        save()
        time.sleep(.5)

    for language in ("ar", "en"):
        field = language + "wiki"
        candidates = [(item, item["wikidata"]["articles"].get(field)) for item in progress.values() if field not in item]
        for group in batches(candidates, 20):
            titles = sorted({title for _, title in group if title})
            pages = api(language + ".wikipedia.org", action="query", prop="pageimages", piprop="name",
                        pilicense="free", redirects=1, titles="|".join(titles)).get("query", {}) if titles else {}
            aliases = {entry["from"]: entry["to"] for key in ("normalized", "redirects") for entry in pages.get(key, [])}
            images = {page["title"]: page.get("pageimage") for page in pages.get("pages", [])}
            for item, title in group:
                item[field] = images.get(aliases.get(title, title))
            save()
            time.sleep(.5)

    references = {}
    for key, item in progress.items():
        filenames = item["wikidata"]["images"] + [item.get("arwiki"), item.get("enwiki")]
        filenames += (selected_files or {}).get(key, [])
        for filename in dict.fromkeys(name for name in filenames if name):
            title = "File:" + filename.replace("_", " ")
            if title not in item.get("commons", {}):
                references.setdefault(title, []).append(key)
    for group in batches(list(references), 12):
        query = api("commons.wikimedia.org", action="query", prop="imageinfo", titles="|".join(group),
                    iiprop="url|size|mime|sha1|extmetadata", redirects=1).get("query", {})
        names = {entry["from"]: entry["to"] for key in ("normalized", "redirects") for entry in query.get(key, [])}
        pages = {page["title"]: page for page in query.get("pages", [])}
        for title in group:
            page = pages.get(names.get(title, title), {})
            info = (page.get("imageinfo") or [{}])[0]
            metadata = info.pop("extmetadata", {})
            candidate = {"title": page.get("title"), "pageId": page.get("pageid"), **info, "metadata": {
                field: metadata[field]["value"] for field in ("Artist", "Credit", "ImageDescription", "LicenseShortName",
                "LicenseUrl", "UsageTerms", "Restrictions", "DateTimeOriginal", "Copyrighted", "Attribution")
                if field in metadata}}
            for key in references[title]:
                progress[key].setdefault("commons", {})[title] = candidate
        save()
        time.sleep(.5)
    # A bounded fallback gives the curator another discovery route for identities
    # that did not yield a directly linked reusable file.
    for item in progress.values():
        if "categoryCandidates" in item:
            continue
        has_rights_evidence = any(photo.get("metadata", {}).get("LicenseUrl")
                                  for photo in item.get("commons", {}).values())
        item["categoryCandidates"] = []
        for category in item["wikidata"]["categories"][:1] if not has_rights_evidence else []:
            result = api("commons.wikimedia.org", action="query", list="categorymembers",
                         cmtitle="Category:" + category, cmtype="file", cmlimit=12)
            item["categoryCandidates"] = [row["title"] for row in result.get("query", {}).get("categorymembers", [])]
            item["categoryContinuation"] = result.get("continue", {}).get("cmcontinue")
            time.sleep(.5)
        save()
    print(f"{len(progress)} localities, {sum(bool(item.get('commons')) for item in progress.values())} with file results")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inventory", type=Path)
    parser.add_argument("checkpoint", type=Path)
    parser.add_argument("--selected-files", type=Path,
                        help="JSON mapping locality IDs to curator-selected Commons filenames without File:")
    args = parser.parse_args()
    selected = json.loads(args.selected_files.read_text(encoding="utf-8-sig")) if args.selected_files else None
    collect(args.inventory, args.checkpoint, selected)
