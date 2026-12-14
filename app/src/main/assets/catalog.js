// Television view of the current Boosty page. No network API or access to media sources.
// Cover art stays in this WebView. Only a selected publication's local bookmark is returned.
(() => {
'use strict';
const clean=t=>String(t||'').replace(/\s+/g,' ').trim().slice(0,160);
function author(p){
    return /^\/[a-zA-Z0-9._-]{1,100}$/.test(p)&&!/^\/(?:\.{1,2}|app|settings|catalog|login|search|logout|auth|notifications|messages|feed|about|terms|privacy|help|subscriptions)$/i.test(p);
}
function post(p){
    return author('/'+p.split('/')[1])&&/^\/[\w.-]+\/posts\/[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/i.test(p);
}
const plural=(n,a,b,c)=>n+' '+(n%100>=11&&n%100<=14?c:n%10===1?a:n%10>=2&&n%10<=4?b:c);
function next(n,key,len,hero,cols){
    if(!len)return key===21?-1:0;
    if(hero&&n===0)return key===21?-1:((key===20||key===22)&&len>1?1:0);
    const index=n-(hero?1:0),col=index%cols;
    if(key===21)return col===0?-1:n-1;
    if(key===22)return col===cols-1?n:Math.min(len-1,n+1);
    if(key===19)return index<cols?(hero?0:n):n-cols;
    if(key===20&&n-col+cols<len)return Math.min(len-1,n+cols);
    return n;
}
if(typeof window==='undefined')return module.exports={post,author,clean,plural,next};
if(location.origin!=='https://boosty.to'||window.oprawaTv)return;
const $=(e,s)=>e?.querySelector(s), all=(e,s)=>Array.from(e.querySelectorAll(s));
const text=e=>clean(e?.textContent);
const path=a=>a&&a.origin===location.origin?a.pathname.replace(/\/$/,''):'';
const rootSel='[class*="Post-scss--module_root"],[class*="Post-module_root"]';
const coverSel='[class*="VideoPlayerContainer-"][class*="_preview"]';
const videoSel='[class*="VideoPlayerContainer-"][class*="_root"],[class*="VideoBlock-"][class*="_root"],[class*="VideoPlayer-"][class*="_player"]';
const shadow=e=>$(e,'.shadow-root-container')?.shadowRoot;
function art(e){
    if(!e)return '';
    // Copy only the presentation of existing thumbnails, never a video source.
    const picture=e.style.backgroundImage;
    if(picture&&picture.startsWith('url('))return picture;
    if(e.localName==='img'&&e.currentSrc?.startsWith('https://'))return 'url('+JSON.stringify(e.currentSrc)+')';
    return '';
}
function picture(e){
    return art($(e,coverSel))||art($(shadow(e),'.container'))||
        art($(e,'[class*="ImageBlock-"] img, [class*="Post-"][class*="_content"] img:not([class*="Avatar"])'));
}
function scan(subs){
    let out=[],seen=new Set();
    if(subs){
        for(const a of all(document,'[class*="CardBase-"][class*="_root"] a[href], [class*="SettingsSubscriptions-"] a[href]')){
            const p=path(a);
            if(!author(p)||seen.has(p))continue;
            const box=a.closest('[class*="CardBase-"][class*="_root"]')||a.parentElement;
            const name=text($(box,'[class*="_userNameLink"]'))||text(a)||p.slice(1);
            out.push({p,title:name,who:name,icon:art($(box,'img')),profile:true});
            seen.add(p);
        }
        return out;
    }
    const add=box=>{
        if(!box)return;
        const link=$(box,'a[href*="/posts/"]');
        let p=path(link);
        if(!post(p)&&post(location.pathname))p=location.pathname;
        if(!post(p)||seen.has(p))return;
        const profile=$(box,'a[class*="_author"],a[class*="_avatar"]');
        const name=text($(box,'a[class*="_author"]'))||text($(document,'[class*="BlogHeader-"] h1, [class*="BlogInfo-"] h1'))||p.split('/')[1];
        const player=$(box,videoSel);
        const title=text($(box,'[class*="Post-"][class*="_title"], h2, h1'))||
            text($(box,'[class*="TextBlock-"] p, [class*="TextBlock-"] span'))||(player?'Видео':'Публикация');
        const icon=art($(box,'[class*="Avatar-"] img, img[class*="Avatar-"]'))||art($(profile,'img'));
        out.push({p,title,who:name,icon,pic:picture(box),box,player,
            date:text($(box,'[class*="CreatedAt-"],time')).slice(0,28)});
        seen.add(p);
    };
    for(const e of all(document,rootSel))add(e);
    if(!out.length)for(const e of all(document,'a[href*="/posts/"]'))add(e.closest('article[class*="Feed-"]')||e.closest('article')?.parentElement?.parentElement);
    if(!out.length&&post(location.pathname))add($(document,'article')?.parentElement?.parentElement);
    return out;
}
let host,root,panel,scroller,style,observer,timer,settled,deadline,desired,preload,menu=false;
let entries=[],nodes=[],idx=0,mode=1,hero=false,cols=3,more=false,busy=false,active=null,lastKey='',end=false,sleeping=false;
function el(tag,cl,txt,parent){
    const e=document.createElement(tag);
    if(cl)e.className=cl;
    if(txt)e.textContent=txt;
    if(parent)parent.appendChild(e);
    return e;
}
const tones=['#86452e','#594889','#20605d','#774465','#36597c','#756032'];
function avatar(item,parent){
    const initials=item.icon?'':item.who.split(/\s+/,parent.className==='sub'?1:2).map(s=>String.fromCodePoint(s.codePointAt(0)||66)).join('').toUpperCase();
    const a=el('span','avatar',initials,parent);
    if(item.icon)a.style.backgroundImage=item.icon;
    return a;
}
function info(item,parent){
    let meta=el('div','sub','',parent);
    avatar(item,meta);
    el('span','who',item.who,meta);
    if(item.date)el('span','date',' ·  '+item.date,meta);
}
function card(item,big,parent){
    const block=el('div','card'+(big?' hero':item.profile?' person':''),'',parent);
    if(!item.icon||!item.pic){
        let tone=0;
        for(const letter of item.who)tone=(tone*31+letter.codePointAt(0))%tones.length;
        block.style.setProperty('--tone',tones[tone]);
    }
    block.setAttribute('role','button');
    if(item.profile){
        avatar(item,block);
        el('div','title',item.title,block);
        el('div','sub','Публикации автора',block);
        return block;
    }
    const pic=big?block:el('div','art','',block);
    const img=el('div','img','',pic);
    if(item.pic)img.style.backgroundImage=item.pic;
    else{img.classList.add('noart');avatar(item,img)}
    if(big){
        const body=el('div','heroBody','',block);
        info(item,body);
        el('div','title',item.title,body);
        const button=el('div','action','',body);
        if(item.player)el('i','play','',button);
        el('span','',item.player?'Смотреть':'Открыть запись',button);
    }else{
        const badge=el('div','badge',item.player?'':'Запись',pic);
        if(item.player)el('i','play','',badge);
        el('div','title',item.title,block);
        info(item,block);
    }
    return block;
}
function hint(parent,key,action){
    const pair=el('span','hint','',parent);
    el('kbd','',key,pair);
    el('span','',action,pair);
}
function help(showFavorite){
    const tip=root.getElementById('tip');
    tip.replaceChildren();
    hint(tip,'←','Меню');
    if(showFavorite)hint(tip,'Удержать ОК','Избранное');
}
function position(){
    const track=root.getElementById('track'),thumb=root.getElementById('thumb');
    const total=scroller.scrollHeight,visible=scroller.clientHeight;
    track.hidden=!(total>visible+1);
    if(!track.hidden){
        const height=Math.max(6,100*visible/total);
        thumb.style.height=height+'%';
        thumb.style.top=(100-height)*scroller.scrollTop/(total-visible)+'%';
    }
    const clock=root.getElementById('clock'),d=new Date();
    const time=String(d.getHours()).padStart(2,'0')+':'+String(d.getMinutes()).padStart(2,'0');
    if(clock.textContent!==time)clock.textContent=time;
}
function empty(head,message,action){
    scroller.replaceChildren();
    const box=el('div','empty','',scroller);
    el('h1','',head,box);el('p','',message,box);
    el('div','action',action,box);
    help(false);position();
}
function select(i){
    const last=nodes[idx];
    if(last){last.classList.remove('focus');last.removeAttribute('aria-current')}
    idx=Math.max(0,Math.min(i,nodes.length-1));
    const node=nodes[idx];
    if(!node)return;
    node.classList.add('focus');node.setAttribute('aria-current','true');
    const y=node.offsetTop,bottom=y+node.offsetHeight;
    if(idx===0)scroller.scrollTop=0;
    else if(y<scroller.scrollTop+8||bottom>scroller.scrollTop+scroller.clientHeight-7)
        scroller.scrollTop=Math.max(0,y-18);
    position();
}
function render(){
    scroller.replaceChildren();nodes=[];
    hero=(mode===1&&entries.length>1)||mode===9;
    cols=mode===2?4:3;
    help(true);
    if(mode===8&&entries.length)root.getElementById('section').textContent=entries[0].who;
    if(hero)nodes.push(card(entries[0],true,scroller));
    if(mode===9&&entries.length===1){
        nodes[0].classList.add('single');
        const footer=el('div','postHelp','',scroller);
        hint(footer,'ОК',entries[0].player?'Смотреть':'Открыть запись');
        hint(footer,'Назад','К списку');
        select(0);return;
    }
    const section=el('div','divider',mode===1?'В ленте':mode===2?'Мои авторы':mode===3?'Видео из ленты':'Публикации',scroller);
    el('span','count',mode===2?plural(entries.length,'автор','автора','авторов'):mode===3?entries.length+' видео':plural(entries.length,'запись','записи','записей'),section);
    const grid=el('div','grid'+(mode===2?' subs':''),'',scroller);
    for(let i=hero?1:0;i<entries.length;i++)nodes.push(card(entries[i],false,grid));
    if(mode!==2&&mode!==9){
        const row=el('div','row',end?'Открыть страницу Boosty':more?'Загружаем…':'Загрузить ещё',scroller);
        row.setAttribute('role','button');nodes.push(row);
    }
    select(desired??idx);
}
function quiet(){
    clearTimeout(timer);clearTimeout(deadline);clearTimeout(preload);
    observer?.disconnect();
}
function update(){
    if(!host?.isConnected||active||document.fullscreenElement)return;
    const data=scan(mode===2);
    const list=mode===3?data.filter(x=>x.player):data;
    if(!list.length){
        if(entries.length){entries=[];nodes=[];idx=0;lastKey='';more=false;busy=true;}
        if(!settled)return;
        busy=false;
        if(data.length&&mode===3)empty('Пока нет видео','В текущей части ленты есть другие публикации.','Открыть ленту на сайте');
        else if((mode===1||mode===2||mode===3)&&(!location.pathname.startsWith('/app/')||
            all(document,'button,a').some(x=>/^(войти|log in|sign in)$/i.test(text(x)))))
            empty('Войдите в Boosty','После входа здесь появятся публикации ваших авторов. Вход проходит на самом сайте Boosty.','Войти на сайте');
        else empty(mode===2?'Подписок пока не видно':'Нет доступных публикаций','Откройте страницу на сайте, чтобы проверить доступ или повторить загрузку.','Открыть Boosty');
        return;
    }
    busy=false;
    const key=list.map(x=>x.p+Number(!!x.pic)+Number(!!x.icon)+Number(!!x.player)+x.title).join('|');
    if(lastKey===key){entries=list;return;}
    lastKey=key;
    if(list.length>entries.length)more=false;
    const before=entries[idx]?.p;
    entries=list;
    if(before&&desired==null)idx=Math.max(0,list.findIndex(x=>x.p===before));
    render();
    if(desired!=null&&desired<entries.length)desired=null;
}
function watch(){
    quiet();
    observer=new MutationObserver(changes=>{
        if(timer||active)return;
        if(entries.length&&changes?.length&&!changes.some(change=>
            [...change.addedNodes,...change.removedNodes].some(n=>n.nodeType===1&&(
                n.matches('article,img,h2,[class*="Post-"],[class*="Video"],[class*="CardBase-"]')||
                n.querySelector('article,img,h2,[class*="Post-"],[class*="Video"],[class*="CardBase-"]')
            ))))return;
        timer=setTimeout(()=>{timer=0;update()},240);
    });
    observer.observe(document.body,{childList:true,subtree:true});
    timer=0;
    deadline=setTimeout(()=>{settled=true;update();if(more){end=true;more=false;render()}},6500);
    update();
}
function mount(section,index,css,logo){
    quiet();host?.remove();style?.remove();
    mode=section;idx=0;desired=Math.max(0,index||0);hero=false;active=null;menu=false;sleeping=false;
    lastKey='';settled=false;busy=true;entries=[];nodes=[];end=false;more=false;
    host=el('div');host.style.cssText='all:initial!important;position:fixed!important;inset:0!important;z-index:2147483645!important;background:#101113!important;overflow:hidden!important;display:block!important;';
    root=host.attachShadow({mode:'closed'});
    el('style','',css,root);
    panel=el('main','','',root);
    const resize=()=>{panel.style.transformOrigin='top left';panel.style.transform='scale('+innerWidth/960+','+innerHeight/540+')'};
    resize();
    panel.style.setProperty('--mark','url('+logo+')');
    const head=el('header','','',panel);
    const brand=el('img','','',head);brand.src=logo;brand.id='logo';
    el('strong','','Boosty',head);
    el('span','',({1:'Главная',2:'Подписки',3:'Видео',8:'Автор',9:'Запись'})[section],head).id='section';
    el('span','','',head).id='tip';el('span','','',head).id='clock';
    scroller=el('div','','',panel);scroller.id='scroll';
    const track=el('div','','',panel);track.id='track';track.setAttribute('aria-hidden','true');
    el('div','','',track).id='thumb';
    panel.classList.toggle('away',menu);
    empty('Загружаем публикации…','Можно открыть меню кнопкой ←','');
    document.body.appendChild(host);
    style=el('style','',
    '[data-oprawa-view]:fullscreen{width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;margin:0!important;padding:0!important;display:flex!important;align-items:center!important;justify-content:center!important;background:black!important}'+
    '[data-oprawa-view]:fullscreen [class*="VideoPlayerContainer-"][class*="_root"],[data-oprawa-view]:fullscreen [class*="VideoPlayer-"][class*="_player"]{width:100%!important;height:100%!important;max-width:none!important;max-height:none!important;padding:0!important}',document.head);
    watch();return true;
}
let gesture;
function restore(){
    if(!host||!active)return;
    gesture?.abort();
    active.player?.removeAttribute('data-oprawa-view');
    active=null;
    window.oprawaPause?.();
    host.style.setProperty('display','block','important');
    watch();
}
function site(){
    gesture?.abort();
    quiet();
    active?.player?.removeAttribute('data-oprawa-view');active=null;
    host?.remove();style?.remove();host=null;entries=[];nodes=[];root=panel=scroller=null;
}
function open(item){
    let box=item.player;
    if(!box?.isConnected||!host?.isConnected)return false;
    gesture?.abort();
    gesture=typeof AbortController==='function'?new AbortController():null;
    let launched=false;
    quiet();active=item;
    box.scrollIntoView({block:'center',behavior:'instant'});
    box.setAttribute('data-oprawa-view','');
    // A real OK touch on the TV surface grants the normal browser user activation.
    // Request fullscreen in that gesture regardless of buffering or playback state.
    host.addEventListener('click',e=>{
        if(!e.isTrusted||active!==item||launched)return;
        launched=true;
        e.preventDefault();e.stopPropagation();
        if(!box.isConnected){
            const fresh=scan(false).find(c=>c.p===item.p);
            if(!fresh?.player?.isConnected){restore();return;}
            box=fresh.player;
            active=fresh;
            box.scrollIntoView({block:'center',behavior:'instant'});
            box.setAttribute('data-oprawa-view','');
        }
        host.style.setProperty('display','none','important');
        const failed=()=>restore();
        try{
            const player=shadow(box);
            const play=$(player,'.playButton')||$(box,'[class*="VideoPlayerContainer-"][class*="_playBu"]')||$(box,coverSel);
            window.oprawaWatch?.();
            // Spend the remote's activation on the native site control before
            // requestFullscreen consumes it. Always request both in this event.
            try{
                if(play)play.click();
                else {const v=$(player,'video');if(v?.paused)v.play().catch(()=>{});}
                window.oprawaActivate?.(player);
            }finally{
                box.requestFullscreen().catch(failed);
            }
        }catch(_){failed()}
    },{capture:true,signal:gesture?.signal});
    return true;
}
document.addEventListener('fullscreenchange',()=>{if(!document.fullscreenElement)restore()},true);
function cmd(key){
    const result=(code,it)=>[code,idx,entries.length,it?.p||'',it?.title||'',it?.who||''];
    if(!host?.isConnected)return result(0);
    if(key==='site'){site();return result(0)}
    if(key==='sleep'){quiet();sleeping=true;return result(0)}
    if(key==='here'&&sleeping&&!active){sleeping=false;watch();}
    if(key==='restore'){if(!document.fullscreenElement)restore();return result(0)}
    if(key==='away'||key==='here'){
        menu=key==='away';
        if(menu&&active&&!document.fullscreenElement)restore();
        panel.classList.toggle('away',menu);return result(0)
    }
    if(key===21&&!nodes.length)return result(1);
    if(busy||active)return result(0);
    if(!entries.length)return result(key===23?4:0);
    if(typeof key==='number'&&key>=19&&key<=22){
        let n=next(idx,key,entries.length,hero,cols);
        if(idx===entries.length)n=key===19?entries.length-1:key===21?-1:idx;
        else if(key===20&&idx===n&&nodes.length>entries.length)n=entries.length;
        if(n<0)return result(1);
        desired=null;select(n);
        // Move the original page to the focused card so Boosty's lazy player
        // has a chance to mount. No play, click or fullscreen on focus.
        clearTimeout(preload);
        preload=setTimeout(()=>{
            const box=entries[idx]?.player;
            if(!active&&!menu&&box?.isConnected&&!shadow(box))
                box.scrollIntoView({block:'center',behavior:'instant'});
        },180);
        return result(0);
    }
    let it=entries[idx];
    if(!it){
        if(key===23&&!more){
            if(end)return result(4);
            more=true;nodes[idx].textContent='Загружаем…';
            window.scrollTo(0,document.documentElement.scrollHeight);watch();
        }
        return result(0);
    }
    if(key==='star')return result(5,it);
    if(key!==23)return result(0);
    if(it.profile)return result(2,it);
    if(!it.box?.isConnected||!it.player?.isConnected){
        const fresh=scan(false).find(c=>c.p===it.p);
        if(fresh)it=entries[idx]=fresh;
    }
    if(it.player&&open(it))return result(3,it);
    return result(4,it);
}
window.oprawaTv={mount,cmd,site,restore};
})();
