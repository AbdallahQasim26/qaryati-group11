import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend, Rate } from 'k6/metrics';
import { BASE_URL, SEARCH_TERMS, VILLAGE_IDS, GOVERNORATES, randomItem, randomInt, JSON_HEADERS } from './config.js';

/**
 * k6 Read-Heavy Load Testing Scenario for Qaryati Platform.
 * Simulates concurrent users performing village searches, profile lookups,
 * interactive map fetches, and directory pagination.
 *
 * @author AliFoq
 */

const searchDuration = new Trend('search_duration', true);
const profileDuration = new Trend('profile_duration', true);
const mapDuration = new Trend('map_duration', true);
const correlationHeaderRate = new Rate('correlation_header_present');

export const options = {
    scenarios: {
        read_heavy_workload: {
            executor: 'ramping-vus',
            startVUs: 0,
            stages: [
                { duration: '10s', target: 20 },  // Ramp-up to 20 concurrent users
                { duration: '30s', target: 50 },  // Peak load: 50 concurrent users
                { duration: '10s', target: 0 }    // Graceful ramp-down
            ],
            gracefulRampDown: '5s'
        }
    },
    thresholds: {
        'http_req_failed': ['rate<0.01'],             // Less than 1% failed requests
        'http_req_duration': ['p(95)<500', 'avg<200'], // 95% of requests under 500ms, average under 200ms
        'search_duration': ['p(95)<400'],             // 95% of searches under 400ms
        'correlation_header_present': ['rate>0.99']    // Correlation ID header verified
    }
};

export default function () {
    const roll = Math.random();

    if (roll < 0.50) {
        // 50% Arabic Substring Search (exercising database text queries and indexing)
        const term = randomItem(SEARCH_TERMS);
        const governorate = Math.random() > 0.5 ? randomItem(GOVERNORATES) : '';
        let url = `${BASE_URL}/api/v1/villages/search?name=${encodeURIComponent(term)}&match=CONTAINS&size=20`;
        if (governorate) {
            url += `&governorate=${encodeURIComponent(governorate)}`;
        }

        const res = http.get(url, { headers: JSON_HEADERS });
        searchDuration.add(res.timings.duration);

        const ok = check(res, {
            'search status is 200': (r) => r.status === 200,
            'search returns JSON': (r) => r.headers['Content-Type'] && r.headers['Content-Type'].includes('json')
        });

        const hasCorrelation = Boolean(res.headers['X-Correlation-Id'] || res.headers['X-Correlation-ID']);
        correlationHeaderRate.add(hasCorrelation);

    } else if (roll < 0.75) {
        // 25% Village Profile Lookups
        const villageId = randomItem(VILLAGE_IDS);
        const url = `${BASE_URL}/api/v1/villages/${villageId}/profile`;
        const res = http.get(url, { headers: JSON_HEADERS });
        profileDuration.add(res.timings.duration);

        check(res, {
            'profile status is 200 or 404': (r) => r.status === 200 || r.status === 404
        });

        const hasCorrelation = Boolean(res.headers['X-Correlation-Id'] || res.headers['X-Correlation-ID']);
        correlationHeaderRate.add(hasCorrelation);

    } else if (roll < 0.90) {
        // 15% Directory Paged Browsing with Sorting
        const page = randomInt(0, 3);
        const url = `${BASE_URL}/api/v1/villages/search?page=${page}&size=20&sortBy=nameAr&direction=ASC`;
        const res = http.get(url, { headers: JSON_HEADERS });

        check(res, {
            'directory page status is 200': (r) => r.status === 200
        });

    } else {
        // 10% Interactive Map Data & Public Statistics Overview
        const mapUrl = `${BASE_URL}/api/v1/villages/map`;
        const res = http.get(mapUrl, { headers: JSON_HEADERS });
        mapDuration.add(res.timings.duration);

        check(res, {
            'map status is 200': (r) => r.status === 200
        });
    }

    // Realistic user think time between actions (100ms - 400ms)
    sleep(Math.random() * 0.3 + 0.1);
}
