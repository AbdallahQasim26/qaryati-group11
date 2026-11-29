# Arabic and English interface

Arabic is the default. Every page loads the same two interface catalogs and the shared runtime before its page scripts. The language switch changes `html.lang` and `html.dir`, and stores `ar` or `en` under `qaryati.language` in localStorage. It leaves the document, URL, option values, form fields and map instance in place. Blocked storage leaves an in-memory preference for that page.

## Working with the catalogs

- `js/i18n-ar.js` and `js/i18n-en.js` have matching, namespaced keys. For new code prefer an explicit key such as `QaryatiI18n.t('shared.language')` and register a reactive render with `QaryatiI18n.bind(node, render)` when the result must change in place.
- Existing HTML and page scripts retain their Arabic source wording. The runtime binds catalogued text nodes and presentation attributes to those exact strings. Anchored templates cover dynamic labels such as pagination. Mutations handle new results and dialogs without replacing controls or reading input values. Avoid templates with generic placeholders on both ends unless the static wording or the placeholder types make the match specific.
- Add the same semantic key to both catalogs. Preserve the same placeholder names. `t(key, values, fallback)` interpolates with text, falls back to Arabic, then uses the supplied fallback or an empty string. `count(key, n)` uses locale plural rules and formatted numbers. Use `number` and `date` for new values. Existing Arabic number formatting uses Western digits.
- Mark sourced or user-written text with `QaryatiI18n.authored` before attaching it. The runtime preserves the text, supplies direction and language metadata, and labels Arabic originals in the English view. For language names and technical tokens, use `translate="no"`. Use `nameNode` for Arabic and English locality names supplied by the API.
- Use CSS logical properties for layout. Keep coordinates, artwork and map geometry in their original orientation. The shared stylesheet adjusts the language control and direction-specific breadcrumb styling. Forms use stable option values, and horizontal tab navigation uses the computed direction.

## Records and security

The approved V3 catalog contains 156 localities with both canonical name fields. Profiles, cards, search suggestions, the map and comparison reuse those values and stable IDs. Search continues to accept Arabic, English and indexed aliases in either interface language. The administrator data-quality response adds the nullable `nameEn` field from the same stored name column. Existing clients can continue to use `nameAr`.

History, name origins, descriptions, notes, landmarks, facilities, source metadata and photo captions are recorded in their source language. They have no general parallel-translation fields. The English view retains these records, with Arabic-original labels where applicable, and preserves names, evidence, licenses and citations. Editorial translation would require separately reviewed, source-linked translations before any schema work. This release requires no migration.

The released snapshot contains Arabic text in 40 location descriptions, all 68 history records, 11 landmark records, 8 agricultural records, 106 facility records and the captions or alternative text of 103 photographs. These counts describe the presence of Arabic content, including records that also contain identifiers, names or credits in other languages.

Authorization, session cookies, CSRF, evidence validation and publication still use the existing server rules. The frontend presents localized feedback for the existing HTTP statuses and known error cases. The preference carries no authority, and the API keeps stable roles, status identifiers and existing error contracts.

OpenFreeMap and MapLibre continue to use the existing geometry, filters, attribution and boundaries. The map requests `name:ar` or `name:en` for the selected language, with `name:latin` as an available-label fallback. Coverage depends on the attributes shipped with a tile. The active map updates label expressions without replacing the map or selected marker. [OpenMapTiles schema](https://openmaptiles.org/docs/schema/)

## Packaging and verification

All resources are under `src/main/resources/static` and use the existing same-origin CSS and JavaScript routes. Maven packages them into the JAR, and the existing Docker build includes the same resources. There is no runtime translation service or change to Render or Neon configuration.

Run `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests` after setting up the existing Playwright driver. It exercises Java and a disposable PostgreSQL database before launching the browser. The bilingual checks verify catalog keys, fallback, navigation, persistence, search, map and comparison selection, account permissions, contribution drafts and responsive overflow. Screenshots are emitted to `target/browser-results/design/i18n-*.png`. Set `QARYATI_BROWSER_REAL_TILES=1` to also exercise the live basemap when the test machine has network access and WebGL.

Verification on 2026-11-29 recorded 345 passing Java tests on isolated PostgreSQL and 140 passing Playwright checks. The live basemap check separately verified the change from Arabic to English label expressions while retaining the selected locality, map centre and zoom. An isolated run with the Render profile returned HTTP 200 for both catalogs, the runtime and its stylesheet. Maven packaged the resources into the JAR. Docker and the public Render service were outside the executed checks.
