import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend, Rate } from 'k6/metrics';
import { BASE_URL, VILLAGE_IDS, randomItem, randomString, JSON_HEADERS } from './config.js';

/**
 * k6 Write-Heavy Load Testing Scenario for Qaryati Platform.
 * Simulates concurrent authenticated user sessions registering, authenticating,
 * and submitting new village knowledge contribution proposals (ADD_FACT) with traceable evidence.
 *
 * @author AliFoq
 */

const loginDuration = new Trend('login_duration', true);
const proposalDuration = new Trend('proposal_duration', true);
const authSuccessRate = new Rate('auth_success_rate');
const proposalSuccessRate = new Rate('proposal_success_rate');

export const options = {
    scenarios: {
        write_heavy_workload: {
            executor: 'ramping-vus',
            startVUs: 0,
            stages: [
                { duration: '10s', target: 10 },  // Ramp-up to 10 concurrent active contributors
                { duration: '30s', target: 25 },  // Sustained write load: 25 concurrent sessions
                { duration: '10s', target: 0 }    // Ramp-down
            ],
            gracefulRampDown: '5s'
        }
    },
    thresholds: {
        'http_req_failed': ['rate<0.02'],             // Under 2% failure rate under write contention
        'http_req_duration': ['p(95)<800', 'avg<300'], // 95% of write requests under 800ms
        'proposal_duration': ['p(95)<600'],           // 95% of proposal submissions under 600ms
        'auth_success_rate': ['rate>0.99'],           // Successful authentication rate
        'proposal_success_rate': ['rate>0.98']        // Successful proposal submission rate
    }
};

export default function () {
    // 1. Generate unique contributor credentials per VU iteration
    const uniqueSuffix = `${__VU}_${__ITER}_${Date.now()}`;
    const email = `contributor_${uniqueSuffix}@example.com`;
    const password = 'SecurePassword2026!';
    const displayName = `Contributor ${__VU}`;

    // 2. User Registration
    const registerPayload = JSON.stringify({
        email: email,
        password: password,
        displayName: displayName
    });

    const regRes = http.post(`${BASE_URL}/api/v1/auth/register`, registerPayload, { headers: JSON_HEADERS });
    const regOk = check(regRes, {
        'registration status is 201': (r) => r.status === 201
    });

    if (!regOk) {
        authSuccessRate.add(false);
        sleep(0.5);
        return;
    }

    // 3. User Login & Token Acquisition
    const loginPayload = JSON.stringify({
        email: email,
        password: password
    });

    const loginRes = http.post(`${BASE_URL}/api/v1/auth/login`, loginPayload, { headers: JSON_HEADERS });
    loginDuration.add(loginRes.timings.duration);

    const loginOk = check(loginRes, {
        'login status is 200': (r) => r.status === 200,
        'has access token': (r) => r.json('accessToken') !== undefined
    });

    authSuccessRate.add(loginOk);

    if (!loginOk) {
        sleep(0.5);
        return;
    }

    const token = loginRes.json('accessToken');
    const authHeaders = Object.assign({}, JSON_HEADERS, {
        'Authorization': `Bearer ${token}`
    });

    // 4. Verify Identity Profile
    const meRes = http.get(`${BASE_URL}/api/v1/auth/me`, { headers: authHeaders });
    check(meRes, {
        'auth/me status is 200': (r) => r.status === 200
    });

    // 5. Submit Fact Contribution Proposal (ADD_FACT)
    const targetVillageId = randomItem(VILLAGE_IDS);
    const factCategory = Math.random() > 0.5 ? 'AGRICULTURE' : 'FACILITY';

    let factDraft;
    if (factCategory === 'AGRICULTURE') {
        factDraft = {
            category: 'AGRICULTURE',
            itemName: `Olive Terraces Cultivation ${randomString(6)}`,
            description: 'Historical rain-fed olive orchards, ancient cistern irrigation, and traditional pressing.'
        };
    } else {
        factDraft = {
            category: 'FACILITY',
            facilityName: `Village Community Library ${randomString(6)}`,
            facilityType: 'EDUCATION',
            description: 'Local cultural and educational center preserving historical village manuscripts.'
        };
    }

    const proposalPayload = JSON.stringify({
        changeType: 'ADD_FACT',
        villageId: targetVillageId,
        fact: factDraft,
        evidence: {
            title: `Survey of Palestinian Cultural & Rural Heritage ${randomString(4)}`,
            url: `https://example.test/survey/${uniqueSuffix}`,
            note: 'Verified primary archival documentation assessed by community contributor.'
        }
    });

    const propRes = http.post(`${BASE_URL}/api/v1/edit-requests`, proposalPayload, { headers: authHeaders });
    proposalDuration.add(propRes.timings.duration);

    const propOk = check(propRes, {
        'proposal submission status is 201': (r) => r.status === 201,
        'has pending request ID': (r) => r.json('id') !== undefined
    });

    proposalSuccessRate.add(propOk);

    // 6. Review User's Submitted Proposals (Mine)
    const mineRes = http.get(`${BASE_URL}/api/v1/edit-requests/mine`, { headers: authHeaders });
    check(mineRes, {
        'mine requests status is 200': (r) => r.status === 200
    });

    // Contributor pace delay between operations (200ms - 500ms)
    sleep(Math.random() * 0.3 + 0.2);
}
