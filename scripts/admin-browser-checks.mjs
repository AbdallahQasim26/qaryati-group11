import assert from 'node:assert/strict';
import {openSection} from './tab-browser-checks.mjs';

/** Admin UI uses real cookies, CSRF and owned PostgreSQL; all accounts/data are synthetic. */
export async function adminChecks({base,api,newPage,check,until,audit,password,adminEmail,runId}) {
    const root=await api('/api/v1/auth/login','POST',{email:adminEmail,password});
    const email='dashboard-'+runId+'@example.test';
    const member=await api('/api/v1/auth/register','POST',{email,displayName:'مساهم لوحة الإدارة '+runId,password});
    const session=await api('/api/v1/auth/login','POST',{email,password});
    const page=await newPage();
    async function login(view,address) {
        await view.goto(base+'/review.html');await view.locator('#loginForm [name=email]').fill(address);
        await view.locator('#loginForm [name=password]').fill(password);await view.locator('#loginForm button[type=submit]').click();
        await view.locator('#loginForm').waitFor({state:'hidden'});
    }
    async function users() {
        await openSection(page,'users');
        await page.locator('#userQuery').fill(email);await page.locator('#userSort').selectOption('displayName');
        await page.locator('#usersFilter button').click();
        const row=page.locator(`[data-user-id="${member.id}"]`);await row.waitFor();return row;
    }
    async function contributions(status='PENDING') {
        await openSection(page,'contributions');
        await page.locator('#requestStatus').selectOption(status);await page.locator('#requestContributor').fill(String(member.id));
        await page.locator('#contributionsFilter button').click();
    }
    let request;
    try {
        await check('admin dashboard uses database totals and privileged navigation',async()=>{
            await login(page,adminEmail);await page.locator('#siteNav').getByRole('link',{name:'الإدارة',exact:true}).click();
            await page.locator('#adminSection').waitFor({state:'visible'});await page.locator('#adminStats .admin-stat').first().waitFor();
            const totals=await api('/api/v1/admin/overview','GET',undefined,root.accessToken);
            const values=await page.locator('#adminStats strong').allTextContents();
            assert.deepEqual(values.map(v=>Number(v.replaceAll(',',''))),[totals.users,totals.activeUsers,totals.localities,totals.contributions,totals.pending,totals.approved,totals.rejected,totals.moderationDecisions]);
            assert.deepEqual(await page.locator('#adminTrend tbody th').allTextContents(),totals.dailyActivity.map(day=>day.date));
            const counts=await page.locator('#adminTrend td span:first-child').allTextContents();
            assert.deepEqual(counts.map(v=>Number(v.replaceAll(',',''))),totals.dailyActivity.flatMap(day=>[day.submitted,day.approved,day.rejected]));
            await page.locator('#trendDays').selectOption('30');
            await until(async()=>await page.locator('#adminTrend tbody tr').count()===30,'30-day trend rendered');
            await api('/api/v1/auth/register','POST',{email:'overview-'+runId+'@example.test',displayName:'Overview fixture',password});
            await page.evaluate(()=>document.dispatchEvent(new Event('visibilitychange')));
            await until(async()=>Number((await page.locator('#adminStats strong').first().textContent()).replaceAll(',',''))===totals.users+1,'Overview refreshed after another account registered');
            assert.equal(await page.locator('.admin-nav a').count(),5);
            assert.equal(await page.locator('#siteNav a[href="/admin.html"]').getAttribute('data-nav-page'),'admin');
            assert.equal(await page.locator('#siteNav a[href="/admin.html"]').getAttribute('aria-current'),'page');
        });
        await check('admin dashboard searches users and records role changes',async()=>{
            const row=await users();assert.equal(await page.locator('#adminUsers .admin-row').count(),1);
            await row.locator('select').selectOption('EDITOR');await row.locator('textarea').fill('Synthetic dashboard role review '+runId);
            const saved=page.waitForResponse(r=>r.url().endsWith(`/users/${member.id}/role`)&&r.request().method()==='PATCH');
            await row.getByRole('button',{name:'حفظ الدور'}).click();await page.locator('.confirm-accept').click();assert.equal((await saved).status(),200);
            await until(async()=>(await page.locator(`[data-user-id="${member.id}"] select`).inputValue())==='EDITOR','Role rendered after saving');
            await openSection(page,'activity');await page.locator('#auditQuery').fill('Synthetic dashboard role review '+runId);await page.locator('#auditFilter button').click();
            await until(async()=>(await page.locator('#adminAudit').textContent()).includes('Synthetic dashboard role review '+runId),'Role audit shown');
        });
        await check('admin dashboard deactivates and reactivates without restoring sessions',async()=>{
            let row=await users();await row.locator('textarea').fill('Synthetic dashboard deactivation '+runId);
            let saved=page.waitForResponse(r=>r.url().endsWith(`/users/${member.id}/active`)&&r.request().method()==='PATCH');
            await row.getByRole('button',{name:'تعطيل الحساب'}).click();await page.locator('.confirm-accept').click();assert.equal((await saved).status(),200);
            await page.locator(`[data-user-id="${member.id}"]`).getByRole('button',{name:'تفعيل الحساب'}).waitFor();
            const denied=await fetch(base+'/api/v1/auth/me',{headers:{Authorization:'Bearer '+session.accessToken}});assert.equal(denied.status,401);
            row=page.locator(`[data-user-id="${member.id}"]`);await row.locator('textarea').fill('Synthetic dashboard reactivation '+runId);
            saved=page.waitForResponse(r=>r.url().endsWith(`/users/${member.id}/active`)&&r.request().method()==='PATCH');
            await row.getByRole('button',{name:'تفعيل الحساب'}).click();await page.locator('.confirm-accept').click();assert.equal((await saved).status(),200);
            await page.locator(`[data-user-id="${member.id}"]`).getByRole('button',{name:'تعطيل الحساب'}).waitFor();
            const stillDenied=await fetch(base+'/api/v1/auth/me',{headers:{Authorization:'Bearer '+session.accessToken}});assert.equal(stillDenied.status,401);
        });
        await check('admin dashboard examines evidence and publishes through independent review',async()=>{
            const fresh=await api('/api/v1/auth/login','POST',{email,password});
            request=await api('/api/v1/edit-requests','POST',{changeType:'ADD_FACT',villageId:1,
                fact:{category:'HISTORY',eventYear:2001,title:'Synthetic dashboard event '+runId,description:'Synthetic claim assessed for the correct locality'},
                evidence:{title:'Synthetic dashboard evidence',url:'https://example.test/dashboard/'+runId,note:'Synthetic dashboard page 7: independent evidence for this event.'}},fresh.accessToken);
            await contributions();const row=page.locator(`[data-request-id="${request.id}"]`);await row.waitFor();
            await row.getByRole('button',{name:'فحص المساهمة والأدلة'}).click();await row.locator('table').waitFor();
            assert.ok((await row.textContent()).includes('Synthetic dashboard page 7'));assert.equal(await row.locator('a[target=_blank]').count(),1);
            await row.getByRole('button',{name:'موافقة ونشر'}).click();assert.equal(await page.locator('.confirm-accept').count(),0);
            await row.locator('textarea').fill('Synthetic dashboard independent approval '+runId);
            const saved=page.waitForResponse(r=>r.url().endsWith(`/edit-requests/${request.id}/review`)&&r.request().method()==='POST');
            await row.getByRole('button',{name:'موافقة ونشر'}).click();await page.locator('.confirm-accept').click();assert.equal((await saved).status(),200);
            await contributions('APPROVED');await page.locator(`[data-request-id="${request.id}"]`).waitFor();
            const published=await api('/api/v1/villages/1/profile');assert.ok(JSON.stringify(published).includes('Synthetic dashboard event '+runId));
        });
        await check('admin dashboard blocks self-review and renders quality and audit filters',async()=>{
            const own=await api('/api/v1/edit-requests','POST',{changeType:'CREATE',draft:{nameAr:'Synthetic own dashboard '+runId,governorate:'Synthetic'}},root.accessToken);
            await page.locator('#requestStatus').selectOption('PENDING');await page.locator('#requestContributor').fill(String(root.user.id));
            await page.locator('#contributionQuery').fill('Synthetic own dashboard '+runId);
            await page.locator('#contributionSort').selectOption('id');await page.locator('#contributionsFilter button').click();
            const row=page.locator(`[data-request-id="${own.id}"]`);await row.waitFor();await row.getByRole('button',{name:'فحص المساهمة والأدلة'}).click();
            await until(async()=>(await row.textContent()).includes('لا يمكنك مراجعة مساهمتك الشخصية'),'Self-review blocked in UI');
            assert.equal(await row.getByRole('button',{name:'موافقة ونشر'}).count(),0);
            await openSection(page,'quality');await page.locator('#qualityIssue').selectOption('MISSING_EVIDENCE');await page.locator('#qualityFilter button').click();
            await until(async()=>await page.locator('#qualityPager button').count()===2,'Quality pagination available');
            await openSection(page,'activity');await page.locator('#auditAction').selectOption('APPROVED');
            await page.locator('#auditTargetType').selectOption('CONTRIBUTION');await page.locator('#auditTargetId').fill(String(request.id));
            await page.locator('#auditSort').selectOption('occurredAt');
            await page.locator('#auditQuery').fill('Synthetic dashboard independent approval '+runId);await page.locator('#auditFilter button').click();
            await until(async()=>(await page.locator('#adminAudit').textContent()).includes('Synthetic dashboard independent approval '+runId),'Approval audit displayed');
            assert.equal(await page.locator('#adminAudit .admin-row').count(),1);
        });
        await check('admin dashboard is responsive and accessible',async()=>{
            await audit(page,'/admin.html#users','admin-dashboard',()=>page.locator('#adminUsers .admin-row').first().waitFor());
        });
        await check('admin dashboard conceals private content from ordinary accounts',async()=>{
            const visitor=await newPage();try {
                await login(visitor,email);await visitor.goto(base+'/admin.html');
                await until(async()=>(await visitor.locator('#adminNotice').textContent()).includes('متاحة للمسؤولين فقط'),'Admin access notice');
                assert.equal(await visitor.locator('#adminSection').isVisible(),false);assert.equal(await visitor.locator('#adminUsers .admin-row').count(),0);
                assert.equal(await visitor.locator('#siteNav a[href="/admin.html"]').count(),0);
            }finally{await visitor.context().close();}
        });
    }finally{await page.context().close();}
}
