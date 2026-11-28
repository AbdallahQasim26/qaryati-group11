import {writeFile} from 'node:fs/promises';

const base = process.env.QARYATI_AUDIT_URL || 'http://localhost:8081';
const output = process.argv[2] || 'target/profile-completeness-before.json';

async function json(path) {
    const response = await fetch(new URL(path, base), {signal: AbortSignal.timeout(15000)});
    if (!response.ok) throw new Error(`${response.status} from ${path}`);
    return response.json();
}

const listing = await json('/api/v1/villages/map?limit=1000');
if (listing.truncated || listing.villages.length !== listing.total) throw new Error('Incomplete map inventory');
const regions = new Map();
for (const region of ['WEST_BANK', 'GAZA_STRIP', 'PALESTINE_1948']) {
    const page = await json('/api/v1/villages/map?' + new URLSearchParams({geographicRegion: region, limit: 1000}));
    if (page.truncated) throw new Error(`Truncated inventory for ${region}`);
    for (const row of page.villages) regions.set(row.id, region);
}
const measurePhotos = process.argv.includes('--photos');
const legacy = new Map([['Battir', 'battir-terraces.jpg'], ['Haris', 'haris-salfit.jpg']]);
const key = text => (text ?? '').normalize('NFKD').toLowerCase().replace(/[\p{M}\u0640]/gu, '').trim().replace(/\s+/g, ' ');

const rows = [];
for (let start = 0; start < listing.total; start += 5) {
    const page = listing.villages.slice(start, start + 5);
    rows.push(...await Promise.all(page.map(async item => {
        const profile = await json(`/api/v1/villages/${item.id}/profile`);
        if (profile.id !== item.id || profile.nameAr !== item.nameAr) throw new Error(`Profile mismatch for ${item.id}`);
        const counts = Object.fromEntries(['names', 'history', 'population', 'landmarks', 'agriculture', 'facilities', 'sources']
            .map(key => [key, Array.isArray(profile[key]) ? profile[key].length : 0]));
        const names = (profile.names ?? []).filter(name => name.nameKind !== 'CURRENT').map(name => key(name.name));
        const distinctNames = new Set(names.filter(name => name !== key(profile.nameAr) && name !== key(profile.nameEn)));
        let photos = [];
        if (measurePhotos) {
            photos = await json(`/api/v1/villages/${item.id}/photos`);
            for (const photo of photos) {
                if (photo.villageId !== profile.id) throw new Error(`Photo locality mismatch for ${item.id}`);
                for (const path of [photo.src, photo.thumbnail]) {
                    const response = await fetch(new URL(path, base), {signal: AbortSignal.timeout(15000)});
                    if (!response.ok || !response.headers.get('content-type')?.startsWith('image/jpeg'))
                        throw new Error(`Broken image response for ${path}`);
                    if (!(await response.arrayBuffer()).byteLength) throw new Error(`Empty image response for ${path}`);
                }
            }
        }
        return {id: profile.id, nameAr: profile.nameAr, nameEn: profile.nameEn, governorate: profile.governorate,
            geographicRegion: regions.get(profile.id) ?? null, historicalStatus: profile.historicalStatus,
            wikidata: profile.externalIds?.find(row => row.provider === 'WIKIDATA')?.value ?? null,
            pcbs: profile.externalIds?.find(row => row.provider === 'PCBS')?.value ?? null,
            localityType: profile.localityType, verifiedIdentity: Boolean(profile.verifiedOn),
            coordinates: item.locationSource?.verified === true,
            description: Boolean(profile.locationDescription), nameOrigin: Boolean(profile.nameOrigin),
            economy: Boolean(profile.economy?.length), boundary: 'requires live provider check',
            redundantNames: names.length - distinctNames.size,
            authenticCover: photos.some(photo => photo.displayOrder === 0) || legacy.has(profile.nameEn),
            approvedPhotos: photos.length,
            gallery: photos.length + (legacy.has(profile.nameEn) && !photos.some(photo => photo.displayOrder === 0) ? 1 : 0) > 1,
            archivalPhotos: photos.filter(photo => photo.photoKind === 'ARCHIVAL').length,
            ...counts};
    })));
}

const fields = ['description', 'nameOrigin', 'history', 'population', 'landmarks', 'agriculture',
    'economy', 'facilities', 'coordinates', 'sources', 'verifiedIdentity', 'authenticCover', 'gallery', 'archivalPhotos'];
const totals = Object.fromEntries(fields.map(field => [field, rows.filter(row => Boolean(row[field])).length]));
await writeFile(output, JSON.stringify({count: rows.length, totals, rows}, null, 2) + '\n', 'utf8');
console.log({count: rows.length, totals});
