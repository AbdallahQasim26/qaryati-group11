import assert from 'node:assert/strict';

// The shared runner verifies ownership of the disposable database first.
export async function academicApiChecks({base, check, runId, adminEmail, password, report = () => {}}) {
    await check('academic API contract from registration to independent publication', async () => {
        async function request(path, status, {method = 'GET', body, headers = {}} = {}) {
            const response = await fetch(base + '/api/v1' + path, {
                method, headers:{...(body ? {'Content-Type':'application/json'} : {}), ...headers},
                body:body ? JSON.stringify(body) : undefined
            });
            assert.equal(response.status, status, `${method} ${path}`);
            report(`${method} ${path} => ${response.status}`);
            return {data:status === 204 ? null : await response.json(), headers:response.headers};
        }
        const email = `academic-${runId}@example.test`;
        const {data:member} = await request('/auth/register', 201, {method:'POST',body:{email,password,displayName:'Academic verification'}});
        assert.equal(member.role, 'VISITOR');
        const {data:session, headers} = await request('/auth/login', 200, {method:'POST',body:{email,password}});
        assert.ok(/^[A-Za-z0-9_-]{43}$/.test(session.accessToken), 'Expected an opaque session token');
        const setCookie = headers.get('set-cookie');
        assert.ok(setCookie.includes('Path=/api') && setCookie.includes('HttpOnly') && setCookie.includes('SameSite=Strict'));
        const cookie = {Cookie:setCookie.split(';',1)[0]};
        const visitor = {Authorization:`Bearer ${session.accessToken}`};
        const {data:search} = await request('/villages/search?name=Battir&match=EXACT', 200);
        const villageId = search.villages.find(item => item.nameEn === 'Battir').id;
        const name = `Synthetic spelling ${runId}`;
        const proposal = {changeType:'ADD_FACT',villageId,fact:{category:'ALTERNATIVE_NAME',name,
            languageCode:'en',nameKind:'ALTERNATIVE'},evidence:{title:'Synthetic demonstration fixture',
            url:`https://example.test/academic/${runId}`,note:'Synthetic data confined to the disposable database.'}};
        await request('/edit-requests', 403, {method:'POST',body:proposal,headers:cookie});
        const {data:draft} = await request('/edit-requests', 201, {method:'POST',body:proposal,
            headers:{...cookie,Origin:base,'X-Qaryati-Request':'1'}});
        assert.equal(draft.status, 'PENDING');
        assert.ok(!(await request(`/villages/${villageId}/names`, 200)).data.some(item => item.name === name));
        const review = {decision:'APPROVED',comment:'Independent review of an isolated test fixture.'};
        await request(`/edit-requests/${draft.id}/review`, 403, {method:'POST',body:review,headers:visitor});
        const {data:admin} = await request('/auth/login', 200, {method:'POST',body:{email:adminEmail,password}});
        const administrator = {Authorization:`Bearer ${admin.accessToken}`};
        const {data:promoted} = await request(`/admin/users/${member.id}/role`, 200, {method:'PATCH',
            body:{role:'VERIFIER',reason:'Demonstrate independent review',expectedVersion:0},headers:administrator});
        assert.equal(promoted.role, 'VERIFIER');
        await request('/auth/me', 401, {headers:visitor});
        const {data:verifierSession} = await request('/auth/login', 200, {method:'POST',body:{email,password}});
        const verifier = {Authorization:`Bearer ${verifierSession.accessToken}`};
        const {data:selfReview} = await request(`/edit-requests/${draft.id}/review`, 403,
            {method:'POST',body:review,headers:verifier});
        assert.equal(selfReview.detail, 'You cannot review your own request');
        await request(`/edit-requests/${draft.id}/review`, 400,
            {method:'POST',body:{decision:'APPROVED',comment:' '},headers:administrator});
        await request(`/edit-requests/${draft.id}/review`, 200, {method:'POST',body:review,headers:administrator});
        await request(`/edit-requests/${draft.id}/review`, 409, {method:'POST',body:review,headers:administrator});
        const published = (await request(`/villages/${villageId}/names`, 200)).data.find(item => item.name === name);
        assert.ok(published && published.sourceUrl === proposal.evidence.url);
        const {data:fact} = await request(`/villages/${villageId}/facts/ALTERNATIVE_NAME/${published.id}`, 200);
        assert.equal(fact.recordId, published.id);
        await request('/auth/logout', 204, {method:'POST',headers:verifier});
        await request('/auth/me', 401, {headers:verifier});
    });
}
