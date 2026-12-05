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
    const accountTabs = ['overview','identity','joined','myMemories','favoritePlaces','achievements','settings'];
    const localityTabs = ['all','memories','questions','ambassadors'];
    const inboxTabs = ['conversations','contacts'];
    const categories = ['HISTORY','TRADITIONS','HERITAGE','AGRICULTURE','PHOTOGRAPHS','LANDMARKS','ORAL_HISTORY','OTHER'];
    const reasons = ['SPAM','HARASSMENT','INAPPROPRIATE','PRIVACY','MISLEADING','OTHER'];
    const legacy = route.get('tab');
    const inbox = !publicProfile && (route.get('view') === 'messages' || inboxTabs.includes(legacy));
    const notificationsPage = !publicProfile && (route.get('view') === 'notifications' || legacy === 'notifications');
    let tab = inbox ? legacy === 'contacts' ? 'contacts' : 'conversations'
        : notificationsPage ? 'notifications'
        : identityPage ? accountTabs.includes(legacy) ? legacy : 'identity' : village ? localityTabs.includes(legacy) ? legacy : 'all' : 'discover';
    let page = 0, sequence = 0, headerSequence = 0, started = false;
    let term = route.get('name') || '', region = route.get('region') || '', initialVillage;
    let profileDirty = false;
    let shellKey = '';
    let privateSession = Qaryati.auth.snapshot().user?.id;
    if (identityPage && !publicProfile && legacy === 'activity') {
        location.replace('/review.html#my-requests');
        return;
    }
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
        if (!res.ok) {
            const error = await res.json().catch(() => ({}));
            throw Object.assign(new Error('Community request failed'), {status:res.status, detail:error.message});
        }
        return res.status === 204 ? null : res.json();
    }
    const pageQuery = (index = page) => 'page=' + index + '&size=12';
    function tabs() {
        nav.replaceChildren();
        const personal = (identityPage || inbox || notificationsPage) && !publicProfile;
        const user = personal ? Qaryati.auth.snapshot().user : null;
        const active = inbox ? 'messages' : notificationsPage ? 'notifications' : tab;
        const key = [active, user?.id, user?.role].join('|');
        if (key !== shellKey) QaryatiAccount.mount(byId('accountSidebar'), active, user);
        shellKey = key;
        panel.closest('main').classList.toggle('account-space', Boolean(user));
        const keys = publicProfile ? [] : inbox && signedIn() ? inboxTabs
            : village && !personal ? localityTabs : [];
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
        const save = make('button',message(key));
        save.type = 'submit';
        form.addEventListener('submit', event => {
            event.preventDefault();
            save.disabled = true;
            form.setAttribute('aria-busy','true');
            void act(async () => {
                try { await submit(new FormData(form)); }
                finally { save.disabled = false; form.removeAttribute('aria-busy'); }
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
        Qaryati.setPhotoAlt(image, cover);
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
        if (verifiedCover && (/^\/images\/[\w./-]+$/.test(verifiedCover.src) || Qaryati.approvedPhoto(verifiedCover))) {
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
        form.classList.add('settings-editor','workspace-card');
        form.prepend(label('h2','accountCommunitySettings'));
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
        const hidden = make('details','','identity-section workspace-card');
        hidden.id='blockedAccounts';
        hidden.append(label('summary','blocks'));
        if(location.hash==='#blockedAccounts') hidden.open=true;
        const listing=make('div');
        await blocks(listing);
        hidden.append(listing);
        root.append(hidden);
        const security=make('section','','identity-section workspace-card');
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
    async function localityField(form,key,id,existingName) {
        const box=field(form,key,{type:'search',max:180});
        const selected=make('input');
        selected.type='hidden';
        selected.name=key;
        selected.value=id||'';
        box.removeAttribute('name');
        const choices=make('div','','community-actions');
        form.append(selected,choices);
        if (existingName) box.value=existingName;
        else if (id) box.value=QaryatiI18n.name((row=>({nameAr:row.name_ar,nameEn:row.name_en}))(await request('/localities/'+id).catch(()=>({}))))||'';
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
                        selected.dispatchEvent(new Event('change', {bubbles:true}));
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
        if(publicProfile) {
            header.replaceChildren(avatar,written('h1',profile.display_name));
            if(profile.username) header.append(written('bdi','@'+profile.username));
        } else {
            const text=make('div');
            text.append(written('h1',profile.display_name),label('p','accountWelcome'));
            header.classList.add('account-banner');
            header.replaceChildren(avatar,text);
        }
    }
    window.addEventListener('beforeunload', event => {
        if (!profileDirty) return;
        event.preventDefault();
        event.returnValue = true;
    });

    function card(parent, key, css = '') {
        const section = make('section', '', 'workspace-card ' + css);
        section.append(label('h2', key));
        parent.append(section);
        return section;
    }

    async function ownProfile() {
        const owner = Qaryati.auth.snapshot().user?.id;
        const profile = await request('/identity');
        if (!owner || owner !== Qaryati.auth.snapshot().user?.id) {
            throw Object.assign(new Error('Session changed'), {status:401});
        }
        return profile;
    }

    async function overview(root) {
        const profile = await ownProfile();
        paintIdentityHeader(profile);
        const [recent, memberships, unread] = await Promise.all([
            request('/mine?page=0&size=5','GET',null,'/api/v1/edit-requests').catch(() => null),
            request('/localities?joined=true&page=0&size=12').catch(() => null),
            request('/unread').catch(() => null)
        ]);
        root.append(label('h2', 'accountOverview'));
        const grid = make('div', '', 'account-metrics');
        for (const [key, href, value] of [
            ['accountRecentCount','/review.html#my-requests', recent && (recent.length === 5 ? '5+' : recent.length)],
            ['joined','/identity.html?tab=joined',memberships && (memberships.length === 12 ? '12+' : memberships.length)],
            ['favoritePlaces','/identity.html?tab=favoritePlaces',Qaryati.favorites.list().length]
        ]) {
            const tile = link(key, href, 'account-metric');
            const count = make('strong');
            QaryatiI18n.bind(count, () => {
                count.textContent = typeof value === 'number' ? QaryatiI18n.number(value) : value ?? '–';
            });
            tile.append(count);
            grid.append(tile);
        }
        root.append(grid);
        const quick = card(root, 'accountQuick');
        const actions = make('div', '', 'workspace-actions');
        actions.append(link('accountNew','/review.html#edit-request'),
            link('communityTitle','/community.html'),
            link('editIdentity','/identity.html?tab=identity'),
            link('fullContributions','/review.html#my-requests'));
        quick.append(actions);
        const activity = card(root, 'accountRecent');
        if (unread?.notifications > 0) {
            const notifications = link('notifications', '/identity.html?view=notifications');
            const count = make('bdi');
            QaryatiI18n.bind(count, () => count.textContent = QaryatiI18n.number(unread.notifications));
            notifications.append(' · ', count);
            activity.append(notifications);
        }
        if (!recent?.length) {
            activity.append(label('p', recent ? 'accountNoActivity' : 'failed', 'community-meta'));
            return;
        }
        const statuses = {PENDING:'contributionPending', APPROVED:'contributionApproved', REJECTED:'contributionRejected'};
        const list = make('ul', '', 'workspace-activity');
        for (const entry of recent) {
            const item = make('li');
            item.append(entry.proposedName ? written('strong', entry.proposedName) : label('strong','contributionDetail'),
                label('span', statuses[entry.status] || 'unavailable'));
            const date = make('time');
            date.dateTime = entry.createdAt;
            QaryatiI18n.bind(date, () => date.textContent = QaryatiI18n.date(entry.createdAt, {dateStyle:'medium'}));
            item.append(date);
            list.append(item);
        }
        activity.append(list);
    }

    async function identity(root) {
        const profile = await ownProfile();
        paintIdentityHeader(profile);
        const errors = new Map();
        const {form,save}=formAt(root,'save',async data=>{
            const connections=[...new Set(data.getAll('connection').map(Number).filter(Boolean))];
            try {
                await request('/identity','PUT',{
                    displayName:data.get('displayName'),username:data.get('username')||null,avatar:data.get('avatar'),
                    cover:data.get('cover'),preferredLanguage:data.get('languagePreference')||null,
                    website:data.get('website')||null,rootsDescription:data.get('rootsDescription'),
                    publicProfile:data.has('publicProfile'),publicMembership:data.has('publicMembership'),connections
                });
            } catch (error) {
                if (error.status===409 && /username/i.test(error.detail || '')) { showError(username, 'accountUsernameTaken'); return; }
                if (error.status===400 && /HTTPS website/i.test(error.detail || '')) { showError(website, 'accountWebsiteHint'); return; }
                throw error;
            }
            profileDirty=false;
            if(data.get('languagePreference')) QaryatiI18n.setLanguage(data.get('languagePreference'));
            await Qaryati.auth.refresh();
            await onSaved();
            panel.querySelector('.profile-saved')?.replaceChildren(label('span','saved'));
        });
        form.classList.add('profile-editor');
        form.addEventListener('input', () => {profileDirty = true;});
        form.addEventListener('change', () => {profileDirty = true;});
        function showError(control, key) {
            const current = errors.get(control);
            if (current) current.remove();
            const message = label('span', key, 'field-error');
            message.id = 'identity-error-' + control.name;
            control.after(message);
            control.setAttribute('aria-invalid','true');
            control.setAttribute('aria-describedby', message.id);
            errors.set(control, message);
            control.focus();
        }
        function validate(control, key, invalid) {
            control.addEventListener('invalid', () => showError(control,key));
            control.addEventListener('input', () => {
                errors.get(control)?.remove();
                errors.delete(control);
                control.removeAttribute('aria-invalid');
                control.removeAttribute('aria-describedby');
            });
            if (invalid) {
                control.addEventListener('change', () => control.setCustomValidity(invalid() ? QaryatiI18n.t('community.'+key) : ''));
                control.addEventListener('input', () => control.setCustomValidity(''));
            }
        }
        root.prepend(label('h2','accountProfile'));
        const appearance=card(form,'accountAppearance');
        const preview=make('div','','profile-preview');
        const glyph=make('span','','identity-avatar');
        const previewName=written('strong',profile.display_name);
        glyph.setAttribute('aria-hidden','true');
        preview.append(glyph,previewName);
        const appearanceGrid=make('div','','profile-grid');
        appearance.append(preview,appearanceGrid);
        const avatar=field(appearanceGrid,'avatar',{options:['OLIVE','GOLD','CLAY'],value:profile.avatar});
        const cover=field(appearanceGrid,'cover',{options:['GROVE','IVORY','TATREEZ'],value:profile.cover});
        const basic=card(form,'accountBasic');
        const grid=make('div','','profile-grid');
        basic.append(grid);
        const displayName=field(grid,'displayName',{required:true,max:120,value:profile.display_name,autocomplete:'nickname'});
        const username=field(grid,'username',{max:30,value:profile.username,pattern:'[a-z0-9_]{3,30}',autocomplete:'off'});
        const language=field(grid,'languagePreference',{options:['deviceLanguage','ar','en']});
        language.options[0].value='';
        language.value=profile.preferred_language||'';
        const website=field(grid,'website',{type:'url',max:300,value:profile.website});
        website.placeholder='https://';
        basic.append(label('p','usernameHint','community-meta'));
        validate(displayName,'accountNameRequired');
        validate(username,'usernameHint');
        validate(website,'accountWebsiteHint',() => {
            if (!website.value) return false;
            try { const url = new URL(website.value); return url.protocol !== 'https:' || Boolean(url.username || url.password); }
            catch { return true; }
        });
        const updatePreview=()=>{
            glyph.dataset.avatar=avatar.value;
            glyph.textContent=Array.from(displayName.value.trim())[0]?.toLocaleUpperCase() || 'ق';
            preview.dataset.cover=cover.value;
            previewName.textContent=displayName.value;
        };
        form.addEventListener('input',updatePreview);
        form.addEventListener('change',updatePreview);
        updatePreview();
        const roots=card(form,'roots');
        roots.append(label('p','connectionsHint','community-meta'));
        field(roots,'rootsDescription',{area:true,max:500,value:profile.roots_description});
        const connections=make('div');
        const add=button('addConnection',()=>addConnection());
        async function addConnection(item) {
            const row=make('div','','profile-connection');
            connections.append(row);
            const selected = await localityField(row,'connection',item?.id,item && QaryatiI18n.name({nameAr:item.name_ar,nameEn:item.name_en}));
            if (item) {
                const input = row.querySelector('input[type=search]');
                QaryatiI18n.bind(input, () => {
                    if (selected.value === String(item.id)) input.value = QaryatiI18n.name({nameAr:item.name_ar,nameEn:item.name_en});
                });
            }
            row.append(button('accountRemoveConnection', () => {
                row.remove();
                add.hidden=false;
                profileDirty=true;
                add.focus();
            }));
            add.hidden=connections.children.length>=5;
            if(!item) row.querySelector('input[type=search]').focus();
        }
        roots.append(connections,add);
        for(const item of profile.connections) await addConnection(item);
        const privacy=card(form,'accountPrivacy');
        field(privacy,'publicProfile',{check:true,value:profile.public_profile});
        field(privacy,'publicMembership',{check:true,value:profile.public_membership});
        privacy.append(label('p','accountPrivacyHint','community-meta'));
        const footer=make('div','','profile-footer');
        footer.append(save);
        if(profile.public_profile && profile.public_id)
            footer.append(link('viewPublicProfile','/identity.html?profile='+profile.public_id,'btn outline'));
        const feedback=make('p','','profile-saved community-meta');
        feedback.setAttribute('role','status');
        feedback.setAttribute('aria-live','polite');
        form.append(footer,feedback);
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
        root.append(list,link('accountManageFavorites','/favorites.html','btn outline'));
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
        root.hidden=true;
        // Keep translations live while this view awaits its data, without
        // displaying a partial form or leaving the previous private view visible.
        panel.replaceChildren(root);
        try {
            const views={discover,joined:discover,ambassadors,settings,contacts,conversations,notifications,
                identity,myMemories,achievements,favoritePlaces,overview,
            };
            if(publicProfile) await readPublicIdentity(root);
            else if((identityPage||inbox||notificationsPage) && !signedIn()) {
                root.append(link('signInRequired','/review.html?mode=login#accountSection','btn'));
            } else await (views[tab]||feed)(root);
            if(generation===sequence) {root.hidden=false; notice();}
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
            header.classList.remove('account-banner');
            delete header.dataset.cover;
            const key=inbox?'messages':notificationsPage?'notifications':identityPage?'identity':'communityTitle';
            header.replaceChildren(label('p','brand','kicker'),label('h1',key));
            if(!identityPage && !inbox && !notificationsPage) header.append(label('p','discoveryIntro'));
            if (signedIn() && !publicProfile && (identityPage || inbox || notificationsPage)
                    && !['overview','identity'].includes(tab)) {
                const user = Qaryati.auth.snapshot().user;
                paintIdentityHeader({display_name:user.displayName, avatar:'OLIVE', cover:'GROVE'});
                const own = await request('/identity').catch(() => null);
                if (own && Qaryati.auth.snapshot().user?.id === user.id) paintIdentityHeader(own);
            }
        }
        await render();
    }
    document.addEventListener('qaryati:auth-state',()=>{
        if(!started) return;
        const user=Qaryati.auth.snapshot().user?.id;
        if (user===privateSession) return;
        privateSession=user;
        profileDirty=false;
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

