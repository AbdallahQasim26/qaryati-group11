(() => {
    'use strict';
    const byId = id => document.getElementById(id);
    const panel = byId('communityPanel');
    const status = byId('communityStatus');
    const nav = byId('communityNav');
    const dialog = byId('communityDialog');
    const route = new URLSearchParams(location.search);
    const identityPage = document.body.dataset.page === 'identity';
    const publicProfile = identityPage && route.get('profile');
    const rawVillage = route.get('village');
    const village = /^[1-9][0-9]{0,15}$/.test(rawVillage || '') ? Number(rawVillage) : null;
    const base = '/api/v1/community';
    const message = key => QaryatiMessagesAr['community.' + key];
    const signedIn = () => Boolean(Qaryati.auth.snapshot().user);
    const make = (tag, text, css) => {
        const item = document.createElement(tag);
        if (text) item.textContent = text;
        if (css) item.className = css;
        return item;
    };
    function label(tag, key, css) {
        const item = make(tag,'',css);
        const text = document.createTextNode('');
        item.append(text);
        QaryatiI18n.bind(text, () => { text.data = QaryatiI18n.t('community.'+key); });
        return item;
    }
    const written = (tag, text) => QaryatiI18n.authored(make(tag, text, 'community-authored'), {label:false});
    const link = (key, url, css) => {
        const a = label('a', key, css);
        a.href = url;
        return a;
    };
    const button = (key, action, css = 'outline') => {
        const control = label('button', key, css);
        control.type = 'button';
        control.addEventListener('click', () => { void act(action); });
        return control;
    };
    const name = (tag, row) => QaryatiI18n.nameNode(make(tag), {nameAr:row.name_ar, nameEn:row.name_en});
    const accountTabs = ['identity','activity','joined','myMemories','favoritePlaces','achievements','settings'];
    const localityTabs = ['all','memories','questions','ambassadors'];
    const inboxTabs = ['conversations','contacts'];
    const categories = ['HISTORY','TRADITIONS','HERITAGE','AGRICULTURE','PHOTOGRAPHS','LANDMARKS','ORAL_HISTORY','OTHER'];
    const reasons = ['SPAM','HARASSMENT','INAPPROPRIATE','PRIVACY','MISLEADING','OTHER'];
    const legacy = route.get('tab');
    const inbox = !identityPage && (route.get('view') === 'messages' || inboxTabs.includes(legacy));
    const notificationsPage = !identityPage && (route.get('view') === 'notifications' || legacy === 'notifications');
    let tab = identityPage ? accountTabs.includes(legacy) ? legacy : 'identity'
        : inbox ? legacy === 'contacts' ? 'contacts' : 'conversations'
        : notificationsPage ? 'notifications' : village ? localityTabs.includes(legacy) ? legacy : 'all' : 'discover';
    let page = 0, sequence = 0, headerSequence = 0, started = false;
    let term = route.get('name') || '', region = route.get('region') || '', initialVillage;
    let privateSession = Qaryati.auth.snapshot().user?.id;
    if (!identityPage && ['settings','joined','blocks'].includes(legacy)) {
        location.replace('/identity.html?tab='+(legacy==='joined'?'joined':'settings')+(legacy==='blocks'?'#blockedAccounts':''));
        return;
    }

    function notice(key) { status.textContent = message(key) || ''; }
    async function act(callback) {
        try { await callback(); }
        catch (error) {
            const key = ({401:'signInRequired',403:'forbidden',404:'unavailable',409:'conflict',429:'limited',400:'invalid'})[error.status] || 'failed';
            const target = dialog.open ? byId('communityDialogStatus') : status;
            target.textContent = message(key);
            target.focus();
        }
    }
    async function request(endpoint, method = 'GET', body, prefix = base) {
        const res = await fetch(prefix + endpoint, {method, cache:'no-store', credentials:'same-origin',
            signal:AbortSignal.timeout(12000),
            headers:{Accept:'application/json',...Qaryati.auth.csrfHeaders,...(body ? {'Content-Type':'application/json'} : {})},
            body:body ? JSON.stringify(body) : undefined});
        if (!res.ok) throw Object.assign(new Error('Community request failed'), {status:res.status});
        return res.status === 204 ? null : res.json();
    }
    const pageQuery = (index = page) => 'page=' + index + '&size=12';
    function tabs() {
        nav.replaceChildren();
        const keys = publicProfile ? [] : identityPage && signedIn() ? accountTabs : inbox && signedIn() ? inboxTabs
            : village && !inbox && !notificationsPage ? localityTabs : [];
        for (const key of keys) {
            const title = ({all:'overview',memories:'placeMemories',ambassadors:'people'})[key] || key;
            const choice = button(title, () => switchTab(key));
            if (key === tab) choice.setAttribute('aria-current','page');
            nav.append(choice);
        }
        nav.hidden = !keys.length;
    }
    function switchTab(key) {
        tab = key;
        page = 0;
        route.set('tab',key);
        history.replaceState(null,'',location.pathname+'?'+route);
        return render().then(() => nav.querySelector('[aria-current]')?.focus({preventScroll:true}));
    }
    function pager(items, root, advance, index = page) {
        if (!index && items.length < 12) return;
        const row = make('div', '', 'community-actions');
        if (index) row.append(button('previous',() => advance(index-1)));
        if (items.length === 12) row.append(button('next',() => advance(index+1)));
        root.append(row);
    }
    const mainPager = (items, root) => pager(items,root,next => {page=next; return render();});
    function controls(root, ...buttons) {
        const row = make('div', '', 'community-actions');
        row.append(...buttons);
        root.append(row);
        return row;
    }
    function field(form, key, specs = {}) {
        const wrap = label('label', key, specs.check ? 'community-check' : '');
        const control = make(specs.options ? 'select' : specs.area ? 'textarea' : 'input');
        control.name = key;
        if (specs.options) for (const opt of specs.options) {
            const item = label('option',opt);
            item.value = opt;
            control.append(item);
        }
        if (specs.check) {
            control.type = 'checkbox';
            control.checked = Boolean(specs.value);
        } else {
            if (specs.type) control.type = specs.type;
            if (specs.max) control.maxLength = specs.max;
            if (specs.required) control.required = true;
            if (specs.autocomplete) control.autocomplete = specs.autocomplete;
            if (specs.pattern) control.pattern = specs.pattern;
            control.value = specs.value ?? control.value;
            control.dir = 'auto';
        }
        wrap.append(control);
        form.append(wrap);
        return control;
    }
    function formAt(root, key, submit) {
        const form = make('form','','community-form');
        const save = label('button',key);
        save.type = 'submit';
        form.addEventListener('submit', event => {
            event.preventDefault();
            save.disabled = true;
            void act(async () => {
                try { await submit(new FormData(form)); }
                finally { save.disabled = false; }
            });
        });
        root.append(form);
        return {form, save};
    }
    function modal(key, fill) {
        const heading = label('h2',key);
        heading.id = 'communityDialogTitle';
        dialog.setAttribute('aria-labelledby',heading.id);
        dialog.replaceChildren(heading);
        fill(dialog);
        const feedback = make('p','','community-status');
        feedback.id = 'communityDialogStatus';
        feedback.setAttribute('role','alert');
        feedback.tabIndex = -1;
        dialog.append(feedback);
        dialog.append(button('close',()=>dialog.close()));
        dialog.showModal();
    }
    function onSaved(refresh = render) {
        if (dialog.open) dialog.close();
        document.dispatchEvent(new Event('qaryati:unread'));
        return refresh().then(() => notice('saved'));
    }
    async function discover(root) {
        const search = formAt(root,'search',data => {
            term = String(data.get('searchLocalities'));
            region = String(data.get('region') || '');
            page=0;
            route.set('name',term);
            if(region) route.set('region',region); else route.delete('region');
            history.replaceState(null,'',location.pathname+'?'+route);
            return render();
        });
        search.form.classList.add('community-discovery-filters');
        field(search.form,'searchLocalities',{type:'search',max:180,value:term});
        const regionField=field(search.form,'region',{options:['allRegions','WEST_BANK','GAZA_STRIP','PALESTINE_1948']});
        regionField.options[0].value='';
        regionField.value=region;
        regionField.addEventListener('change',()=>search.form.requestSubmit());
        search.form.append(search.save);
        const query = new URLSearchParams({name:term,region,joined:tab==='joined',page,size:12});
        const rows = await request('/localities?'+query);
        const covers = rows.length ? await request('/photo-covers?ids='+rows.map(row=>row.id).join(','),'GET',null,'/api/v1/villages').catch(()=>[]) : [];
        const grid = make('div','','community-grid');
        if (!rows.length) root.append(label('p','empty'));
        for (const row of rows) {
            const card = make('article','','community-card');
            const cover = covers.find(item=>item.villageId===row.id)
                || Qaryati.localityPhoto({nameAr:row.name_ar,nameEn:row.name_en,governorate:row.governorate});
            if (cover) card.append(photo(cover));
            else card.append(photoPlaceholder());
            card.append(name('h2',row),classification(row));
            const title = link('openCommunity','/community.html?village='+row.id,'btn outline');
            card.append(title);
            grid.append(card);
        }
        root.append(grid);
        mainPager(rows,root);
    }
    const photoPlaceholder = () => label('p','noPhoto','community-photo-placeholder');
    function classification(row) {
        const info = make('p','','community-meta');
        if (row.geographic_region) info.append(label('span',row.geographic_region));
        if (row.governorate) info.append(info.childNodes.length ? ' · ' : '', make('span',Qaryati.governorateLabel(row.governorate)));
        return info;
    }
    function photo(cover) {
        const image = make('img');
        image.src = cover.thumbnail || cover.src;
        image.alt = cover.alt;
        image.setAttribute('data-i18n-original-alt', '');
        image.loading = 'lazy';
        const figure = make('figure');
        const credit = make('figcaption');
        appendPhotoCredit(credit, cover);
        figure.append(image,credit);
        image.onerror = () => figure.replaceWith(photoPlaceholder());
        return figure;
    }
    function appendPhotoCredit(container, cover) {
        const context = Qaryati.photoContextLabel(cover);
        if (context) container.append(make('span', context), ' · ');
        if (cover.takenWhen) container.append(make('bdi', cover.takenWhen), ' · ');
        container.append(Qaryati.sourceNode(cover.attribution,cover.creditUrl,''), ' · ',
            Qaryati.sourceNode(cover.license,cover.licenseUrl,''));
    }
    async function villageHeader() {
        const generation=++headerSequence;
        const row = await request('/localities/'+village);
        if(generation!==headerSequence) return;
        initialVillage = row;
        const header = byId('communityHeader');
        header.style.removeProperty('--community-cover');
        header.replaceChildren(link('discover','/community.html','community-back'),name('h1',row),classification(row));
        const count = make('p',QaryatiI18n.number(row.members));
        count.append(' ',label('span','members'));
        const elements = controls(header,link('localityProfile','/village.html?id='+village,'btn'));
        if (signedIn()) elements.append(button(row.joined?'leave':'join',async () => {
            await request('/localities/'+village+'/membership',row.joined?'DELETE':'PUT');
            await villageHeader();
            await onSaved();
        }));
        if(row.members>0) header.append(count);
        if(!signedIn()) elements.append(link('signInRequired','/review.html?mode=login#accountSection','btn outline'));
        const covers = await request('/photo-covers?ids='+village,'GET',null,'/api/v1/villages').catch(()=>[]);
        if(generation!==headerSequence) return;
        const cover = covers[0];
        const verifiedCover=cover || Qaryati.localityPhoto({nameAr:row.name_ar,nameEn:row.name_en,governorate:row.governorate});
        if (verifiedCover && /^\/images\/[\w./-]+$/.test(verifiedCover.src)) {
            header.style.setProperty('--community-cover','url("'+verifiedCover.src+'")');
            const credit= make('div','','community-cover-credit');
            appendPhotoCredit(credit, verifiedCover);
            header.append(credit);
        } else header.append(label('p','noPhoto','community-hero-placeholder'));
    }
    function setPost(row) {
        modal(row?'edit':'createPost',root => {
            const {form,save} = formAt(root,'save',async data => {
                await request(row?'/posts/'+row.id:'/localities/'+village+'/posts',row?'PUT':'POST',Object.fromEntries(data));
                await onSaved();
            });
            const kind = field(form,'kind',{options:['MEMORY','QUESTION'],value:row?.kind || (tab==='questions'?'QUESTION':'MEMORY')});
            if (row) kind.disabled = true;
            form.addEventListener('formdata',event=>event.formData.set('kind',kind.value));
            field(form,'category',{options:categories,value:row?.category});
            field(form,'title',{required:true,max:160,value:row?.title});
            field(form,'body',{area:true,required:true,max:6000,value:row?.body});
            field(form,'source',{max:500,value:row?.source});
            form.append(save);
        });
    }
    function report(kind,id,refresh=render) {
        modal('report',root => {
            const {form,save} = formAt(root,'send', async data => {
                await request('/reports','POST',{kind,target:id,reason:data.get('reason')});
                await onSaved(refresh);
            });
            field(form,'reason',{options:reasons});
            form.append(save);
        });
    }
    function remove(endpoint,refresh=render) {
        modal('confirmRemove',root => root.append(button('remove',async () => {
            await request(endpoint,'DELETE');
            await onSaved(refresh);
        })));
    }
    function documentation(id,locality,reply=false) {
        return link('document','/review.html?village='+locality+'&communityContent='+id+(reply?'&communityReply=true':'')+'#editorSection','btn outline');
    }
    async function feed(root) {
        const kind = tab==='questions'?'QUESTION':tab==='memories'?'MEMORY':'';
        const query = new URLSearchParams({page,size:12});
        if (kind) query.set('kind',kind);
        if (village) query.set('village',village);
        const rows = await request('/posts?'+query);
        if (tab==='memories' && village && !page) {
            const approved=await request('/'+village+'/photos','GET',null,'/api/v1/villages').catch(()=>[]);
            if(approved.length) {
                root.append(label('h2','localityArchive'));
                const photos=make('div','','community-grid');
                for(const image of approved.slice(0,3)) {
                    const card=make('article','','community-card');
                    card.append(photo(image));
                    photos.append(card);
                }
                root.append(photos,link('localityProfile','/village.html?id='+village,'btn outline'));
            }
        }
        root.append(label('p','unverified','community-meta'));
        if (initialVillage?.joined) controls(root,button('createPost',()=>setPost()));
        if (!rows.length) root.append(label('p','empty'));
        for (const row of rows) {
            const section = make('article','','community-thread');
            const main = make('header');
            main.append(label('span',row.kind,'community-meta'),' · ',label('span',row.category,'community-meta'));
            if (row.kind==='QUESTION') main.append(' · ',label('span',row.resolved?'resolved':'openQuestion','community-meta'));
            if (!village) {
                const community = name('a',row);
                community.href='/community.html?village='+row.village_id;
                main.append(' · ',community);
            }
            section.append(main,written('h2',row.title),written('p',row.display_name),written('p',row.body));
            const date = make('time',QaryatiI18n.date(row.created_at,{dateStyle:'medium'}),'community-meta');
            date.dateTime = row.created_at;
            section.append(date);
            if (row.source) section.append(label('p','source','community-meta'),written('p',row.source));
            const thread = make('div');
            const actions = controls(section,button(row.kind==='QUESTION'?'answers':'comments',()=>replies(thread,row)));
            if (signedIn()) {
                if (initialVillage?.joined) actions.append(button(row.reacted?'unreact':'react',async () => {
                    await request('/posts/'+row.id+'/reaction?selected='+!row.reacted,'PUT');
                    await onSaved();
                }));
                actions.append(make('span',QaryatiI18n.number(row.reactions),'community-meta'),button('report',()=>report('POST',row.id)));
            }
            if (row.owned) actions.append(button('edit',()=>setPost(row)),button('remove',()=>remove('/posts/'+row.id)),documentation(row.id,row.village_id));
            section.append(thread);
            root.append(section);
        }
        mainPager(rows,root);
    }
    async function replies(root,post,index=0) {
        const endpoint='/posts/'+post.id+'/replies';
        const rows=await request(endpoint+'?'+pageQuery(index));
        root.replaceChildren();
        if (!rows.length) root.append(label('p','empty'));
        const refresh=()=>replies(root,post,index);
        for (const row of rows) {
            const part=make('article','','community-thread');
            part.append(written('strong',row.display_name),written('p',row.body));
            if (row.helpful) part.append(label('span','helpful','community-meta'));
            if (signedIn()) {
                const actions=controls(part,button('report',()=>report('REPLY',row.id,refresh)));
                if (initialVillage?.joined) actions.append(button(row.reacted?'unreact':'react',async () => {
                    await request('/posts/'+post.id+'/reaction?reply='+row.id+'&selected='+!row.reacted,'PUT');
                    await refresh();
                }),make('span',QaryatiI18n.number(row.reactions)));
                if (post.owned && post.kind==='QUESTION' && !row.owned) actions.append(button(row.helpful?'reopen':'selectAnswer',async () => {
                    await request(endpoint+'/'+row.id+'/helpful?selected='+!row.helpful,'PUT');
                    await render();
                }));
                if (row.owned) actions.append(button('edit',()=>replyForm(post,row,refresh)),button('remove',()=>remove(endpoint+'/'+row.id,refresh)),documentation(row.id,post.village_id,true));
            }
            root.append(part);
        }
        if (initialVillage?.joined) controls(root,button(post.kind==='QUESTION'?'answer':'reply',()=>replyForm(post,null,refresh)));
        pager(rows,root,next=>replies(root,post,next),index);
    }
    function replyForm(post,row,refresh) {
        modal(row?'edit':post.kind==='QUESTION'?'answer':'reply',root => {
            const {form,save}=formAt(root,'save',async data => {
                await request('/posts/'+post.id+'/replies'+(row?'/'+row.id:''),row?'PUT':'POST',{body:data.get('body')});
                await onSaved(refresh);
            });
            field(form,'body',{required:true,area:true,max:3000,value:row?.body});
            form.append(save);
        });
    }
    async function settings(root) {
        const config=await request('/me');
        const {form,save}=formAt(root,'save',async data => {
            await request('/me','PUT',{
                originId:Number(data.get('origin'))||null,residenceId:Number(data.get('residence'))||null,
                diaspora:data.get('diaspora')||null,bio:data.get('bio'),interests:data.get('interests'),
                showOrigin:data.has('showOrigin'),showResidence:data.has('showResidence'),volunteer:data.has('volunteer'),
                allowContact:data.has('allowContact'),notifications:data.has('notify')
            });
            await onSaved();
        });
        await localityField(form,'origin',config.origin_id);
        await localityField(form,'residence',config.residence_id);
        field(form,'diaspora',{max:100,value:config.diaspora});
        field(form,'bio',{area:true,max:500,value:config.bio});
        field(form,'interests',{max:200,value:config.interests});
        for(const [id,key] of [['showOrigin','show_origin'],['showResidence','show_residence'],['volunteer','volunteer'],['allowContact','allow_contact'],['notify','notifications']]) {
            field(form,id,{check:true,value:config[key]});
        }
        form.append(label('p','settingsNote','community-meta'),save);
        if (!identityPage) return;
        const hidden = make('details','','identity-section');
        hidden.id='blockedAccounts';
        hidden.append(label('summary','blocks'));
        if(location.hash==='#blockedAccounts') hidden.open=true;
        const listing=make('div');
        await blocks(listing);
        hidden.append(listing);
        root.append(hidden);
        const security=make('section','','identity-section');
        security.append(label('h2','accountSecurity'));
        const profile=await request('/identity');
        security.append(label('p','sessionCount'),make('p',QaryatiI18n.number(profile.sessions),'community-meta'));
        controls(security,button('signOutAll',()=>modal('signOutAll',target=>target.append(button('confirm',async()=>{
            await request('/sessions','DELETE',null,'/api/v1/auth');
            await Qaryati.auth.refresh();
        })))));
        const change=formAt(security,'updatePassword',async data=>{
            try {
                await request('/password','POST',{currentPassword:data.get('currentPassword'),newPassword:data.get('newPassword')},'/api/v1/auth');
            } catch(error) {
                if(error.status===401) { notice('badCurrentPassword'); status.focus(); return; }
                throw error;
            }
            await Qaryati.auth.refresh();
            notice('passwordChanged');
        });
        field(change.form,'currentPassword',{type:'password',required:true,max:72,autocomplete:'current-password'});
        const next=field(change.form,'newPassword',{type:'password',required:true,max:72,autocomplete:'new-password'});
        next.minLength=12;
        change.form.append(label('p','passwordHint','community-meta'),change.save);
        security.append(label('p','emailUnavailable','community-meta'));
        root.append(security);
    }
    async function localityField(form,key,id) {
        const box=field(form,key,{type:'search',max:180});
        const selected=make('input');
        selected.type='hidden';
        selected.name=key;
        selected.value=id||'';
        box.removeAttribute('name');
        const choices=make('div','','community-actions');
        form.append(selected,choices);
        if (id) box.value=QaryatiI18n.name((row=>({nameAr:row.name_ar,nameEn:row.name_en}))(await request('/localities/'+id).catch(()=>({}))))||'';
        let generation=0, debounce;
        box.addEventListener('input',()=> {
            clearTimeout(debounce);
            selected.value='';
            choices.replaceChildren();
            const version=++generation;
            if (!box.value.trim()) return;
            debounce=setTimeout(()=>void act(async () => {
                const rows=await request('/localities?size=8&name='+encodeURIComponent(box.value));
                if(version!==generation) return;
                for(const row of rows) {
                    const choice=button('openCommunity',()=> {
                        selected.value=row.id;
                        box.value=QaryatiI18n.name({nameAr:row.name_ar,nameEn:row.name_en});
                        choices.replaceChildren();
                        box.focus();
                    });
                    choice.replaceChildren(name('span',row));
                    choices.append(choice);
                }
            }),220);
        });
        return selected;
    }
    function paintIdentityHeader(profile) {
        const header=byId('communityHeader');
        header.dataset.cover=profile.cover;
        const avatar=make('span',Array.from(profile.display_name.trim())[0]?.toLocaleUpperCase() || 'ق','identity-avatar');
        avatar.dataset.avatar=profile.avatar;
        avatar.setAttribute('aria-hidden','true');
        header.replaceChildren(avatar,written('h1',profile.display_name));
        if(profile.username) header.append(written('bdi','@'+profile.username));
    }
    async function identity(root) {
        const profile=await request('/identity');
        paintIdentityHeader(profile);
        const {form,save}=formAt(root,'save',async data=>{
            const connections=[...new Set(data.getAll('connection').map(Number).filter(Boolean))];
            await request('/identity','PUT',{
                displayName:data.get('displayName'),username:data.get('username')||null,avatar:data.get('avatar'),
                cover:data.get('cover'),preferredLanguage:data.get('languagePreference')||null,
                website:data.get('website')||null,rootsDescription:data.get('rootsDescription'),
                publicProfile:data.has('publicProfile'),publicMembership:data.has('publicMembership'),connections
            });
            if(data.get('languagePreference')) QaryatiI18n.setLanguage(data.get('languagePreference'));
            await Qaryati.auth.refresh();
            await onSaved();
        });
        root.prepend(label('h2','editIdentity'));
        field(form,'displayName',{required:true,max:120,value:profile.display_name,autocomplete:'nickname'});
        field(form,'username',{max:30,value:profile.username,pattern:'[a-z0-9_]{3,30}',autocomplete:'off'});
        form.append(label('p','usernameHint','community-meta'));
        for(const [key,choices] of [['avatar',['OLIVE','GOLD','CLAY']],['cover',['GROVE','IVORY','TATREEZ']]]) {
            field(form,key,{options:choices,value:profile[key]}).value=profile[key];
        }
        const language=field(form,'languagePreference',{options:['deviceLanguage','ar','en']});
        language.options[0].value='';
        language.value=profile.preferred_language||'';
        field(form,'website',{type:'url',max:300,value:profile.website});
        field(form,'publicProfile',{check:true,value:profile.public_profile});
        field(form,'publicMembership',{check:true,value:profile.public_membership});
        const roots=make('fieldset','','identity-section');
        roots.append(label('legend','roots'),label('p','connectionsHint','community-meta'));
        field(roots,'rootsDescription',{area:true,max:500,value:profile.roots_description});
        const connections=make('div');
        for(const item of profile.connections) await localityField(connections,'connection',item.id);
        roots.append(connections,button('addConnection',async ()=>{
            if(connections.querySelectorAll('input[type=hidden]').length<5) await localityField(connections,'connection');
        }));
        form.append(roots,link('settings','/identity.html?tab=settings','btn outline'),save);
        if(profile.public_profile && profile.public_id)
            root.append(link('viewPublicProfile','/identity.html?profile='+profile.public_id,'btn outline'));
    }
    async function readPublicIdentity(root) {
        if (!/^[a-f0-9-]{36}$/i.test(publicProfile)) throw Object.assign(new Error(),{status:404});
        const profile=await request('/profiles/'+publicProfile);
        paintIdentityHeader(profile);
        for(const key of ['bio','interests','roots_description']) {
            if(profile[key]) root.append(label('h2',key==='roots_description'?'roots':key),written('p',profile[key]));
        }
        for(const key of ['origin','residence']) {
            if(profile[key+'_ar']) root.append(label('h2',key),name('p',{name_ar:profile[key+'_ar'],name_en:profile[key+'_en']}));
        }
        if(profile.outside_palestine) root.append(label('h2','residence'),label('p','outsidePalestine'));
        const safe=Qaryati.safeHttpUrl(profile.website);
        if(safe) {
            const site=link('website',safe,'btn outline');
            site.rel='noopener noreferrer nofollow ugc';
            root.append(site);
        }
    }
    async function myMemories(root) {
        root.append(label('h2','myMemories'));
        const rows=await request('/my-memories?'+pageQuery());
        if(!rows.length) root.append(label('p','empty'));
        for(const row of rows) {
            const card=make('article','','community-thread');
            card.append(written('h3',row.title),written('p',row.body),link('openCommunity','/community.html?village='+row.village_id+'&tab=memories','btn outline'));
            root.append(card);
        }
        mainPager(rows,root);
    }
    async function achievements(root) {
        root.append(label('h2','achievements'));
        const profile=await request('/identity');
        root.append(label('p',profile.first_approved?'firstApproved':'noAchievements','identity-section'));
    }
    async function activity(root) {
        root.append(label('h2','activity'));
        const entries=await request('/mine?'+pageQuery(),'GET',null,'/api/v1/edit-requests');
        if(!entries.length) root.append(label('p','empty'));
        const labels={PENDING:'contributionPending',APPROVED:'contributionApproved',REJECTED:'contributionRejected'};
        for(const entry of entries) {
            const item=make('article','','community-thread');
            item.append(entry.proposedName ? written('h3',entry.proposedName) : label('h3','contributionDetail'),
                label('p',labels[entry.status]||'unavailable','community-meta'),
                make('time',QaryatiI18n.date(entry.createdAt,{dateStyle:'medium'}),'community-meta'));
            root.append(item);
        }
        mainPager(entries,root);
        root.append(link('fullContributions','/review.html#my-requests','btn outline'));
    }
    function favoritePlaces(root) {
        root.append(label('h2','favoritePlaces'));
        const favorites=Qaryati.favorites.list();
        if (!favorites.length) root.append(label('p','empty'));
        const list=make('ul');
        for(const place of favorites.slice(0,12)) {
            const item=make('li');
            const a=QaryatiI18n.nameNode(make('a'),place);
            a.href='/village.html?id='+place.id;
            item.append(a);
            list.append(item);
        }
        root.append(list,link('favoritePlaces','/favorites.html','btn outline'));
    }
    async function ambassadors(root) {
        const rows=await request((village?'/localities/'+village+'/ambassadors':'/ambassadors')+'?'+pageQuery());
        root.append(label('p','volunteerNote','community-meta'));
        if (initialVillage?.joined) {
            const options=make('details','','identity-section');
            options.append(label('summary','volunteerOptions'));
            controls(options,button('volunteer',()=>volunteer()),button('withdraw',async () => {
                await request('/localities/'+village+'/ambassador','DELETE');
                await onSaved();
            }),link('settings','/identity.html?tab=settings','btn outline'));
            root.append(options);
        }
        if (!rows.length) root.append(label('p','empty'));
        const grid=make('div','','community-grid');
        const other=make('div','','community-grid');
        const volunteers=make('details','','identity-section');
        volunteers.append(label('summary','communityVolunteers'),other);
        for(const row of rows) {
            const card=make('article','','community-card');
            card.append(written('h2',row.display_name),written('p',row.introduction),written('p',row.expertise),written('p',row.languages));
            if (row.origin_ar) card.append(label('p','origin'),name('span',{name_ar:row.origin_ar,name_en:row.origin_en}));
            if (row.residence_ar) card.append(label('p','residence'),name('span',{name_ar:row.residence_ar,name_en:row.residence_en}));
            if (row.outside_palestine) card.append(label('p','outsidePalestine'));
            if (!village) {
                const locality=name('a',row);
                locality.href='/community.html?village='+row.village_id;
                card.append(locality);
            }
            if (row.accepts_contact && signedIn()) controls(card,button('contact',()=>contactForm(row.public_id,row.village_id)));
            if(row.approved) card.prepend(label('p','approvedAmbassador','community-meta'));
            (row.approved?grid:other).append(card);
        }
        root.append(grid);
        if(other.childElementCount) root.append(volunteers);
        mainPager(rows,root);
        if(village) {
            root.append(label('h2','publicMembers'));
            const members=await request('/localities/'+village+'/members?'+pageQuery());
            if(!members.length) root.append(label('p','noPublicMembers'));
            for(const member of members) {
                const a=written('a',member.display_name);
                a.href='/identity.html?profile='+member.public_id;
                const card=make('p','','community-thread');
                card.append(a);
                root.append(card);
            }
            if(rows.length<12) mainPager(members,root);
        }
    }
    function volunteer() {
        modal('volunteer',root => {
            const {form,save}=formAt(root,'save',async data=>{
                await request('/localities/'+village+'/ambassador','PUT',{...Object.fromEntries(data),available:data.has('available')});
                await onSaved();
            });
            field(form,'expertise',{required:true,max:200});
            field(form,'languages',{required:true,max:100});
            field(form,'introduction',{required:true,area:true,max:500});
            field(form,'available',{check:true,value:true});
            form.append(label('p','optInNote','community-meta'),save);
        });
    }
    function contactForm(recipient,locality) {
        modal('contact',root => {
            const {form,save}=formAt(root,'send',async data=>{
                await request('/contacts','POST',{recipient,villageId:locality,...Object.fromEntries(data)});
                await onSaved();
            });
            field(form,'topic',{required:true,max:160});
            field(form,'introduction',{required:true,area:true,max:500});
            form.append(save);
        });
    }
    function block(publicId,selected) {
        modal(selected?'block':'unblock',root=>root.append(button('confirm',async () => {
            await request('/blocks/'+publicId+'?selected='+selected,'PUT');
            await onSaved();
        })));
    }
    async function contacts(root) {
        const rows=await request('/contacts?'+pageQuery());
        if(!rows.length)root.append(label('p','empty'));
        for(const row of rows) {
            const card=make('article','','community-thread');
            card.append(written('h2',row.topic),written('p',row.display_name),written('p',row.introduction),label('p',row.status,'community-meta'));
            const actions=controls(card,button('report',()=>report('CONTACT',row.id)),button('block',()=>block(row.public_id,true)));
            if(row.status==='PENDING') for(const decision of row.outgoing?['CANCELLED']:['ACCEPTED','DECLINED']) {
                actions.append(button(decision.toLowerCase(),async () => {
                    await request('/contacts/'+row.id+'?decision='+decision,'PUT');
                    await onSaved();
                }));
            }
            root.append(card);
        }
        mainPager(rows,root);
    }
    async function conversations(root) {
        const rows=await request('/conversations?'+pageQuery());
        if(!rows.length)root.append(label('p','empty'));
        for(const row of rows) {
            const card=make('article','','community-thread');
            const history=make('div','','community-private');
            card.append(written('h2',row.display_name));
            if(row.ended_at) card.append(label('p','ended'));
            else if(row.unread) card.append(make('p',QaryatiI18n.number(row.unread)+' '),label('span','unread'));
            controls(card,button('openConversation',()=>messages(history,row)),button('block',()=>block(row.public_id,true)));
            card.append(history);
            root.append(card);
        }
        mainPager(rows,root);
    }
    async function messages(root,row,index=0) {
        const endpoint='/conversations/'+row.id;
        const rows=await request(endpoint+'/messages?'+pageQuery(index));
        root.replaceChildren();
        if(!rows.length) root.append(label('p','empty'));
        for(const item of rows) {
            const part=make('article','','community-thread');
            part.append(label('span',item.sent_by_me?'you':'received','community-meta'), ' · ',
                make('time',QaryatiI18n.date(item.created_at,{dateStyle:'short',timeStyle:'short'}),'community-meta'),written('p',item.body));
            controls(part,button('report',()=>report('MESSAGE',item.id,()=>messages(root,row,index))));
            root.append(part);
        }
        pager(rows,root,next=>messages(root,row,next),index);
        controls(root,button('refresh',()=>messages(root,row)),button('markRead',async ()=>{
            await request(endpoint+'/read','PUT');
            document.dispatchEvent(new Event('qaryati:unread'));
            notice('saved');
        }));
        if(!row.ended_at) {
            const {form,save}=formAt(root,'send',async data=>{
                await request(endpoint+'/messages','POST',{body:data.get('body')});
                await messages(root,row);
            });
            field(form,'body',{required:true,area:true,max:2000});
            form.append(save);
            controls(root,button('end',()=>modal('end',box=>box.append(button('confirm',async ()=>{
                await request(endpoint+'/end','PUT');
                await onSaved();
            })))));
        }
    }
    async function notifications(root) {
        const data=await request('/notifications?'+pageQuery());
        if(data.unread) controls(root,button('markAll',async ()=>{await request('/notifications/read','PUT'); await onSaved();}));
        if(!data.items.length)root.append(label('p','empty'));
        for(const item of data.items) {
            const card=make('article','','community-thread');
            card.append(label('h2',item.kind),make('time',QaryatiI18n.date(item.created_at,{dateStyle:'medium'})));
            const actions=controls(card);
            if(['CONTACT','ACCEPTED','MESSAGE'].includes(item.kind))
                actions.append(link(item.kind==='CONTACT'?'contacts':'messages','/community.html?view=messages'+(item.kind==='CONTACT'?'&tab=contacts':''),'btn outline'));
            if(['ANSWER','REPLY'].includes(item.kind)) actions.append(link('discover','/community.html','btn outline'));
            if(!item.read_at) actions.append(button('markRead',async ()=>{
                await request('/notifications/read?id='+item.id,'PUT');
                await onSaved();
            }));
            root.append(card);
        }
        mainPager(data.items,root);
    }
    async function blocks(root) {
        const rows=await request('/blocks?'+pageQuery());
        if(!rows.length)root.append(label('p','empty'));
        for(const row of rows) {
            const card=make('article','','community-thread');
            card.append(written('h2',row.display_name),button('unblock',()=>block(row.public_id,false)));
            root.append(card);
        }
        mainPager(rows,root);
    }
    async function render() {
        const generation=++sequence;
        notice('loading');
        panel.setAttribute('aria-busy','true');
        tabs();
        const root=make('div');
        try {
            const views={discover,joined:discover,ambassadors,settings,contacts,conversations,notifications,
                identity,myMemories,achievements,favoritePlaces,activity,
            };
            if(publicProfile) await readPublicIdentity(root);
            else if((identityPage||inbox||notificationsPage) && !signedIn()) {
                root.append(link('signInRequired','/review.html?mode=login#accountSection','btn'));
            } else await (views[tab]||feed)(root);
            if(generation===sequence) {panel.replaceChildren(root); notice();}
        } catch (error) {
            if(generation===sequence) {panel.replaceChildren(button('retry',render)); throw error;}
        } finally {
            if(generation===sequence) panel.setAttribute('aria-busy','false');
        }
    }
    async function start() {
        if(village && !inbox && !notificationsPage) await villageHeader();
        else {
            const header=byId('communityHeader');
            const key=identityPage?'identity':inbox?'messages':notificationsPage?'notifications':'communityTitle';
            header.replaceChildren(label('p','brand','kicker'),label('h1',key));
            if(!identityPage && !inbox && !notificationsPage) {
                header.append(label('p','discoveryIntro'));
                if(signedIn()) header.append(link('joined','/identity.html?tab=joined','btn outline'));
            }
        }
        await render();
    }
    document.addEventListener('qaryati:auth-state',()=>{
        if(!started) return;
        const user=Qaryati.auth.snapshot().user?.id;
        if (user===privateSession) return;
        privateSession=user;
        ++sequence;
        panel.replaceChildren();
        if(dialog.open) dialog.close();
        void act(start);
    });
    void act(async ()=>{
        await Qaryati.auth.ready;
        privateSession=Qaryati.auth.snapshot().user?.id;
        started=true;
        await start();
    });
})();

