import { createHash } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('../', import.meta.url));
const input = join(root, 'data/shared/public.json');
const bytes = readFileSync(input);
const { records } = JSON.parse(bytes);
const research = JSON.parse(readFileSync(join(root, 'docs/photography/research-evidence.json'), 'utf8'));
const screening = JSON.parse(readFileSync(join(root, 'docs/photography/archive-screening.json'), 'utf8'));
const output = join(root, 'target/photo-archive');
mkdirSync(output, { recursive: true });
const earlierAudit = join(root, 'target/profile-completeness-final.json');
const earlierCheckpoint = join(root, 'target/profile-evidence-checkpoint.json');
const previous = existsSync(earlierAudit) && existsSync(earlierCheckpoint) ? {
    profiles: JSON.parse(readFileSync(earlierAudit, 'utf8')).rows,
    checkpoint: JSON.parse(readFileSync(earlierCheckpoint, 'utf8'))
} : null;

const byType = Object.groupBy(records, record => record.entity);
const linked = type => Object.groupBy(byType[type].map(record => record.values), row => row.village_id);
const names = linked('village_names');
const metadata = linked('locality_metadata');
const external = linked('locality_external_ids');
const photos = linked('village_photos');
const villages = byType.villages;
const sources = new Map(byType.sources.map(row => [row.key, row.values]));
const boundary = Object.fromEntries(readFileSync(join(root, 'src/main/resources/locality-photo-context.properties'), 'utf8')
    .split(/\r?\n/).filter(line => /^[0-9a-f]{64}=/.test(line)).map(line => line.split('=')));
const defaultGaza = new Set(['Gaza', 'North Gaza', 'Deir al-Balah', 'Khan Yunis', 'Rafah']);
const defaultWestBank = new Set(['Jenin', 'Tubas', 'Tulkarm', 'Nablus', 'Qalqilya', 'Salfit',
    'Ramallah', 'Ramallah and Al-Bireh', 'Jericho', 'Jerusalem', 'Bethlehem', 'Hebron']);
const historical = ['British Mandate Palestine', 'Survey of Palestine', 'RAF aerial photography Palestine',
    'Ottoman Palestine photographs', 'Filistin', 'Kudüs', 'Gazze', 'Yafa', 'Akka', 'Nablus', 'Yıldız'];
const english = new Intl.Collator('en');
const assets = join(root, 'src/main/resources/static/images');
for (const asset of Object.keys(boundary)) {
    if (!byType.village_photos.some(row => row.values.asset_key === asset)) throw Error('Unknown photo policy key: ' + asset);
}

function km(a, b) {
    const rad = value => value * Math.PI / 180;
    const arc = Math.sin(rad(b.latitude - a.latitude) / 2) ** 2
        + Math.cos(rad(a.latitude)) * Math.cos(rad(b.latitude)) * Math.sin(rad(b.longitude - a.longitude) / 2) ** 2;
    return 6371 * 2 * Math.asin(Math.sqrt(Math.min(1, arc)));
}
const located = values => Number.isFinite(values.latitude) && Number.isFinite(values.longitude);
const date = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Hebron', dateStyle: 'short' });

const inventory = villages.map(({ key, values }) => {
    const meta = metadata[key][0];
    const entities = external[key] || [];
    const region = meta.geographic_region ?? (defaultGaza.has(values.governorate) ? 'GAZA_STRIP'
        : defaultWestBank.has(values.governorate) ? 'WEST_BANK'
            : entities.some(row => row.provider === 'WIKIDATA' && row.external_id === 'Q2915678') ? 'PALESTINE_1948' : null);
    if (!region) throw Error('Unknown region for ' + key);
    const { name_ar: ar, name_en: en, governorate, latitude, longitude } = values;
    const aliases = (names[key] || []).map(row => ({
        spelling: row.name, language: row.language_code, kind: row.name_kind, provenance: sources.get(row.source_id)?.url ?? null
    }));
    const gallery = (photos[key] || []).sort((a, b) => a.display_order - b.display_order).map(row => {
        const image = 'localities/' + row.asset_key;
        if (!existsSync(join(assets, image + '.jpg')) || !existsSync(join(assets, image + '-330.jpg'))) {
            throw Error('Missing packaged photo: ' + row.asset_key);
        }
        return {
            title: row.title, author: row.author, date: row.taken_when, captionOriginal: row.caption,
            image: image + '-330.jpg', archive: sources.get(row.source_id)?.publisher ?? null, archiveReference: null,
            source: sources.get(row.source_id)?.url ?? null, original: row.original_url,
            license: row.license, licenseUrl: row.license_url, verifiedOn: row.verified_on,
            context: boundary[row.asset_key] ?? null, kind: row.photo_kind, catalogOrder: row.display_order
        };
    });
    const builtIn = research.legacyCovers.find(row => row.locality === en);
    if (builtIn && !existsSync(join(assets, builtIn.image))) throw Error('Missing legacy photo: ' + en);
    const selectedCover = gallery.find(photo => !['CONFLICT_DOCUMENTATION','DOCUMENTARY_ONLY'].includes(photo.context)) ?? builtIn ?? null;
    const evidence = research.records.filter(row => row.locality === en);
    const screeningBatch = screening.batches.find(batch => batch.names.includes(en));
    const indexedSearch = screeningBatch ? {
        query: screeningBatch.queries[screeningBatch.names.indexOf(en)],
        source: 'docs/photography/archive-screening.json',
        date: screening.accessedOn
    } : null;
    const priorProfile = previous?.profiles.find(row => row.nameAr === ar && row.nameEn === en && row.geographicRegion === region);
    const priorFileRows = priorProfile ? previous.checkpoint[priorProfile.id]?.commons : null;
    const earlierCommonsLeads = Object.values(priorFileRows ?? {})
        .filter(row => row.descriptionurl?.startsWith('https://commons.wikimedia.org/wiki/File:'))
        .map(row => ({ title: row.title, source: row.descriptionurl, licenseHint: row.metadata?.LicenseShortName ?? null }));
    return {
        id: key, ar, en, region, governorate, district: meta.historical_district, type: meta.locality_type,
        historicalStatus: meta.historical_status, coordinates: located(values) ? [latitude, longitude] : null,
        nearby: located(values) ? villages.filter(row => row.key !== key && located(row.values))
            .map(row => ({ id: row.key, name: row.values.name_en, km: Math.round(km(values, row.values) * 10) / 10 }))
            .sort((a, b) => a.km - b.km).slice(0, 3) : [],
        aliases, externalIds: entities.map(row => ({ provider: row.provider, externalId: row.external_id })),
        termsPrepared: [...new Set([ar, en, ...aliases.map(row => row.spelling), meta.historical_district, governorate, ...historical].filter(Boolean))],
        archivesChecked: [...new Set(evidence.map(row => row.archive))],
        priority: region === 'GAZA_STRIP' || meta.historical_status === 'DEPOPULATED' || !selectedCover,
        gallery, selectedCover, evidence, indexedSearch, earlierCommonsLeads,
        status: selectedCover ? 'EXISTING_COVER' : gallery.length ? 'ARCHIVE_ONLY' : 'NO_REVIEWED_PHOTO',
        next: evidence.length ? 'Resolve each record’s next step and record an independent decision.' : 'Run locality-specific archive searches using verified aliases and district; log results.'
    };
}).sort((a, b) => english.compare(a.en ?? a.ar, b.en ?? b.ar));
for (const record of research.records) {
    if (!inventory.some(row => row.en === record.locality)) throw Error('Research record has an unknown locality: ' + record.locality);
}
const counts = {};
for (const [region, rows] of Object.entries(Object.groupBy(inventory, row => row.region))) {
    counts[region] = {
        localities: rows.length, depopulated: rows.filter(row => row.historicalStatus === 'DEPOPULATED').length,
        visualCovers: rows.filter(row => row.selectedCover).length,
        withCatalogPhotos: rows.filter(row => row.gallery.length).length,
        noVerifiedPhoto: rows.filter(row => !row.gallery.length && !row.selectedCover).length,
        archiveOnly: rows.filter(row => row.status === 'ARCHIVE_ONLY').length,
        archivedDefaultCovers: rows.filter(row => row.gallery.some(photo => photo.catalogOrder === 0 && photo.context === 'CONFLICT_DOCUMENTATION')).length,
        itemLevelResearch: rows.filter(row => row.evidence.length).length,
        indexedScreening: rows.filter(row => row.indexedSearch).length,
    };
}
const metadataOut = { baseline: createHash('sha256').update(bytes).digest('hex'), generated: date.format(new Date()),
    evidenceAccessedOn: research.accessedOn, earlierCheckpointAttached: previous !== null, counts };
writeFileSync(join(output, 'inventory.json'), JSON.stringify({ ...metadataOut, localities: inventory }, null, 2) + '\n');
const csv = field => '"' + String(field ?? '').replaceAll('"', '""') + '"';
const columns = ['id', 'ar', 'en', 'region', 'district', 'historicalStatus', 'status', 'archivesChecked'];
writeFileSync(join(output, 'inventory.csv'), '\uFEFF' + [columns, ...inventory.map(row => columns.map(key => row[key]))]
    .map(row => row.map(csv).join(',')).join('\r\n') + '\r\n');

const escape = value => String(value ?? '').replace(/[&<>"']/g, character => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
})[character]);
function card(row) {
    const photo = row.selectedCover;
    const image = photo && readFileSync(join(assets, photo.image)).toString('base64');
    return '<article>' + (image ? '<img src="data:image/jpeg;base64,' + image + '" alt="' + escape(photo.captionOriginal ?? row.ar) + '">'
        : '<div class="missing">لم تتوفر صورة غلاف موثّقة بعد</div>') + '<div class="caption"><strong>' + escape(row.ar)
        + '</strong><br><bdi>' + escape(row.en) + '</bdi>'
        + (photo ? '<br><a href="' + escape(photo.source) + '">' + escape(photo.archive) + '</a> · <bdi>'
            + escape(photo.date ?? 'تاريخ التصوير غير معروف') + '</bdi><br><small><bdi>'
            + escape(photo.author) + ' · ' + escape(photo.license) + '</bdi></small>' : '')
        + '</div></article>';
}
const sections = [];
for (let index = 0; index < inventory.length; index += 12) {
    sections.push('<section><h1>قريتي · صور التجمعات <bdi>' + (index + 1) + '–' + Math.min(index + 12, inventory.length)
        + '</bdi></h1><div class="grid">' + inventory.slice(index, index + 12).map(card).join('') + '</div></section>');
}
writeFileSync(join(output, 'contact-sheet.html'), '<!doctype html><html lang="ar" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>قريتي · صور التجمعات</title><style>'
    + 'body{margin:0;font:16px system-ui,sans-serif;color:#283c2d;background:#f5f0e6}section{padding:24px;break-after:page}h1{margin:0 0 12px}.grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px}'
    + 'article{background:#fffaf0;border:1px solid #ddd1b5;border-radius:8px;overflow:hidden}img,.missing{display:block;width:100%;aspect-ratio:4/3;object-fit:contain;background:#e8e3d1}'
    + '.missing{display:grid;place-items:center;text-align:center}.caption{padding:8px;overflow-wrap:anywhere}a{color:#283c2d}@media(max-width:700px){.grid{grid-template-columns:repeat(2,minmax(0,1fr))}}</style>'
    + sections.join('') + '</html>');
console.log(JSON.stringify(metadataOut, null, 2));
