const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/catalog.js'), 'utf8');
const origin = 'https://boosty.to';
const post = n => '/fixture/posts/00000000-0000-0000-0000-' + String(n).padStart(12, '0');
const image = n => 'https://images.invalid/'+n+'.jpg';

// Synthetic pages only. No account, media, browser or network.
class Element {
    constructor(localName) {
        this.localName = localName;
        this.children = [];
        this.listeners = new Map();
        this.style = {};
        this.scrolls = 0;
    }
    get isConnected() { return this.root || !!this.parentElement?.isConnected; }
    appendChild(child) { this.children.push(child); child.parentElement = this; return child; }
    remove() {
        if (this.parentElement) this.parentElement.children = this.parentElement.children.filter(x => x !== this);
        this.parentElement = null;
    }
    querySelector() { return null; }
    querySelectorAll() { return []; }
    scrollIntoView() { this.scrolls++; }
    addEventListener(name, fn) {
        const listeners = this.listeners.get(name) || new Set();
        listeners.add(fn);
        this.listeners.set(name, listeners);
    }
    removeEventListener(name, fn) { this.listeners.get(name)?.delete(fn); }
    emit(type, isTrusted = true, target = this) {
        for (const fn of [...this.listeners.get(type)||[]])
            fn({type, isTrusted, target, preventDefault(){}, stopPropagation(){}});
    }
}
function feed(pathname='/app/feed') {
    const calls = [], timers = new Map(), observers = new Set(), subscriptions = [], buttons = [];
    const document = new Element('document');
    document.root = true;
    document.fullscreenElement = null;
    document.createElement = tag => new Element(tag);
    document.documentElement = document.appendChild(new Element('html'));
    document.documentElement.scrollHeight = 1234;
    document.head = document.documentElement.appendChild(new Element('head'));
    document.body = document.documentElement.appendChild(new Element('body'));
    const items = document.body.appendChild(new Element('section'));
    document.querySelectorAll = sel => sel.includes('Post-') && sel.includes('_root') ? items.children :
        sel.includes('SettingsSubscriptions-') ? subscriptions : sel==='button,a' ? buttons : [];
    const window = {oprawaPause:() => calls.push('pause'),scrollTo:(x,y)=>calls.push('scroll:'+y)};
    let timerId = 0;
    class MutationObserver {
        constructor(fn) {this.fn = fn;this.targets=new Map();}
        observe(node,opts) {this.targets.set(node,opts);observers.add(this);}
        disconnect() {this.targets.clear();observers.delete(this);}
    }
    const context = vm.createContext({window,document,MutationObserver,URL,location:{origin,pathname},
        setTimeout(fn,ms){timers.set(++timerId,{fn,ms});return timerId;},
        clearTimeout(id){timers.delete(id);}});
    vm.runInContext(source,context);
    const tv = window.oprawaTv;
    vm.runInContext(source,context);
    assert.equal(window.oprawaTv,tv);
    return {
        calls,document,items,tv,timers,observers,buttons,
        get host(){return document.body.children.find(e=>e!==items);},
        add(n,tag,{video=true, fail=false, external=false, unlinked=false}={}) {
            const item = items.appendChild(new Element('article'));
            const box = video ? item.appendChild(new Element('div')) : null;
            const link = {origin:external?'https://other.invalid':origin,pathname:post(n)};
            const title = {textContent:'Fixture '+n};
            const who = {textContent:'Fixture Author'};
            const date = {textContent:'Today'};
            const cover = new Element('div');
            const avatar = new Element('img');
            item.querySelector = s => {
                if (s.includes('a[href*="/posts/"]')) return unlinked?null:link;
                if (s.includes('VideoPlayerContainer-') && s.includes('_root')) return box;
                if (s.includes('_preview')) return cover;
                if (s.includes('_title')) return title;
                if (s==='a[class*="_author"]') return who;
                if (s.includes('CreatedAt-')) return date;
                if (s.startsWith('[class*="Avatar-"]')) return avatar;
                return null;
            };
            if (box) {
                const play = {click:()=>calls.push(tag+':play')};
                box.querySelector = s => s.includes('_playBu') ? play : null;
                box.requestFullscreen = () => {
                    calls.push(tag+':fullscreen');
                    if (fail || !box.isConnected) return Promise.reject(new Error('unavailable'));
                    document.fullscreenElement=box;
                    document.emit('fullscreenchange');
                    return Promise.resolve();
                };
            }
            return {box,item,link,title,who,date,cover,avatar};
        },
        sub(p,name,domain=origin){
            const card=new Element('article');
            card.querySelector=s=>s==='img'?{localName:'img',currentSrc:image(1)}:{textContent:name};
            subscriptions.push({origin:domain,pathname:p,closest:()=>card});
        },
        mount(section=1){ assert.equal(tv.mount(section),true); },
        snapshot(since=0){return JSON.parse(JSON.stringify(tv.snapshot(since)));},
        flush(deadline=false){
            for(const [id,t] of [...timers]){
                if (!timers.has(id)||(t.ms>=1000)!==deadline) continue;
                timers.delete(id);
                t.fn();
            }
        },
        redraw(...changes){ for(const o of observers) o.fn(changes); this.flush(); },
        exit(){document.fullscreenElement=null;document.emit('fullscreenchange');}
    };
}
test('foreign origins never install the TV script or touch the page',()=>{
    const window = {};
    for (const foreign of ['https://other.invalid','https://boosty.to.other.invalid','http://boosty.to']) {
        vm.runInNewContext(source,{window,location:{origin:foreign}});
        assert.deepEqual(Object.keys(window),[]);
    }
});
test('native catalog has no DOM, reports only new revisions and refreshes late metadata',()=>{
    const f=feed();
    f.mount();
    const [rev,status,rows]=f.snapshot();
    assert.ok(Number.isInteger(rev)&&rev>0);
    assert.equal(status,'loading');
    assert.deepEqual(rows,[]);
    const a=f.add(1,'first');
    f.add(1,'duplicate');
    f.add(2,'other',{external:true});
    f.redraw({type:'childList'});
    const [v,s,list]=f.snapshot(rev);
    assert.equal(s,'ready');
    assert.deepEqual(list,[[post(1),'Fixture 1','Fixture Author','Today',true,'','']]);
    assert.equal(f.host,undefined);
    assert.equal(f.document.head.children.length,0);
    f.redraw();
    assert.equal(f.snapshot(v),null);
    a.cover.style.backgroundImage='url("'+image(1)+'")';
    a.avatar.currentSrc=image(2);
    a.who.textContent=' New  Name ';
    a.date.textContent='Later';
    f.document.emit('load',true,a.avatar);
    f.flush();
    const [changed,,updated]=f.snapshot(v);
    assert.deepEqual(updated,[[post(1),'Fixture 1','New Name','Later',true,image(1),image(2)]]);
    a.avatar.currentSrc=image(3);
    f.redraw({type:'attributes',attributeName:'src'});
    assert.equal(f.snapshot(changed)[2][0][6],image(3));
});
test('a late shadow preview updates through its own observation and detaches on site',()=>{
    const f=feed();
    const {item}=f.add(1,'first');
    const container=new Element('div');
    container.matches=s=>s.includes('.container');
    const shadowRoot={querySelector:s=>s==='.container'?container:null};
    const query=item.querySelector;
    item.querySelector=s=>s==='.shadow-root-container'?{shadowRoot}:query(s);
    f.mount();
    const [before,,list]=f.snapshot();
    assert.equal(list[0][5],'');
    const [observer]=f.observers;
    assert.ok(observer.targets.get(shadowRoot).attributeFilter.includes('style'));
    container.style.backgroundImage='url("'+image(1)+'")';
    f.redraw({type:'attributes',attributeName:'style',target:container});
    assert.equal(f.snapshot(before)[2][0][5],image(1));
    f.tv.site();
    assert.equal(observer.targets.size,0);
});
test('remount while exiting fullscreen returns a loading revision before ready',()=>{
    const f=feed();
    const a=f.add(1,'first');
    f.document.fullscreenElement=a.box;
    f.mount();
    const [v,status]=f.snapshot();
    assert.equal(status,'loading');
    f.exit();
    f.flush();
    assert.equal(f.snapshot(v)[1],'ready');
});
test('mount switches between authors, videos, posts and subscriptions with one observer',()=>{
    const f=feed();
    f.add(1,'text',{video:false});
    f.add(2,'video');
    f.sub('/any.name/','Name');
    f.sub('/any.name','Other');
    f.sub('/bad','Other','https://other.invalid');
    f.sub('/settings','Settings');
    f.mount(8);
    const [v,,posts]=f.snapshot();
    assert.deepEqual(posts.map(r=>r[4]),[false,true]);
    assert.equal(f.tv.cmd('open',post(1)),false);
    f.mount(3);
    assert.deepEqual(f.snapshot(v)[2].map(r=>r[0]),[post(2)]);
    f.mount(2);
    assert.deepEqual(f.snapshot()[2],[['/any.name','Name','Name','',false,'',image(1)]]);
    assert.equal(f.tv.cmd('open','/any.name'),false);
    assert.equal(f.observers.size,1);
    assert.equal(f.host,undefined);
    assert.deepEqual(f.calls,[]);
});
test('direct publication can omit its own link but never inherits foreign links',()=>{
    const f=feed(post(1));
    const a=f.add(1,'foreign',{external:true});
    f.mount(9);
    assert.deepEqual(f.snapshot()[2],[]);
    a.item.remove();
    f.add(1,'own',{unlinked:true});
    f.redraw();
    assert.equal(f.snapshot()[2][0][0],post(1));
});
test('empty, login and late content change status without remounting',()=>{
    for(const [pathname,expected] of [['/','login'],['/app/feed','empty']]){
        const f=feed(pathname);
        f.mount();
        f.flush(true);
        assert.equal(f.snapshot()[1],expected);
        f.add(1,'late');
        f.redraw();
        assert.equal(f.snapshot()[1],'ready');
    }
    const f=feed();
    f.buttons.push({textContent:'Войти'});
    f.mount();
    f.flush(true);
    assert.equal(f.snapshot()[1],'login');
});
test('load more can discover first video, stops at deadline and accepts late results',()=>{
    const f=feed();
    f.add(1,'text',{video:false});
    f.mount(3);
    assert.equal(f.snapshot()[1],'empty');
    assert.equal(f.tv.cmd('more'),true);
    assert.equal(f.snapshot()[1],'more');
    assert.equal(f.tv.cmd('more'),false);
    f.add(2,'video');
    f.redraw();
    assert.equal(f.snapshot()[1],'ready');
    assert.equal(f.tv.cmd('more'),true);
    assert.deepEqual(f.calls,['scroll:1234','scroll:1234']);
    f.flush(true);
    assert.equal(f.snapshot()[1],'end');
    assert.equal(f.tv.cmd('more'),false);
    f.add(3,'late');
    f.redraw();
    assert.equal(f.snapshot()[1],'ready');
});
test('long feeds are capped by both row count and serialized character count',()=>{
    for(const heavy of [false,true]){
        const f=feed();
        for(let i=1;i<=140;i++){
            const item=f.add(i,'row');
            if(heavy){
                item.avatar.currentSrc=image(i).padEnd(2048,'x');
                item.cover.style.backgroundImage='url("'+item.avatar.currentSrc+'")';
            }
        }
        f.mount();
        const data=f.snapshot();
        assert.equal(data[1],'end');
        assert.ok(JSON.stringify(data).length<=256*1024);
        assert.ok(heavy?data[2].length>0&&data[2].length<120:data[2].length===120);
        assert.equal(f.tv.cmd('open',post(140)),false);
    }
});
test('only latest focus preloads, away and sleep cancel pending work, here resumes updates',()=>{
    const f=feed();
    const a=f.add(1,'first'),b=f.add(2,'second');
    f.mount();
    assert.equal(f.tv.cmd('focus',post(8)),false);
    f.tv.cmd('focus',post(1));
    f.tv.cmd('focus',post(2));
    f.flush();
    assert.equal(a.box.scrolls,0);
    assert.equal(b.box.scrolls,1);
    f.tv.cmd('focus',post(1));
    f.tv.cmd('away');
    f.flush();
    assert.equal(a.box.scrolls,0);
    assert.equal(f.tv.cmd('open',post(1)),false);
    f.tv.cmd('here');
    f.tv.cmd('focus',post(1));
    f.tv.cmd('sleep');
    assert.equal(f.observers.size,0);
    assert.equal(f.timers.size,0);
    f.add(3,'late');
    f.redraw();
    assert.equal(f.snapshot()[2].length,2);
    f.tv.cmd('here');
    assert.equal(f.snapshot()[2].length,3);
    assert.deepEqual(f.calls,[]);
});
test('OK only arms the selected video. Its trusted touch enters fullscreen once, back restores',()=>{
    const f=feed();
    f.add(1,'first');
    const second=f.add(2,'second');
    f.mount();
    assert.equal(f.tv.cmd('open',post(2)),true);
    assert.equal(f.tv.cmd('open',post(1)),false);
    const host=f.host;
    assert.deepEqual(f.calls,[]);
    host.emit('click',false);
    assert.deepEqual(f.calls,[]);
    host.emit('click');
    host.emit('click');
    assert.deepEqual(f.calls,['second:play','second:fullscreen']);
    assert.equal(f.document.fullscreenElement,second.box);
    assert.equal(f.host,undefined);
    f.tv.cmd('restore');
    assert.equal(f.observers.size,0);
    f.exit();
    f.tv.cmd('restore');
    assert.equal(f.observers.size,1);
    assert.deepEqual(f.calls,['second:play','second:fullscreen','pause']);
    assert.equal(f.snapshot()[2][1][0],post(2));
    host.emit('click');
    assert.equal(f.calls.length,3);
});
for (const stage of ['observed','unobserved','before touch','recycled node'])test('use the original path after replacement, '+stage,()=>{
    const f=feed();
    const old=f.add(1,'old');
    f.mount();
    const armed=stage==='before touch'||stage==='recycled node';
    if(armed)assert.equal(f.tv.cmd('open',post(1)),true);
    if(stage==='recycled node')old.link.pathname=post(8);
    else old.item.remove();
    f.add(9,'unrelated');
    f.add(1,'new');
    if(stage==='observed')f.redraw();
    if(!armed)assert.equal(f.tv.cmd('open',post(1)),true);
    f.host.emit('click');
    assert.deepEqual(f.calls,['new:play','new:fullscreen']);
});
test('no adjacent video plays if selected post is gone by the time the touch arrives',()=>{
    const f=feed();
    const a=f.add(1,'old');
    f.mount();
    f.tv.cmd('open',post(1));
    a.link.pathname=post(2);
    f.host.emit('click');
    assert.equal(f.host,undefined);
    assert.deepEqual(f.calls,[]);
    assert.equal(f.tv.cmd('open',post(1)),false);
});
for(const command of ['site','restore','away','sleep','remount'])test(command+' cancels an outstanding split OK gesture',()=>{
    const f=feed();
    f.add(1,'item');
    f.mount();
    f.tv.cmd('open',post(1));
    const host=f.host;
    if(command==='remount')f.mount();
    else f.tv.cmd(command);
    assert.equal(host.isConnected,false);
    host.emit('click');
    assert.deepEqual(f.calls,[]);
    if(command==='site'){
        assert.equal(f.snapshot(),null);
        assert.equal(f.observers.size,0);
        assert.equal(f.timers.size,0);
        for(const handlers of f.document.listeners.values())assert.equal(handlers.size,0);
        assert.equal(f.tv.cmd('open',post(1)),false);
    }
});
test('the official shadow button works without media readiness or playback status',()=>{
    const f=feed();
    const {box}=f.add(1,'item');
    let inspected=false;
    const shadowRoot={querySelector:s=>{
        if(s==='.playButton')return {click:()=>f.calls.push('shadow:play')};
        if(s==='video')return new Proxy({}, {get(){ inspected=true; throw Error('not ready'); }});
        return null;
    }};
    box.querySelector=s=>s==='.shadow-root-container'?{shadowRoot}:null;
    f.mount();
    assert.equal(f.tv.cmd('open',post(1)),true);
    assert.deepEqual(f.calls,[]);
    f.host.emit('click');
    assert.deepEqual(f.calls,['shadow:play','item:fullscreen']);
    assert.equal(inspected,false);
});
test('failed fullscreen restores the catalog without another request',async()=>{
    const f=feed();
    f.add(1,'item',{fail:true});
    f.mount();
    f.tv.cmd('open',post(1));
    f.host.emit('click');
    await new Promise(resolve=>setImmediate(resolve));
    assert.equal(f.host,undefined);
    assert.deepEqual(f.calls,['item:play','item:fullscreen','pause']);
    assert.equal(f.observers.size,1);
    assert.equal(f.snapshot()[2][0][0],post(1));
});
test('a late rejection from the previous mount cannot cancel another pending touch',async()=>{
    const f=feed();
    f.add(1,'old',{fail:true});
    f.add(2,'new');
    f.mount();
    f.tv.cmd('open',post(1));
    f.host.emit('click');
    f.mount();
    f.tv.cmd('open',post(2));
    await new Promise(resolve=>setImmediate(resolve));
    f.host.emit('click');
    assert.deepEqual(f.calls,['old:play','old:fullscreen','new:play','new:fullscreen']);
});
