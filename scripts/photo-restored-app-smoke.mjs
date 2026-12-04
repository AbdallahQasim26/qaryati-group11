import {createHash, randomBytes} from 'node:crypto';
import {spawn, spawnSync} from 'node:child_process';
import {once} from 'node:events';
import {openSync, closeSync} from 'node:fs';
import {createServer} from 'node:net';
import {join, resolve} from 'node:path';
import {setTimeout as wait} from 'node:timers/promises';
import {deflateSync, crc32} from 'node:zlib';

const [port, database, role, dataPath, postgresBin, jar] = process.argv.slice(2);
const run = database?.match(/^photo_restore_([a-f0-9]{32})$/)?.[1];
const pgPassword = process.env.QARYATI_RESTORE_PASSWORD;
function require(condition, message) { if (!condition) throw Error(message); }
require(run && role === 'restore_'+run && process.env.QARYATI_RESTORE_USER === role
    && /^\d{1,5}$/.test(port) && pgPassword?.length >= 32, 'Unrecognized isolated target');
require(resolve(dataPath).endsWith(join('isolated-restore-'+run,'data')), 'Unrecognized isolated directory');
const pgEnv = Object.fromEntries(Object.entries(process.env).filter(([key])=>!key.startsWith('PG')));
pgEnv.PGPASSWORD = pgPassword;
const psql = (sql) => {
    const result=spawnSync(join(postgresBin,'psql.exe'),['-X','-w','-h','127.0.0.1','-p',port,'-U',role,
        '-d',database,'-At','-v','ON_ERROR_STOP=1','-c',sql],{env:pgEnv,encoding:'utf8',windowsHide:true,timeout:10000});
    require(result.status === 0,'Isolated application fixture SQL failed');
    return result.stdout.trim();
};
require(resolve(psql('SHOW data_directory')) === resolve(dataPath) && psql('SHOW server_version_num') === '180007',
    'Isolated app test database identity mismatch');
const listener=createServer();
listener.listen(0,'127.0.0.1');
await once(listener,'listening');
const appPort=listener.address().port;
await new Promise((done)=>listener.close(done));
const base='http://127.0.0.1:'+appPort;
const jdbc='jdbc:postgresql://127.0.0.1:'+port+'/'+database;
const env=Object.fromEntries(Object.entries(process.env)
    .filter(([key])=>!key.startsWith('SPRING_')&&!['JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS'].includes(key)));
Object.assign(env,{DB_URL:jdbc,DB_USER:role,DB_PASSWORD:pgPassword});
let child, exited;
async function stop() {
    if (child && child.exitCode === null && child.signalCode === null) {
        child.kill();
        await exited;
    }
}
async function start() {
    const log=openSync(join(resolve(dataPath,'..'),'application.log'),'a');
    try {
        child=spawn('java',['-jar',jar,'--server.address=127.0.0.1','--server.port='+appPort,
            '--app.bootstrap.enabled=false','--spring.profiles.active=default','--debug=false',
            '--qaryati.external.wikidata-url=http://127.0.0.1:1/disabled','--logging.level.root=WARN'],
            {windowsHide:true,env,stdio:['ignore',log,log]});
        exited=once(child,'exit');
    } finally { closeSync(log); }
    for(let attempt=0;attempt<160;attempt++){
        require(child.exitCode===null,'Packaged application exited (see private local log)');
        const response=await fetch(base+'/actuator/health').catch(()=>null);
        if(response?.ok) return;
        await wait(250);
    }
    throw Error('Packaged application did not become healthy');
}
async function request(path,status,{method='GET',data,session}={}) {
    const headers={};
    if(session) Object.assign(headers,{Cookie:session,Origin:base,'X-Qaryati-Request':'1'});
    if(data && !(data instanceof FormData)) headers['Content-Type']='application/json';
    const response=await fetch(base+path,{method,headers,body:data instanceof FormData?data:data?JSON.stringify(data):undefined});
    require(response.status===status,method+' '+path.replace(/[a-f0-9-]{36}/g,'{fixture}')+
        ' expected HTTP '+status+', received '+response.status);
    return response;
}
const api='/api/v1';
function syntheticPng(shade=0x65) {
    const width = 900, height = 450;
    const header = Buffer.alloc(13);
    header.writeUInt32BE(width,0);
    header.writeUInt32BE(height,4);
    header.set([8,2],8);
    const chunk = (type, data) => {
        const bytes = Buffer.concat([Buffer.from(type),data]);
        const length = Buffer.alloc(4), checksum = Buffer.alloc(4);
        length.writeUInt32BE(data.length);
        checksum.writeUInt32BE(crc32(bytes));
        return Buffer.concat([length,bytes,checksum]);
    };
    const rows = Buffer.alloc((width*3+1)*height);
    for(let y=0;y<height;y++) rows.fill(shade,y*(width*3+1)+1,(y+1)*(width*3+1));
    return Buffer.concat([Buffer.from('89504e470d0a1a0a','hex'),chunk('IHDR',header),
        chunk('IDAT',deflateSync(rows)),chunk('IEND',Buffer.alloc(0))]);
}
async function account(name,admin=false){
    const email='offline_'+name+'_'+run+'@example.test';
    const password=randomBytes(28).toString('base64url');
    const record=await (await request(api+'/auth/register',201,{method:'POST',
        data:{email,password,displayName:'Offline test '+name}})).json();
    require(Number.isSafeInteger(record.id)&&record.id>0,'Unexpected fixture ID');
    if(admin) require(psql("UPDATE app_users SET role='ADMIN' WHERE id="+record.id+" AND email='"+email+"' RETURNING id")
        .split(/\r?\n/,1)[0] === String(record.id),'Failed to set the isolated reviewer role');
    const response=await request(api+'/auth/login',200,{method:'POST',data:{email,password}});
    const cookie=response.headers.get('set-cookie')?.split(';',1)[0];
    require(cookie,'Missing HttpOnly session cookie');
    return cookie;
}
try {
    await start();
    await request('/identity.html',200);
    await request('/photos.html',200);
    const catalog=await (await request(api+'/villages',200)).json();
    const covers=new Set();
    for(let offset=0;offset<catalog.length;offset+=30) {
        const ids=catalog.slice(offset,offset+30).map(locality=>locality.id);
        const matching=await (await request(api+'/villages/photo-covers?ids='+ids.join(','),200)).json();
        for(const cover of matching) {
            require(ids.includes(cover.villageId)&&cover.coverEligible&&cover.primaryCover,
                'Catalog returned an invalid primary cover');
            covers.add(cover.villageId);
        }
    }
    console.log('Approved baseline covers: '+covers.size+'/'+catalog.length+' localities.');
    const author=await account('author',true);
    const reviewer=await account('reviewer',true);
    const locality=await (await request(api+'/villages/search?name=Battir&match=EXACT',200)).json();
    const village=locality.villages.find(place=>place.nameEn==='Battir')?.id;
    require(Number.isSafeInteger(village)&&village>0,'Expected a restored Battir record');
    const profile={displayName:'Offline identity fixture',username:'offline_'+run.slice(0,12),avatar:'GOLD',cover:'IVORY',
        preferredLanguage:'ar',connections:[village],publicProfile:false,publicMembership:false};
    await request(api+'/community/identity',204,{method:'PUT',data:profile,session:author});
    const identity=await (await request(api+'/community/identity',200,{session:author})).json();
    require(identity.username===profile.username&&identity.public_profile===false
        && identity.connections.some(connection=>connection.id===village),'Private identity or locality link was not saved');
    await request(api+'/community/profiles/'+identity.public_id,404);
    await request(api+'/community/identity',204,{method:'PUT',session:author,data:{...profile,publicProfile:true}});
    const shown=await (await request(api+'/community/profiles/'+identity.public_id,200)).json();
    require(shown.username===profile.username&&!Object.hasOwn(shown,'email'),'Public identity fields incorrect');
    console.log('Application: personal identity privacy, opt-in and heritage association verified.');
    const metadata={titleAr:'صورة اختبار محلية',titleEn:'Offline fixture',
        captionAr:'صورة اصطناعية في بيئة معزولة',captionEn:'Isolated synthetic fixture',photographer:'Synthetic fixture',
        context:'MODERN_LOCALITY',rights:'OWN_WORK',license:'CC_BY_4'};
    const submissions=api+'/photo-submissions?villageId='+village;
    const uploadForm=(bytes, extra)=> {
        const form=new FormData();
        form.append('metadata',new Blob([JSON.stringify(metadata)],{type:'application/json'}));
        form.append('image',new Blob([bytes],{type:'image/png'}),'offline.png');
        if(extra) form.append('padding',new Blob([Buffer.alloc(extra)]),'padding.bin');
        return form;
    };
    const submit=(session,status,bytes,extra)=>request(submissions,status,
        {method:'POST',data:uploadForm(bytes,extra),session});
    const upload=await (await submit(author,201,syntheticPng())).json();
    const image=api+'/villages/photo-assets/'+upload.id+'/full.jpg';
    await request(image,404);
    const approval={approved:true,verified:true,coverEligible:true,reason:'Offline application rehearsal'};
    const decision=api+'/admin/photos/'+upload.id+'/decision';
    await request(decision,403,{method:'POST',data:approval,session:author});
    await request(decision,204,{method:'POST',data:approval,session:reviewer});
    await request(api+'/admin/photos/localities/'+village+'/action',204,{method:'POST',session:reviewer,
        data:{action:'COVER',managedId:upload.id,reason:'Offline cover fixture'}});
    const covered=await (await request(api+'/villages/photo-covers?ids='+village,200)).json();
    require(covered[0]?.photoId===upload.id,'The chosen photo did not appear as the cover');
    const digest=async () => createHash('sha256').update(Buffer.from(await (await request(image,200)).arrayBuffer())).digest('hex');
    const before=await digest();
    await stop();
    await start();
    require(await digest()===before,'Image changed after restarting the application');
    const after=await (await request(api+'/villages/photo-covers?ids='+village,200)).json();
    require(after[0]?.photoId===upload.id,'Cover disappeared after restart');
    console.log('Application: upload, photo privacy, independent review, chosen cover and image persistence verified.');

    await submit(author,400,Buffer.from('unsupported-format'));
    await submit(author,413,Buffer.alloc(4_000_001));
    await submit(author,413,Buffer.alloc(3_999_999),200_000);
    const authorInfo=await (await request(api+'/auth/me',200,{session:author})).json();
    require(Number.isSafeInteger(authorInfo.id)&&authorInfo.id>0&&/^[a-f0-9-]{36}$/.test(upload.id),
        'Unexpected synthetic fixture reference');
    const fixture=() => psql("SELECT count(*) FROM locality_photo_submissions WHERE contributor_id="+authorInfo.id);
    const insertQuotaRows=(howMany,status,age)=>psql(`
        INSERT INTO locality_photo_submissions (village_id,asset_key,contributor_id,status,metadata,created_at)
        SELECT village_id,asset_key,contributor_id,'${status}',metadata,now()-interval '${age}'
        FROM locality_photo_submissions CROSS JOIN generate_series(1,${howMany})
        WHERE id='${upload.id}' AND contributor_id=${authorInfo.id}`);
    require(fixture()==='1','Synthetic author quota fixture is not isolated');
    for (const shade of [0x66,0x67,0x68]) await submit(author,201,syntheticPng(shade));
    await submit(author,429,syntheticPng(0x69));
    psql("UPDATE locality_photo_submissions SET status='WITHDRAWN',created_at=now()-interval '2 days' WHERE contributor_id="
        +authorInfo.id+" AND status='PENDING'");
    insertQuotaRows(4,'WITHDRAWN','1 minute');
    await submit(author,429,syntheticPng(0x69));
    psql("UPDATE locality_photo_submissions SET created_at=now()-interval '2 days' WHERE contributor_id="+authorInfo.id);
    insertQuotaRows(32,'WITHDRAWN','2 days');
    require(fixture()==='40','Synthetic author total quota fixture is incomplete');
    await submit(author,429,syntheticPng(0x69));
    psql(`
        INSERT INTO locality_photo_assets (asset_key,full_jpeg,thumbnail_jpeg)
        SELECT md5(i::text)||md5((i+1000)::text),decode(repeat('00',1048576),'hex'),decode('00000000','hex')
        FROM generate_series(1,192) g(i)`);
    await submit(reviewer,507,syntheticPng(0x69));
    console.log('Application: format, individual/request byte limits, account quotas and 192 MiB storage cap rejected invalid uploads.');
} catch(error) {
    console.error('Isolated application check failed: '+error.message);
    process.exitCode=1;
} finally { await stop(); }
