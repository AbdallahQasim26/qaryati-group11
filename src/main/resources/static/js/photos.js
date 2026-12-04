(() => {
    'use strict';
    const byId = id => document.getElementById(id);
    const locale = QaryatiI18n;
    const root = byId('photoTools'), dialog = byId('photoDialog');
    const params = new URLSearchParams(location.search);
    const manage = params.get('manage') === '1';
    const submissions = '/api/v1/photo-submissions', admin = '/api/v1/admin/photos';
    const photoContexts = ['MODERN_LOCALITY','PRE_2023_GAZA','OTTOMAN','BRITISH_MANDATE','PRE_DEPOPULATION',
        'HISTORICAL_AERIAL','SURVIVING_SITE','DOCUMENTARY_ONLY','CONFLICT_DOCUMENTATION','UNKNOWN'];
    const licenses = [['CC_BY_4','CC BY 4.0'],['CC_BY_SA_4','CC BY-SA 4.0'],['CC_BY_SA_3','CC BY-SA 3.0'],
        ['CC_BY_SA_25','CC BY-SA 2.5'],['CC0','CC0 1.0'],['PUBLIC_DOMAIN','Public Domain'],['PERMISSION']];
    const statusCodes = new Map([[400,'bad'],[401,'signIn'],[403,'forbidden'],[404,'notFound'],[409,'conflict'],
        [413,'tooLarge'],[429,'busy'],[507,'busy']]);
    const metadataFields = [
        ['titleAr','text',250,true],['titleEn','text',250],['captionAr','textarea',500,true],['captionEn','textarea',500],
        ['photographer','text',180,true],['sourceUrl','url',1200],['takenFrom','date'],['takenTo','date'],
        ['institution','text',180],['collection','text',180],['accession','text',180],
    ];
    const positiveId = value => /^[1-9][0-9]{0,14}$/.test(value || '') ? Number(value) : null;
    let selected = positiveId(params.get('village')), viewer, generation = 0;
    let previewUrl, reloadPage = () => {};
    const text = key => locale.t('photos.'+key,{},key);
    const element = (tag, value, css) => Qaryati.element(tag, value, css);
    function message(tag,key,css) {
        const node = element(tag,'',css);
        return locale.bind(node,() => { node.textContent = text(key); });
    }
    function button(key, action, css='outline') {
        const node=message('button',key,css);
        node.type='button';
        node.addEventListener('click',() => void action());
        return node;
    }
    function href(key,url,css='btn outline') {
        const node=message('a',key,css);
        node.href=url;
        return node;
    }
    function feedback(key, target=byId('photoFeedback')) {
        locale.unbind(target);
        target.hidden=!key;
        if (key) locale.bind(target,() => { target.textContent=text(key); });
    }
    async function request(url, {method='GET', data}={}) {
        const headers = {...Qaryati.auth.csrfHeaders};
        let body = data;
        if (data && !(data instanceof FormData)) {
            headers['Content-Type']='application/json';
            body=JSON.stringify(data);
        }
        let response;
        try { response = await fetch(url,{method,headers,body,cache:'no-store'}); }
        catch { throw Error('failed'); }
        if (!response.ok) throw Error(statusCodes.get(response.status) || 'failed');
        return response.status===204 ? null : response.json();
    }
    function choose(name, items, {required=false, value='', key=name}={}) {
        const field=element('select'); field.name=name; field.required=required;
        field.append(new Option('',''));
        locale.bind(field.firstElementChild,() => { field.firstElementChild.textContent=text(required?'choose':'any'); });
        for (const item of items) {
            const [code, raw] = typeof item==='string' ? [item] : item;
            const option=new Option(raw || '',code);
            if (!raw) locale.bind(option,() => { option.textContent=text(code); });
            field.append(option);
        }
        field.value=value ?? '';
        return control(key,field);
    }
    function control(key,field) {
        const wrapper=element('label'); wrapper.append(message('span',key),field);
        return wrapper;
    }
    function input(name,type='text',value) {
        const input=element(type==='textarea'?'textarea':'input');
        if (type!=='textarea') input.type=type;
        input.name=name;
        input.value=value??'';
        return input;
    }
    function panel(key) {
        const section=element('section','','photo-panel');
        section.append(message('h2',key));
        return section;
    }
    function title(value) {
        return locale.nameNode(element('bdi'),{nameAr:value.titleAr,nameEn:value.titleEn});
    }
    function place(value) {
        return locale.nameNode(element('bdi'),{nameAr:value.nameAr,nameEn:value.nameEn});
    }
    function setHeading() {
        const heading=byId('photosTitle');
        locale.bind(heading,() => {
            heading.textContent=text(manage?'manage':'contribute');
            document.title=(locale.language==='en'?'Qaryati':'قريتي')+' | '+heading.textContent;
        });
        const links=byId('photoHeadingLinks');
        links.replaceChildren();
        if (selected) links.append(href('back','/village.html?id='+selected));
        if (manage && selected) links.append(href('openEditor','/photos.html?village='+selected));
        if (!manage && viewer?.role==='ADMIN') links.append(href('manage','/photos.html?manage=1'+(selected?'&village='+selected:'')));
    }
    function localityPicker(onSelect) {
        const section=element('section','','photo-panel');
        const form=element('form','','photo-controls');
        const search=input('name','search'); search.maxLength=120;
        const submit=message('button','localitySearch');
        form.append(control('localitySearch',search),submit);
        const results=element('div','','actions photo-choices');
        const notice=element('p'); notice.setAttribute('role','status'); notice.hidden=true;
        section.append(form,notice,results);
        form.addEventListener('submit',async event => {
            event.preventDefault(); submit.disabled=true;
            feedback('loading',notice);
            try {
                const query=new URLSearchParams({name:search.value.trim(),size:15});
                const report=await request('/api/v1/villages/search?'+query);
                const rows=report.villages ?? [];
                results.replaceChildren(...rows.map(row => {
                    const option=element('button','','outline');
                    option.type='button'; option.append(place(row));
                    option.addEventListener('click',() => onSelect(row.id));
                    return option;
                }));
                feedback(rows.length?null:'empty',notice);
            } catch (error) { feedback(error.message,notice); }
            finally { submit.disabled=false; }
        });
        return section;
    }
    function navigateVillage(id) {
        const url=new URL(location.href);
        url.searchParams.set('village',id);
        location.assign(url);
    }
    function preview(file,image) {
        if (previewUrl) { URL.revokeObjectURL(previewUrl); previewUrl=null; }
        image.hidden=true;
        image.removeAttribute('src');
        if (!file || file.size>4_000_000 || !['image/jpeg','image/png'].includes(file.type)) return;
        previewUrl=URL.createObjectURL(file);
        image.src=previewUrl;
        image.hidden=false;
    }
    function editor(row,mode,close) {
        const form=element('form','','photo-controls');
        const optional=element('details','','photo-span photo-metadata');
        const extra=element('div','','photo-controls');
        optional.append(message('summary','moreMetadata'),extra);
        optional.open=Boolean(mode);
        const moreFields=new Set(['titleEn','captionEn','takenTo','institution','collection','accession']);
        const data=row?.metadata || {};
        const localId = manage && ['correction','legacy'].includes(mode) ? input('villageId','number',row.villageId) : null;
        if (localId) {
            localId.min=1; localId.required=true;
            form.append(control('move',localId));
        }
        let file;
        if (!mode) {
            file=input('image','file');
            file.accept='image/jpeg,image/png'; file.required=true;
            const photo=element('img','','photo-preview photo-span');
            photo.hidden=true;
            locale.bind(photo,() => { photo.alt=text('preview'); });
            file.addEventListener('change',() => preview(file.files[0],photo));
            const select=control('file',file); select.className='photo-span';
            form.append(select,photo);
        }
        for (const [name,type,max,required] of metadataFields) {
            const field=input(name,type,data[name]);
            if (max) field.maxLength=max;
            field.required=Boolean(required);
            if (type==='url' || type==='date' || name.endsWith('En')) field.dir='ltr';
            if (name.endsWith('Ar')) field.dir='rtl';
            (moreFields.has(name)?extra:form).append(control(name,field));
        }
        const rights=choose('rights',['OWN_WORK','LICENSED_SOURCE','PERMISSION'],{required:true,value:mode==='resubmit'?data.rights:''});
        form.append(choose('context',photoContexts,{required:true,value:data.context}),rights,
            choose('license',licenses,{required:true,value:data.license}));
        const evidence=input('rightsEvidence','textarea',mode==='resubmit'?data.rightsEvidence:''); evidence.maxLength=500;
        const proof=control('rightsEvidence',evidence);
        const right=rights.querySelector('select');
        const updateProof=() => { const needsProof=right.value==='PERMISSION'; proof.hidden=!needsProof; evidence.required=needsProof; };
        right.addEventListener('change',updateProof); updateProof();
        form.append(proof,optional);
        const send=message('button','send'); send.type='submit';
        const notice=element('p','','notice photo-span'); notice.setAttribute('role','status'); notice.hidden=true;
        form.append(send,notice);
        form.addEventListener('submit',async event => {
            event.preventDefault();
            const entered=new FormData(form);
            const metadata=Object.fromEntries([...entered].filter(([key]) => !['image','villageId'].includes(key))
                .map(([key,value]) => [key,value.trim() || null]));
            const villageId=localId ? positiveId(localId.value) : row?.villageId || selected;
            if (!villageId) { feedback('localityRequired',notice); return; }
            let payload=metadata;
            if (!mode) {
                if (file.files[0]?.size>4_000_000) { feedback('tooLarge',notice); return; }
                payload=new FormData();
                payload.append('metadata',new Blob([JSON.stringify(metadata)],{type:'application/json'}));
                payload.append('image',file.files[0]);
            }
            send.disabled=true; feedback('saving',notice);
            try {
                const suffix=mode==='legacy'?'/legacy/'+row.id+'/correction':mode?'/'+row.id+'/'+mode:'';
                await request(submissions+suffix+'?villageId='+villageId,{method:'POST',data:payload});
                if (!mode) { preview(null,form.querySelector('img')); form.reset(); updateProof(); }
                feedback('sent',notice);
                close?.();
                feedback('sent');
                void reloadPage();
            } catch (error) { feedback(error.message,notice); }
            finally { send.disabled=false; }
        });
        return form;
    }
    function dialogContent(key,...children) {
        const heading=byId('photoDialogTitle');
        locale.bind(heading,() => { heading.textContent=text(key); });
        byId('photoDialogBody').replaceChildren(...children);
        if (!dialog.open) dialog.showModal();
    }
    function eventList(events) {
        const list=element('ul');
        for (const item of events) {
            const line=element('li');
            line.append(message('span',item.action),' · ',element('bdi',locale.date(item.occurredAt,{dateStyle:'medium'})));
            if (item.reason) line.append(' · ',locale.authored(element('bdi',item.reason)));
            list.append(line);
        }
        return list;
    }
    function submittedImage(row, thumbnail=false) {
        const result=element('img','','photo-preview');
        result.src=submissions+'/'+row.id+'/preview.jpg'+(thumbnail?'?thumbnail=true':'');
        result.loading='lazy';
        locale.bind(result,() => { result.alt=locale.language==='en' && row.metadata.titleEn ? row.metadata.titleEn : row.metadata.titleAr; });
        return result;
    }
    async function inspect(row) {
        const requestGeneration=generation;
        try {
            const data=await request(submissions+'/'+row.id);
            if (requestGeneration!==generation) return;
            const detail=element('dl');
            for (const key of [...metadataFields.map(([name]) => name),'context','rights','license','rightsEvidence']) {
                const value=data.metadata[key]; if (!value) continue;
                const localized=['context','rights'].includes(key) || (key==='license' && value==='PERMISSION');
                const info=localized ? message('dd',value) : element('dd');
                if (!localized) {
                    const url=key==='sourceUrl' && Qaryati.safeHttpUrl(value);
                    if (url) {
                        const anchor=element('a',value); anchor.href=url; anchor.target='_blank'; anchor.rel='noopener noreferrer';
                        info.append(anchor);
                    } else {
                        const display=key==='license' ? licenses.find(([code])=>code===value)?.[1] || value : value;
                        info.append(locale.authored(element('bdi',display),{label:false}));
                    }
                }
                detail.append(message('dt',key),info);
            }
            const galleries=element('div');
            const subject=element('p','','photo-subject');
            subject.append(title(data.metadata),' · ',place(data));
            dialogContent('review',subject,submittedImage(data),detail,
                message('h3','history'),eventList(data.history),galleries);
            if (manage && data.canReview) byId('photoDialogBody').append(decision(data));
            if (manage) {
                const published=await request('/api/v1/villages/'+data.villageId+'/photos');
                if (requestGeneration!==generation || !galleries.isConnected) return;
                galleries.append(message('h3','currentGallery'));
                if (!published.length) galleries.append(message('p','empty'));
                else galleries.append(...published.slice(0,8).map(photo => {
                    const image=element('img','','photo-preview'); image.loading='lazy';
                    image.src=photo.thumbnail; Qaryati.setPhotoAlt(image,photo);
                    return image;
                }));
            }
        } catch (error) { feedback(error.message); }
    }
    function decision(row) {
        const form=element('form','','photo-controls');
        const verified=input('verified','checkbox'), eligible=input('coverEligible','checkbox');
        const comment=input('reason','textarea'); comment.required=true; comment.maxLength=500;
        const approve=message('button','approve'), reject=message('button','reject','outline');
        approve.value='approve'; reject.value='reject';
        const controls=element('div','','actions photo-span'); controls.append(approve,reject);
        form.append(control('verified',verified),control('eligible',eligible),control('reason',comment),controls);
        const notice=element('p','','notice photo-span'); notice.hidden=true; notice.setAttribute('role','status'); form.append(notice);
        form.addEventListener('submit',async event => {
            event.preventDefault();
            const approved=event.submitter===approve;
            approve.disabled=reject.disabled=true;
            try {
                await request(admin+'/'+row.id+'/decision',{method:'POST',data:{
                    approved,verified:approved&&verified.checked,coverEligible:approved&&eligible.checked,reason:comment.value.trim()}});
                dialog.close(); feedback('done'); void reloadPage();
            } catch (error) { feedback(error.message,notice); }
            finally { approve.disabled=reject.disabled=false; }
        });
        return form;
    }
    function act(row,action,key,legacy=false) {
        const form=element('form','','photo-controls');
        const reason=input('reason','textarea'); reason.required=true; reason.maxLength=500;
        form.append(control('reason',reason));
        let order;
        if (action==='REORDER') {
            order=input('displayOrder','number',row.displayOrder); order.min=0; order.max=999; order.required=true;
            form.append(control('order',order));
        }
        const submit=message('button',key); form.append(submit);
        const notice=element('p','','notice photo-span'); notice.hidden=true; notice.setAttribute('role','status'); form.append(notice);
        form.addEventListener('submit',async event => {
            event.preventDefault();
            if (['ARCHIVE','NO_COVER'].includes(action) && !window.confirm(text('confirm'))) return;
            submit.disabled=true;
            try {
                const actionData={action,reason:reason.value.trim(),displayOrder:order?Number(order.value):null};
                actionData[legacy?'legacyId':'managedId']=row.id;
                await request(admin+'/localities/'+row.villageId+'/action',{method:'POST',data:actionData});
                dialog.close(); feedback('done'); void reloadPage();
            } catch (error) { feedback(error.message,notice); }
            finally { submit.disabled=false; }
        });
        dialogContent(key,form);
    }
    function actionButtons(row,legacy=false) {
        const controls=element('div','','actions photo-actions');
        const archived=legacy?row.archived:row.status==='ARCHIVED';
        if (archived) controls.append(button('restore',() => act(row,'RESTORE','restore',legacy)));
        else {
            if (legacy ? !row.coverDisabled : row.coverEligible) controls.append(
                button('cover',() => act(row,'COVER','cover',legacy)),button('noCover',() => act(row,'NO_COVER','noCover',legacy)));
            controls.append(button('archive',() => act(row,'ARCHIVE','archive',legacy)),
                button('reorder',() => act(row,'REORDER','reorder',legacy)));
            const edited=legacy?{...row,metadata:{titleAr:row.title}}:row;
            controls.append(button('correct',() => dialogContent('correct',message('p','editHint'),
                editor(edited,legacy?'legacy':'correction',() => dialog.close()))));
        }
        return controls;
    }
    function card(row) {
        const card=element('article','','photo-panel photo-card');
        const state=message('span',row.status,'photo-status'); state.dataset.state=row.status;
        const heading=element('h3'); heading.append(title(row.metadata));
        card.append(submittedImage(row,true),heading,place(row),' ',state);
        const actions=element('div','','actions photo-actions');
        actions.append(button('review',() => inspect(row)));
        if (manage && ['APPROVED','ARCHIVED'].includes(row.status)) card.append(actionButtons(row));
        if (!manage && row.status==='REJECTED') actions.append(button('retry',() =>
            dialogContent('retry',editor(row,'resubmit',() => dialog.close()))));
        if (!manage && row.status==='PENDING') actions.append(button('withdraw',async () => {
            if (!window.confirm(text('confirm'))) return;
            try {
                await request(submissions+'/'+row.id+'/withdraw',{method:'POST'});
                feedback('done'); void reloadPage();
            } catch (error) { feedback(error.message); }
        }));
        card.append(actions);
        return card;
    }
    function legacyCard(row) {
        const card=element('article','','photo-panel photo-card');
        const photo=element('img'); photo.alt=row.title; photo.loading='lazy';
        photo.src='/images/localities/'+row.assetKey+'-330.jpg';
        photo.addEventListener('error',() => { photo.hidden=true; });
        card.append(photo,locale.authored(element('h3',row.title)),message('span',row.archived?'ARCHIVED':'APPROVED','photo-status'),
            actionButtons(row,true));
        return card;
    }
    function metrics(data) {
        const list=element('dl','','photo-metrics');
        for (const key of ['published','pending','missingCover','historical','archivedLocalities']) {
            const entry=element('div');
            entry.append(message('dt',key==='archivedLocalities'?'archived':key),element('dd',locale.number(data[key])));
            list.append(entry);
        }
        return list;
    }
    function resultsPager(update) {
        const wrap=element('div','','actions photo-actions');
        const previous=button('prev',() => update(-1)), next=button('next',() => update(1));
        wrap.append(previous,next);
        return {wrap,change(page,size){ previous.disabled=!page; next.disabled=size<24; }};
    }
    function adminView(revision) {
        const numbers=panel('title'), list=panel('queue');
        const summaryBody=element('div'); numbers.append(summaryBody);
        const filter=element('form','','photo-controls');
        filter.append(control('localitySearch',input('q','search')),
            choose('status',['PENDING','APPROVED','REJECTED','ARCHIVED','WITHDRAWN']),
            choose('context',photoContexts),
            choose('region',[['GAZA_STRIP',Qaryati.geographicRegionLabel('GAZA_STRIP')],
                ['WEST_BANK',Qaryati.geographicRegionLabel('WEST_BANK')],['PALESTINE_1948',Qaryati.geographicRegionLabel('PALESTINE_1948')]]),
            choose('historicalStatus',['CURRENT','HISTORICAL','DEPOPULATED','DESTROYED'].map(code => [code,Qaryati.historicalStatusLabel(code)])),
            choose('missingCover',[['true','✓']]),message('button','filter'));
        const rows=element('div','','photo-grid photo-results'); rows.setAttribute('aria-live','polite');
        let page=0;
        const pager=resultsPager(delta => { page+=delta; void load(); });
        let searchRevision=0;
        async function load() {
            const serial=++searchRevision;
            const query=new URLSearchParams({page});
            if (selected) query.set('villageId',selected);
            for (const [key,value] of new FormData(filter)) if (value.trim()) query.set(key,value.trim());
            rows.setAttribute('aria-busy','true');
            try {
                const items=await request(admin+'?'+query);
                if (serial!==searchRevision || revision!==generation) return;
                rows.replaceChildren(...(items.length?items.map(card):[message('p','empty')]));
                pager.change(page,items.length);
            } catch (error) { if (revision===generation) feedback(error.message); }
            finally { if (serial===searchRevision) rows.setAttribute('aria-busy','false'); }
        }
        async function summary() {
            try {
                const info=await request(admin+'/summary');
                if (revision===generation) summaryBody.replaceChildren(metrics(info),message('h3','activity'),eventList(info.activity));
            } catch (error) { if (revision===generation) feedback(error.message); }
        }
        async function legacy() {
            if (!selected) return;
            try {
                const old=await request(admin+'/legacy/'+selected);
                if (revision===generation) legacyGrid.replaceChildren(...(old.length?old.map(legacyCard):[message('p','empty')]));
            } catch (error) { if (revision===generation) feedback(error.message); }
        }
        const existing=panel('existing'), legacyGrid=element('div','','photo-grid');
        existing.append(legacyGrid);
        list.append(filter,rows,pager.wrap);
        root.append(numbers,localityPicker(navigateVillage),list);
        if (selected) root.append(existing);
        filter.addEventListener('submit',event => { event.preventDefault(); page=0; void load(); });
        reloadPage=async () => Promise.all([load(),summary(),legacy()]);
        void reloadPage();
    }
    function contributor(revision) {
        const formPanel=element('section','','photo-panel');
        if (selected) {
            formPanel.append(message('p','photosOnly'),editor());
            root.append(formPanel);
        } else root.append(localityPicker(navigateVillage));
        const history=panel('mine'), results=element('div','','photo-grid photo-results');
        let page=0;
        const pager=resultsPager(delta => { page+=delta; void load(); });
        history.append(message('p','mineHint'),results,pager.wrap);
        root.append(history);
        async function load() {
            try {
                const records=await request(submissions+'?page='+page+(selected?'&villageId='+selected:''));
                if (revision!==generation) return;
                results.replaceChildren(...(records.length?records.map(card):[message('p','empty')]));
                pager.change(page,records.length);
            } catch (error) { if (revision===generation) feedback(error.message); }
        }
        reloadPage=load;
        void load();
        if (selected) void loadCorrections();
        async function loadCorrections() {
            try {
                const photos=await request('/api/v1/villages/'+selected+'/photos');
                if (revision!==generation) return;
                const uploaded=photos.filter(photo => photo.photoId || photo.legacyPhotoId);
                if (!uploaded.length) return;
                const existing=panel('currentGallery'), grid=element('div','','photo-grid');
                for (const photo of uploaded) {
                    const item=element('article','','photo-panel');
                    item.append(title(photo),button('correct',async () => {
                        try {
                            const row=photo.photoId ? await request(submissions+'/'+photo.photoId) : {
                                id:photo.legacyPhotoId,villageId:selected,
                                metadata:{titleAr:photo.titleAr,captionAr:photo.caption,captionEn:photo.captionEn,
                                    photographer:photo.attribution,sourceUrl:photo.creditUrl}};
                            if (revision===generation)
                                dialogContent('correct',message('p','editHint'),editor(row,photo.photoId?'correction':'legacy',() => dialog.close()));
                        } catch (error) { feedback(error.message); }
                    }));
                    grid.append(item);
                }
                existing.append(grid); root.append(existing);
            } catch { /* The contribution form remains available if the gallery cannot load. */ }
        }
    }
    let lastAuth;
    function state(session) {
        const key = [session.known,session.user?.id,session.user?.role,session.status].join(':');
        if (key===lastAuth) return;
        lastAuth=key; viewer=session.user; const revision=++generation;
        if (dialog.open) dialog.close();
        byId('photoDialogBody').replaceChildren();
        root.replaceChildren();
        feedback(null);
        setHeading();
        if (!session.known) { root.append(message('p','loading')); return; }
        if (!viewer) { root.append(href('signIn','/review.html?mode=login')); return; }
        if (manage && viewer.role!=='ADMIN') { root.append(message('p','restricted')); return; }
        if (manage) adminView(revision); else contributor(revision);
    }
    document.addEventListener('qaryati:auth-state',event => state(event.detail));
    state(Qaryati.auth.snapshot());
    addEventListener('pagehide',() => { if (previewUrl) URL.revokeObjectURL(previewUrl); });
})();
