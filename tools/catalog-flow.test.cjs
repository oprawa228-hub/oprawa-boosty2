const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/catalog.js'), 'utf8');
const origin = 'https://boosty.to';
const post = n => '/fixture/posts/00000000-0000-0000-0000-' + String(n).padStart(12, '0');

// Only selectors needed by the synthetic feed resolve. No browser, account or network.
class Element {
    constructor(localName) {
        this.localName = localName;
        this.children = [];
        this.attrs = new Map();
        this.listeners = new Map();
        this.style = {setProperty(k, v) { this[k] = v; }};
        this.classList = {add(){}, remove(){}, toggle(){}};
        this.scrollTop = this.offsetTop = 0;
        this.offsetHeight = 130;
        this.clientHeight = 400;
    }
    get isConnected() { return this.root || !!this.parentElement?.isConnected; }
    appendChild(child) { this.children.push(child); child.parentElement = this; return child; }
    remove() {
        if (this.parentElement) this.parentElement.children = this.parentElement.children.filter(x => x !== this);
        this.parentElement = null;
    }
    replaceChildren() { for (const child of this.children) child.remove(); }
    attachShadow() { return this.appendChild(new Element('shadow')); }
    setAttribute(k,v) { this.attrs.set(k,v); }
    removeAttribute(k) { this.attrs.delete(k); }
    querySelector() { return null; }
    querySelectorAll() { return []; }
    scrollIntoView() {}
    getElementById(id) {
        if (this.id === id) return this;
        for (const child of this.children) {
            const found = child.getElementById(id);
            if (found) return found;
        }
    }
    addEventListener(name, fn, options) {
        const listeners = this.listeners.get(name) || new Map();
        listeners.set(fn, options);
        this.listeners.set(name, listeners);
    }
    removeEventListener(name, fn) { this.listeners.get(name)?.delete(fn); }
    emit(type, isTrusted = true) {
        const handlers = this.listeners.get(type);
        if (!handlers) return;
        let stop = false;
        const event = {type, isTrusted, target:this, preventDefault(){}, stopPropagation(){},
            stopImmediatePropagation(){ stop = true; }};
        for (const [fn,options] of [...handlers]) {
            if (!handlers.has(fn)) continue;
            if (options?.once) handlers.delete(fn);
            fn(event);
            if (stop) break;
        }
    }
}

function feed() {
    const calls = [], timers = new Map(), observers = new Set();
    const document = new Element('document');
    document.root = true;
    document.fullscreenElement = null;
    document.createElement = tag => new Element(tag);
    document.head = document.appendChild(new Element('head'));
    document.body = document.appendChild(new Element('body'));
    const items = document.body.appendChild(new Element('section'));
    document.querySelectorAll = sel => sel.includes('Post-') && sel.includes('_root') ? items.children : [];
    const window = {oprawaPause:() => calls.push('pause')};
    let timerId = 0;
    class MutationObserver {
        constructor(fn) {this.fn = fn;}
        observe() {observers.add(this);}
        disconnect() {observers.delete(this);}
    }
    const context = vm.createContext({window,document,MutationObserver,innerWidth:960,innerHeight:540,
        location:{origin,pathname:'/app/feed'},
        setTimeout(fn,ms){timers.set(++timerId,{fn,ms});return timerId;},
        clearTimeout(id){timers.delete(id);}});
    vm.runInContext(source,context);
    const tv = window.oprawaTv;
    vm.runInContext(source,context);
    assert.equal(window.oprawaTv,tv);
    return {
        calls,document,items,tv,
        get host(){return document.body.children.find(e=>e!==items);},
        add(n,tag,{video=true, fail=false, external=false}={}) {
            const item = items.appendChild(new Element('article'));
            const box = video ? item.appendChild(new Element('div')) : null;
            const link = {origin:external?'https://other.invalid':origin,pathname:post(n)};
            item.querySelector = s => {
                if (s.includes('a[href*="/posts/"]')) return link;
                if (s.includes('VideoPlayerContainer-') && s.includes('_root')) return box;
                if (s.includes('_title')) return {textContent:'Fixture '+n};
                return null;
            };
            if (!box) return {item};
            const play = {click:()=>calls.push(tag+':play')};
            box.querySelector = s => s.includes('_playBu') ? play : null;
            box.requestFullscreen = () => {
                calls.push(tag+':fullscreen');
                if (fail || !box.isConnected) return Promise.reject(new Error('unavailable'));
                document.fullscreenElement=box;
                document.emit('fullscreenchange');
                return Promise.resolve();
            };
            return {box,item};
        },
        mount(index=0){ assert.equal(tv.mount(1,index,'',''),true); },
        redraw(){
            for (const o of observers) o.fn();
            for (const [id,t] of [...timers]) {
                if (t.ms>=1000) continue;
                timers.delete(id);
                t.fn();
            }
        },
        exit(){document.fullscreenElement=null;document.emit('fullscreenchange');}
    };
}

test('foreign origins never install the TV script or touch the page',()=>{
    const window = {};
    for (const foreign of ['https://other.invalid','https://boosty.to.other.invalid','http://boosty.to']) {
        // Even referencing document here would throw.
        vm.runInNewContext(source,{window,location:{origin:foreign}});
        assert.deepEqual(Object.keys(window),[]);
    }
});

test('OK only arms the selected video. Its trusted touch enters fullscreen once, back restores focus',()=>{
    const f=feed();
    f.add(1,'first');
    const second=f.add(2,'second');
    f.mount();
    f.host.emit('click');
    f.tv.cmd(20);
    assert.deepEqual(Array.from(f.tv.cmd('star')).slice(0,4),[5,1,2,post(2)]);
    assert.deepEqual(Array.from(f.tv.cmd(23)).slice(0,4),[3,1,2,post(2)]);
    assert.deepEqual(f.calls,[]);
    f.host.emit('click');
    assert.deepEqual(f.calls,['second:play','second:fullscreen']);
    assert.equal(f.document.fullscreenElement,second.box);
    assert.equal(f.host.style.display,'none');
    f.tv.cmd('restore');
    assert.equal(f.host.style.display,'none');
    f.exit();
    f.tv.cmd('restore');
    assert.equal(f.host.style.display,'block');
    assert.equal(second.box.attrs.has('data-oprawa-view'),false);
    assert.deepEqual(f.calls,['second:play','second:fullscreen','pause']);
    assert.equal(f.tv.cmd('star')[3],post(2));
    f.host.emit('click');
    assert.equal(f.calls.length,3);
});

for (const observed of [false,true]) test('same post re-rendered before OK resolves its new player, observed='+observed,()=>{
    const f=feed();
    const old=f.add(1,'old');
    f.mount();
    old.item.remove();
    f.add(1,'new');
    if(observed) f.redraw();
    assert.equal(f.tv.cmd(23)[0],3);
    f.host.emit('click');
    assert.deepEqual(f.calls,['new:play','new:fullscreen']);
});

test('a replaced post is resolved by its original path between OK and the browser touch',()=>{
    const f=feed();
    const old=f.add(1,'old');
    f.mount();
    f.tv.cmd(23);
    old.item.remove();
    f.add(9,'unrelated');
    f.add(1,'new');
    f.host.emit('click');
    assert.deepEqual(f.calls,['new:play','new:fullscreen']);
});

test('synthetic clicks cannot grant or consume the trusted action',()=>{
    const f=feed();
    f.add(1,'item');
    f.mount();
    f.tv.cmd(23);
    f.host.emit('click',false);
    assert.deepEqual(f.calls,[]);
    f.host.emit('click');
    assert.deepEqual(f.calls,['item:play','item:fullscreen']);
});

test('rapid repeated OK cannot queue two fullscreen requests for the same touch',()=>{
    const f=feed();
    f.add(1,'item');
    f.mount();
    f.tv.cmd(23);
    f.tv.cmd(23);
    f.host.emit('click');
    assert.deepEqual(f.calls,['item:play','item:fullscreen']);
});

test('switching to the website cancels any outstanding split OK gesture',()=>{
    const f=feed();
    const {box}=f.add(1,'item');
    f.mount();
    const host=f.host;
    f.tv.cmd(23);
    f.tv.cmd('site');
    assert.equal(host.isConnected,false);
    assert.equal(box.attrs.has('data-oprawa-view'),false);
    host.emit('click');
    assert.equal(f.tv.cmd(23)[0],0);
    assert.deepEqual(f.calls,[]);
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
    assert.equal(f.tv.cmd(23)[0],3);
    assert.deepEqual(f.calls,[]);
    f.host.emit('click');
    assert.deepEqual(f.calls,['shadow:play','item:fullscreen']);
    assert.equal(inspected,false);
});

test('non-video records use the website and off-origin links are never selected',()=>{
    const f=feed();
    f.add(1,'foreign',{external:true});
    f.add(2,'text',{video:false});
    f.mount();
    assert.deepEqual(Array.from(f.tv.cmd(23)).slice(0,4),[4,0,1,post(2)]);
    f.host.emit('click');
    assert.deepEqual(f.calls,[]);
});

test('failed fullscreen restores the catalog without another request',async()=>{
    const f=feed();
    const {box}=f.add(1,'item',{fail:true});
    f.mount();
    f.tv.cmd(23);
    f.host.emit('click');
    await new Promise(resolve=>setImmediate(resolve));
    assert.equal(f.host.style.display,'block');
    assert.equal(box.attrs.has('data-oprawa-view'),false);
    assert.equal(f.calls.filter(x=>x.endsWith(':fullscreen')).length,1);
    assert.equal(f.tv.cmd('star')[3],post(1));
});
