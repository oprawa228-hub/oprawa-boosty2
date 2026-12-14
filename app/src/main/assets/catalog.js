// Read the current Boosty page for the native TV catalog. No network calls.
(() => {
'use strict';
const clean=t=>String(t||'').replace(/\s+/g,' ').trim().slice(0,160);
function author(p){
    return typeof p==='string'&&/^\/[a-zA-Z0-9._-]{1,100}$/.test(p)&&!/^\/(?:\.{1,2}|app|settings|catalog|login|search|logout|auth|notifications|messages|feed|about|terms|privacy|help|subscriptions)$/i.test(p);
}
function post(p){
    return typeof p==='string'&&author('/'+p.split('/')[1])&&/^\/[\w.-]+\/posts\/[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/i.test(p);
}
// Only read image elements and CSS previews. The native image loader checks hosts.
function image(src){
    if(typeof src!=='string'||src.length>2048||!/^https:\/\//i.test(src)||/[\s\\<>"\x00-\x1f]/.test(src))return '';
    try{
        const u=new URL(src);
        if(u.username||u.password||u.href.length>2048)return '';
        if(/\.(?:m3u8?|mpd|m4[sv]|mp[34]|webm|mov|avi|mkv|ts|ogv|flv|wmv|mpeg|mpg|3gp)(?:$|[?#&;])/i.test(decodeURIComponent(u.pathname+u.search)))return '';
        return u.href;
    }catch(_){return ''}
}
function art(e){
    if(!e)return '';
    const bg=e.style?.backgroundImage;
    const match=bg&&/^url\(\s*(["']?)(https:\/\/[^"'()]*?)\1\s*\)$/i.exec(bg);
    return image(match?.[2])||(e.localName==='img'?image(e.currentSrc||e.src):'');
}
if(typeof window==='undefined')return module.exports={post,author,clean,art};
const ORIGIN='https://boosty.to';
if(location.origin!==ORIGIN||window.oprawaTv)return;
const $=(e,s)=>e?.querySelector(s);
const text=e=>clean(e?.textContent);
const path=a=>a?.origin===ORIGIN&&typeof a.pathname==='string'?a.pathname.replace(/\/$/,''):'';
const rootSel='[class*="Post-scss--module_root"],[class*="Post-module_root"]';
const coverSel='[class*="VideoPlayerContainer-"][class*="_preview"]';
const videoSel='[class*="VideoPlayerContainer-"][class*="_root"],[class*="VideoBlock-"][class*="_root"],[class*="VideoPlayer-"][class*="_player"]';
const shadow=e=>$(e,'.shadow-root-container')?.shadowRoot;
function picture(e){
    const preview=art($(e,coverSel));
    if(preview)return preview;
    // The document observer cannot see a preview populated inside an open shadow root.
    const root=shadow(e);
    if(root&&observer&&!watched.has(root)){
        observer.observe(root,{childList:true,subtree:true,attributes:true,attributeFilter:['style']});
        watched.add(root);
    }
    return art($(root,'.container'))||
        art($(e,'[class*="ImageBlock-"] img, [class*="Post-"][class*="_content"] img:not([class*="Avatar"])'));
}
const MAX_ROWS=120, MAX_CHARS=256*1024;
let mode=0, revision=0, state=null, observer,watched,timer,deadline,preload;
let settled=false, sleeping=false, away=false, active=null, loadingMore=null;

// Lookup deliberately re-reads the exact route, even if React recycled a connected node.
function scan(wanted){
    const rows=[],seen=new Set();
    let size=64, capped=false, match=null;
    function append(row){
        size+=JSON.stringify(row).length+1;
        if(size<=MAX_CHARS)rows.push(row);
        capped=rows.length>=MAX_ROWS||size>MAX_CHARS;
    }
    function add(box,allowUnlinked=false){
        if(!box||capped||match)return;
        const link=$(box,'a[href*="/posts/"]');
        const p=!link&&allowUnlinked?location.pathname:path(link);
        if(!post(p)||(wanted&&p!==wanted)||seen.has(p))return;
        if(mode===9&&post(location.pathname)&&location.pathname!==p)return;
        seen.add(p);
        const player=$(box,videoSel);
        if(mode===3&&!player)return;
        if(wanted){match={box,player};return;}
        const profile=$(box,'a[class*="_author"],a[class*="_avatar"]');
        const name=text($(box,'a[class*="_author"]'))||text($(document,'[class*="BlogHeader-"] h1, [class*="BlogInfo-"] h1'))||p.split('/')[1];
        const title=text($(box,'[class*="Post-"][class*="_title"], h2, h1'))||
            text($(box,'[class*="TextBlock-"] p, [class*="TextBlock-"] span'))||(player?'Видео':'Публикация');
        const icon=art($(box,'[class*="Avatar-"] img, img[class*="Avatar-"]'))||art($(profile,'img'));
        append([p,title,name,text($(box,'[class*="CreatedAt-"],time')).slice(0,28),!!player,picture(box),icon]);
    }
    if(mode===2){
        for(const a of document.querySelectorAll('[class*="CardBase-"][class*="_root"] a[href], [class*="SettingsSubscriptions-"] a[href]')){
            const p=path(a);
            if(!author(p)||(wanted&&p!==wanted)||seen.has(p))continue;
            const box=a.closest('[class*="CardBase-"][class*="_root"]')||a.parentElement;
            if(wanted){match={box};break;}
            const name=text($(box,'[class*="_userNameLink"]'))||text(a)||p.slice(1);
            append([p,name,name,'',false,'',art($(box,'img'))]);
            seen.add(p);
            if(capped)break;
        }
    }else{
        const roots=document.querySelectorAll(rootSel);
        for(const e of roots){
            add(e,roots.length===1&&post(location.pathname));
            if(capped||match)break;
        }
        if(!seen.size)for(const e of document.querySelectorAll('a[href*="/posts/"]')){
            add(e.closest('article[class*="Feed-"]')||e.closest('article')?.parentElement?.parentElement);
            if(capped||match)break;
        }
        if(!seen.size&&!roots.length&&post(location.pathname))add($(document,'article')?.parentElement?.parentElement,true);
    }
    return {rows,match,capped,hasPosts:seen.size>0};
}
function publish(status,rows){
    const old=state?.[2];
    if(state?.[1]===status&&old.length===rows.length&&
        rows.every((r,i)=>r.every((v,k)=>old[i][k]===v)))return;
    state=[++revision,status,rows];
}
function login(){
    if(mode!==1&&mode!==2&&mode!==3)return false;
    if(!location.pathname.startsWith('/app/'))return true;
    for(const node of document.querySelectorAll('button,a'))
        if(/^(войти|log in|sign in)$/i.test(text(node)))return true;
    return false;
}
function update(expired=false){
    if(!mode||sleeping||active||document.fullscreenElement)return;
    const {rows,capped,hasPosts}=scan();
    const previous=state?.[2]||[];
    if(loadingMore&&rows.some(r=>!loadingMore.has(r[0])))loadingMore=null;
    if(expired||rows.length||hasPosts)settled=true;
    let status='ready';
    if(capped)status='end';
    else if(loadingMore)status=expired?'end':'more';
    else if(!rows.length)status=settled?(hasPosts?'empty':login()?'login':'empty'):'loading';
    else if(state?.[1]==='end'&&rows.length===previous.length&&rows.every((r,i)=>r[0]===previous[i][0]))status='end';
    if(status!=='more'&&status!=='loading'){
        clearTimeout(deadline);
        loadingMore=null;
    }
    publish(status,rows);
}
function quiet(){
    clearTimeout(timer);clearTimeout(deadline);clearTimeout(preload);
    timer=0;
    observer?.disconnect();
    observer=watched=null;
    document.removeEventListener('load',onLoad,true);
    document.removeEventListener('fullscreenchange',schedule,true);
}
function schedule(){
    if(observer&&!timer)timer=setTimeout(()=>{timer=0;update()},240);
}
function onLoad(e){
    if(e.target?.localName==='img')schedule();
}
function watch(){
    quiet();
    if(!mode||sleeping||active)return;
    watched=new WeakSet();
    observer=new MutationObserver(changes=>{
        // Ignore unrelated style animations and clocks outside posts.
        if(!changes?.length||changes.some(c=>c.type==='childList'||
            (c.type==='attributes'&&(c.attributeName!=='style'||c.target.matches(coverSel+',.container,img')))||
            (c.type==='characterData'&&c.target.parentElement?.closest(rootSel+',article,[class*="CardBase-"]'))))schedule();
    });
    observer.observe(document,{subtree:true,childList:true,characterData:true,attributes:true,
        attributeFilter:['href','src','srcset','style','class']});
    document.addEventListener('load',onLoad,true);
    document.addEventListener('fullscreenchange',schedule,true);
    deadline=setTimeout(()=>update(true),6500);
    if(document.fullscreenElement&&!state)publish('loading',[]);
    update();
}
function mount(section){
    if(![1,2,3,8,9].includes(section))return false;
    site();
    mode=section;
    settled=sleeping=away=false;
    watch();
    return true;
}
function snapshot(since){
    return !state||since===state[0]?null:state;
}
function detachHost(){
    if(!active?.host)return;
    active.host.removeEventListener('click',active.click,true);
    active.host.remove();
    active.host=null;
}
function release(){
    detachHost();
    document.removeEventListener('fullscreenchange',onFullscreen,true);
    active=null;
}
function restore(){
    if(!active||document.fullscreenElement)return false;
    const started=active.started;
    release();
    if(started)window.oprawaPause?.();
    watch();
    return true;
}
function onFullscreen(){
    if(active?.started&&!document.fullscreenElement)restore();
}
function site(){
    quiet();
    release();
    mode=0;
    state=loadingMore=null;
    return true;
}
function scroll(node){
    node.scrollIntoView({block:'center',behavior:'instant'});
}
function open(p){
    if(!post(p)||!document.body||document.fullscreenElement)return false;
    const box=scan(p).match?.player;
    if(!box?.isConnected)return false;
    quiet();
    const host=document.createElement('div');
    host.style.cssText='all:initial!important;position:fixed!important;inset:0!important;z-index:2147483647!important;display:block!important;opacity:0!important;pointer-events:auto!important';
    const action=active={host,started:false};
    action.click=e=>{
        if(!e.isTrusted||active!==action||action.started||!host.isConnected)return;
        e.preventDefault();e.stopPropagation();
        detachHost();
        const current=scan(p).match?.player;
        if(!current?.isConnected){restore();return;}
        action.started=true;
        const failed=()=>{if(active===action)restore()};
        try{
            if(current!==box)scroll(current);
            const player=shadow(current);
            const play=$(player,'.playButton')||$(current,'[class*="VideoPlayerContainer-"][class*="_playBu"]')||$(current,coverSel);
            window.oprawaWatch?.();
            // The same real touch starts playback and requests fullscreen, even while buffering.
            try{
                if(play)play.click();
                else {const v=$(player,'video');if(v?.paused)v.play().catch(()=>{});}
                window.oprawaActivate?.(player);
            }finally{
                current.requestFullscreen().catch(failed);
            }
        }catch(_){failed()}
    };
    scroll(box);
    host.addEventListener('click',action.click,true);
    document.addEventListener('fullscreenchange',onFullscreen,true);
    document.body.appendChild(host);
    return true;
}
function cmd(key,p){
    if(key==='site')return site();
    if(!mode)return false;
    if(key==='restore')return restore();
    if(key==='sleep'||key==='away'){
        away=true;
        clearTimeout(preload);
        if(key==='sleep'){sleeping=true;quiet();}
        if(active&&!document.fullscreenElement)restore();
        return true;
    }
    if(key==='here'){
        away=false;
        if(sleeping){sleeping=false;watch();}
        return true;
    }
    if(active||sleeping||away||!state)return false;
    if(key==='more'){
        if(mode===9||['more','loading','login','end'].includes(state[1]))return false;
        loadingMore=new Set(state[2].map(r=>r[0]));
        watch();
        window.scrollTo(0,document.documentElement.scrollHeight);
        return true;
    }
    if(!state[2].some(r=>r[0]===p))return false;
    if(key==='open')return open(p);
    if(key==='focus'){
        clearTimeout(preload);
        preload=setTimeout(()=>{
            if(!mode||active||sleeping||away)return;
            const item=scan(p).match;
            const target=item?.player||item?.box;
            if(target?.isConnected&&!shadow(target)){
                scroll(target);
                schedule();
            }
        },180);
        return true;
    }
    return false;
}
window.oprawaTv={mount,snapshot,cmd,site,restore};
})();
