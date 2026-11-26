import http from 'k6/http';
import { check, sleep } from 'k6';

const base = __ENV.BASE_URL;
const size = Number(__ENV.FIXTURE_SIZE);
if (!/^http:\/\/127\.0\.0\.1:\d+$/.test(base || '') || ![1000, 10000].includes(size)) {
    throw new Error('Run from the isolated BackendBenchmark with a known synthetic dataset.');
}

export const options = {
    scenarios: {
        search: {
            executor: 'ramping-vus', startVUs: 0,
            stages: [{ duration: '4s', target: 50 }, { duration: '15s', target: 50 }, { duration: '3s', target: 0 }],
            gracefulRampDown: '3s'
        }
    },
    thresholds: {
        checks: ['rate==1'], http_req_failed: ['rate==0'],
        // A tagged check both exports statistics for each workload and asserts its result shape.
        'checks{name:contains}': ['rate==1'], 'checks{name:exact-alias}': ['rate==1'],
        'checks{name:prefix}': ['rate==1'], 'checks{name:broad-page}': ['rate==1'],
        'http_req_duration{name:contains}': [], 'http_req_duration{name:exact-alias}': [],
        'http_req_duration{name:prefix}': [], 'http_req_duration{name:broad-page}': []
    }
};

const queries = [
    ['contains', 'fixture-000042&size=20', 1],
    ['exact-alias', 'Synthetic%20alias%20fixture-000042&match=EXACT&size=20', 1],
    ['prefix', 'Synthetic%20benchmark%20fixture-00004&match=PREFIX&size=20', 10],
    ['broad-page', 'benchmark&governorate=Synthetic%20benchmark%20region&size=20&page=5&sortBy=nameEn&direction=DESC', size]
];

export function setup() {
    for (const [name, query, total] of queries) {
        const response = http.get(`${base}/api/v1/villages/search?name=${query}`);
        if (response.status !== 200 || response.json('totalElements') !== total) {
            throw new Error(`${name} fixture check: HTTP ${response.status}, expected ${total}, got ${response.json('totalElements')}`);
        }
    }
}

export default function () {
    const [name, query, total] = queries[(__VU + __ITER) % queries.length];
    const response = http.get(`${base}/api/v1/villages/search?name=${query}`, { tags: { name } });
    check(response, {
        'search returns expected page': r => r.status === 200 && r.json('totalElements') === total
            && r.json('villages').length === Math.min(total, 20)
    }, { name });
    sleep(0.2);
}
