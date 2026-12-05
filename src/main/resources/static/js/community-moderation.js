(() => {
    'use strict';
    const details=document.getElementById('communityModeration');
    const panel=document.getElementById('communityModerationPanel');
    const allowed=()=>Qaryati.auth.snapshot().user?.role==='ADMIN';
    const el=(tag,key)=>Qaryati.element(tag,QaryatiMessagesAr['community.'+key]);
    let reviewed=false,page=0,generation=0,showAmbassadors=false;
    async function request(path,method='GET',body) {
        const response=await fetch('/api/v1/admin/community'+(showAmbassadors?'/ambassadors':'/reports')+path,{method,cache:'no-store',credentials:'same-origin',
            headers:{...Qaryati.auth.csrfHeaders,'Content-Type':'application/json'},body:body?JSON.stringify(body):undefined});
        if(!response.ok) throw new Error('Community moderation unavailable');
        return response.status===204?null:response.json();
    }
    function action(root,key,callback) {
        const control=el('button',key);
        control.type='button';
        control.className='outline';
        control.addEventListener('click',()=>{
            control.disabled=true;
            Promise.resolve().then(callback).catch(()=>root.append(el('p','failed'))).finally(()=>{control.disabled=false;});
        });
        root.append(control);
    }
    async function inspect(row,section) {
        const data=await request('/'+row.id+'/inspection','POST');
        if(!allowed()||!section.isConnected)return;
        section.replaceChildren();
        for(const item of data.evidence) {
            if(item.title) section.append(QaryatiI18n.authored(Qaryati.element('h4',item.title),{label:false}));
            const body=QaryatiI18n.authored(Qaryati.element('p',item.body),{label:false});
            body.style.whiteSpace='pre-wrap';
            section.append(body);
        }
        if(!data.evidence.length)section.append(el('p','unavailable'));
    }
    function decision(row,section) {
        const form=el('form');
        const select=el('select'),reason=el('textarea'),save=el('button','save');
        const decisionLabel=el('label','decision'),reasonLabel=el('label','decisionReason');
        for(const value of ['REVIEWED','DISMISSED',...(['POST','REPLY'].includes(row.kind)?['HIDDEN']:[])]) {
            const option=el('option',value);
            option.value=value;
            select.append(option);
        }
        reason.required=true;
        reason.maxLength=500;
        decisionLabel.append(select);
        reasonLabel.append(reason);
        form.append(decisionLabel,reasonLabel,save);
        form.addEventListener('submit',event=>{
            event.preventDefault();
            save.disabled=true;
            request('/'+row.id+'/decision','POST',{decision:select.value,reason:reason.value}).then(render)
                .catch(()=>form.append(el('p','failed'))).finally(()=>{save.disabled=false;});
        });
        section.append(form);
    }
    async function render() {
        if(!details.open||!allowed())return;
        const current=++generation;
        const rows=await request('?page='+page+'&size=12&reviewed='+reviewed);
        if(current!==generation||!allowed())return;
        panel.replaceChildren();
        action(panel,'pendingReports',()=>{showAmbassadors=false;reviewed=false;page=0;return render();});
        action(panel,'reviewedReports',()=>{showAmbassadors=false;reviewed=true;page=0;return render();});
        action(panel,'reviewAmbassadors',()=>{showAmbassadors=true;page=0;return render();});
        if(!rows.length)panel.append(el('p','empty'));
        for(const row of rows) {
            const section=Qaryati.element('article','','admin-row');
            if(showAmbassadors) {
                section.append(QaryatiI18n.authored(Qaryati.element('h3',row.display_name),{label:false}),
                    QaryatiI18n.nameNode(Qaryati.element('p'),{nameAr:row.name_ar,nameEn:row.name_en}));
                for(const value of [row.introduction,row.expertise,row.languages])
                    section.append(QaryatiI18n.authored(Qaryati.element('p',value),{label:false}));
                action(section,row.approved?'revokeAmbassador':'approveAmbassador',async()=>{
                    await request('/'+row.village_id+'/'+row.public_id+'?approved='+(!row.approved),'PUT');
                    await render();
                });
                panel.append(section);
                continue;
            }
            const heading=el('h3',row.kind==='CONTACT'?'contacts':row.kind==='MESSAGE'?'MESSAGE':row.kind);
            section.append(heading,el('p',row.reason));
            if(row.decision) section.append(el('strong',row.decision),QaryatiI18n.authored(Qaryati.element('p',row.decision_reason),{label:false}));
            else {
                const evidence=el('div');
                action(section,'inspect',()=>inspect(row,evidence));
                section.append(evidence);
                decision(row,section);
            }
            panel.append(section);
        }
        if(page>0)action(panel,'previous',()=>{page--;return render();});
        if(rows.length===12)action(panel,'next',()=>{page++;return render();});
    }
    details.addEventListener('toggle',()=>{
        if(details.open)void render().catch(()=>panel.replaceChildren(el('p','failed')));
        else {generation++;panel.replaceChildren();}
    });
    document.addEventListener('qaryati:auth-state',()=>{
        if(!allowed()){generation++;panel.replaceChildren();details.open=false;}
    });
    const openLinkedModeration = () => {
        if (allowed() && location.hash === '#communityModeration') details.open = true;
    };
    window.addEventListener('hashchange', openLinkedModeration);
    void Qaryati.auth.ready.then(openLinkedModeration);
})();

