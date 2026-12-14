const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const script = require('node:path').join(__dirname, '../app/src/main/assets/playback.js');
const body = fs.existsSync(script) ? fs.readFileSync(script, 'utf8') : '';

function video() {
    return {tagName:'VIDEO',paused:false,ended:false,currentTime:8,readyState:4,
        videoWidth:1280,videoHeight:720,seeking:false,duration:600,
        buffered:{length:2,start:i=>[4,14][i],end:i=>[10.5,91][i]},
        getVideoPlaybackQuality:()=>({totalVideoFrames:700, droppedVideoFrames:11}),
        play(){this.paused=false;return Promise.resolve();},
        pause(){this.paused=true;},
        get src(){throw Error('must never read stream address')},
        get currentSrc(){throw Error('must never read stream address')},
        get textContent(){throw Error('must never read page contents')}};
}

function page(origin='https://boosty.to') {
    const hooks = {}, a=video(), b=video();
    let tick=100;
    const document = {fullscreenElement:null,querySelectorAll:()=>[a,b],
        addEventListener(name,fn){ (hooks[name]??=[]).push(fn); }};
    const window={};
    const context={window,document,location:{origin},performance:{now:()=>tick}};
    vm.runInNewContext(body,context);
    vm.runInNewContext(body,context);
    return {a,b,document,window,wait:ms=>tick+=ms,
        read(){return window.oprawaPlayback?.() ?? null;},
        send(name,target=a){for(const callback of hooks[name]||[])callback({target,type:name});}};
}

test('buffer stops at a gap, unrelated future ranges never count',()=>{
    const p=page();p.send('playing');
    assert.deepEqual(Array.from(p.read()??[]),[1280,720,25,11,700,0,0,0]);
    p.a.currentTime=12;
    assert.equal(p.read()[2],0);
});
test('only an explicit TV launch starts with sound, user mute afterwards is respected',()=>{
    const p=page();p.a.muted=true;
    p.a.hasAttribute=n=>n==='data-oprawa-view';
    p.document.fullscreenElement=p.a;p.send('fullscreenchange');
    assert.equal(p.a.muted,true);
    p.window.oprawaWatch();p.send('playing');
    assert.equal(p.a.muted,false);
    p.a.muted=true;p.send('waiting');p.send('playing');
    assert.equal(p.a.muted,true);
});
test('quality controls use only existing menu buttons in the fullscreen player',()=>{
    const p=page(), hits=[];
    const label=textContent=>({textContent,childElementCount:0,click:()=>hits.push(textContent),
        getClientRects:()=>[1],getBoundingClientRect:()=>({width:200})});
    const menu=(...names)=>({...label(''),querySelectorAll:()=>names.map(label)});
    const root={querySelector:s=>s==='.settings-icon-wrapper'?label('gear'):null,
        querySelectorAll:s=>s==='.settings-menu'?[menu('Настройки','Качество')]:[]};
    assert.equal(p.window.oprawaQuality('480',0),-1);
    p.document.fullscreenElement={querySelector:s=>s==='.shadow-root-container'?{shadowRoot:root}:null};
    assert.equal(p.window.oprawaQuality('bad',0),-1);
    assert.equal(p.window.oprawaQuality('480',1),2);
    root.querySelectorAll=s=>s==='.sub-menu'?[menu('Автоматически','Другое (720p60)')]:[];
    assert.equal(p.window.oprawaQuality('480',2),3);
    root.querySelectorAll=s=>s==='.sub-menu'?[menu('1080p60','720p60','480p')]:[];
    assert.equal(p.window.oprawaQuality('480',3),10);
    assert.equal(p.window.oprawaQuality('720',3),10);
    assert.deepEqual(hits,['Качество','Другое (720p60)','480p','720p60']);
});
test('explicit sound activation is scoped to the current player',()=>{
    const p=page();p.a.muted=true;p.a.paused=true;const root={querySelector:()=>p.a};
    p.window.oprawaActivate(root);assert.equal(p.a.paused,true);
    p.window.oprawaWatch();p.window.oprawaActivate(root);
    assert.equal(p.a.paused,false);assert.equal(p.a.muted,false);
});
test('stalls count once and exclude startup, pause and seeking',()=>{
    const p=page();p.send('play');p.send('waiting');p.wait(2000);p.send('playing');
    p.send('waiting');p.wait(500);p.send('waiting');p.wait(1000);
    assert.deepEqual(Array.from(p.read()??[]).slice(5),[1,15,1]);
    p.send('playing');p.send('seeking');p.send('waiting');p.wait(900);p.send('playing');
    p.send('pause');p.send('waiting');p.wait(500);p.send('playing');
    assert.deepEqual(Array.from(p.read()).slice(5),[1,15,0]);
    p.send('emptied');p.send('playing');
    assert.deepEqual(Array.from(p.read()).slice(5),[0,0,0]);
});
test('fullscreen video wins over concurrent playback and is never paused by the guard',()=>{
    const p=page();p.send('playing');p.document.fullscreenElement=p.a;
    p.send('fullscreenchange',p.document);
    assert.equal(p.a.paused,false);
    assert.equal(p.b.paused,true);
    p.b.paused=false;p.send('play',p.b);
    assert.equal(p.b.paused,true);
    p.document.fullscreenElement=null;p.b.paused=false;p.send('play',p.b);
    assert.equal(p.b.paused,false);
});
test('no full screen target, no intervention. External origins remain untouched',()=>{
    const p=page();p.send('playing');p.send('play',p.b);
    assert.equal(p.a.paused || p.b.paused,false);
    const q=page('https://example.org');q.send('playing');q.document.fullscreenElement=q.a;q.send('fullscreenchange');
    assert.equal(q.read(),null);assert.equal(q.b.paused,false);
});

test('a fullscreen container hosts the actual video inside an open shadow tree',()=>{
    const p=page(), movie=video(), handlers={};
    movie.videoWidth=1920;movie.videoHeight=1080;
    const shadow={querySelectorAll:s=>s==='video'?[movie]:[],
        addEventListener:(name,fn)=>{handlers[name]=fn;}};
    const wrapper={tagName:'DIV',contains:()=>false,querySelectorAll:s=>s==='*'?[{shadowRoot:shadow}]:[]};
    p.document.fullscreenElement=wrapper;
    p.send('fullscreenchange',p.document);
    assert.deepEqual(Array.from(p.read()??[]).slice(0,2),[1920,1080]);
    assert.equal(p.a.paused,true);
    assert.equal(movie.paused,false);
    assert.deepEqual(Array.from(p.window.oprawaControl('forward')),[18,600,0,91,0]);
    assert.equal(movie.currentTime,18);
    assert.equal(p.a.currentTime,8);
    handlers.waiting({type:'waiting',target:movie});p.wait(3300);
    assert.deepEqual(Array.from(p.read()).slice(5),[1,33,1]);
    p.document.fullscreenElement=null;p.send('fullscreenchange',p.document);
    p.window.oprawaPause();
    assert.equal(movie.paused,true);
});

function fullscreen() {
    const p=page();
    p.document.fullscreenElement=p.a;
    p.send('fullscreenchange');
    return p;
}

test('TV keys apply only to the fullscreen Boosty movie and never recent inline playback',()=>{
    const p=page(), q=page('https://example.com');
    assert.equal(q.window.oprawaControl,undefined);
    for (const cmd of ['info','pause','play','toggle','back','forward',130]) {
        assert.equal(p.window.oprawaControl(cmd),null);
    }
    assert.equal(p.a.paused,false);
    assert.equal(p.b.paused,false);
    assert.equal(p.a.currentTime,8);
    assert.equal(p.b.currentTime,8);
    p.document.fullscreenElement=p.a;
    p.send('fullscreenchange');
    p.document.fullscreenElement=null;
    p.send('fullscreenchange');
    assert.equal(p.window.oprawaControl('toggle'),null);
    assert.equal(p.a.paused,false);
});

test('toggle, pause and play emit only well-defined numeric samples',()=>{
    const {window:w,a,b}=fullscreen();
    assert.deepEqual(Array.from(w.oprawaControl('info')),[8,600,0,10,0]);
    assert.deepEqual(Array.from(w.oprawaControl('toggle')),[8,600,1,10,0]);
    assert.equal(a.paused,true);
    assert.equal(w.oprawaControl('pause')[2],1);
    assert.equal(w.oprawaControl('play')[2],0);
    assert.equal(a.paused,false);
    assert.equal(b.paused,true);
    a.currentTime=12.8;
    a.seeking=true;
    assert.deepEqual(Array.from(w.oprawaControl('info')),[12,600,0,12,1]);
});

test('seek clamps at film boundaries, explicit resume never autoplays or touches fullscreen',()=>{
    const {window:w,a,document:d}=fullscreen();
    assert.equal(w.oprawaControl('back')[0],0);
    assert.equal(w.oprawaControl('forward')[0],10);
    a.pause();
    assert.deepEqual(Array.from(w.oprawaControl(598)),[598,600,1,598,0]);
    assert.equal(w.oprawaControl('forward')[0],600);
    assert.equal(w.oprawaControl('back')[0],590);
    assert.equal(a.paused,true);
    assert.equal(d.fullscreenElement,a);
    for (const invalid of [-1,600,900,Infinity,NaN,null,undefined,'32','cancel',{}]) {
        assert.equal(w.oprawaControl(invalid),null);
        assert.equal(a.currentTime,590);
    }
});

test('unbounded live video and missing metadata can be paused but never seek or resume',()=>{
    const {window:w,a}=fullscreen();
    for (const duration of [NaN,Infinity,0]) {
        a.duration=duration;
        assert.equal(w.oprawaControl('pause')[2],1);
        assert.deepEqual(Array.from(w.oprawaControl('info')),[8,0,1,10,0]);
        for (const cmd of ['back','forward',3]) assert.equal(w.oprawaControl(cmd),null);
        assert.equal(a.currentTime,8);
    }
});

test('a late or replaced video in nested shadow roots can be controlled on the next key',()=>{
    const p=page(), first=video(), second=video();
    let active=[];
    const leaf={querySelectorAll:s=>s==='video'?active:[],addEventListener(){}};
    const branch=shadowRoot=>({querySelectorAll:s=>s==='*'?[{shadowRoot}]:[],addEventListener(){}});
    p.document.fullscreenElement=branch(branch(leaf));
    p.send('fullscreenchange');
    assert.equal(p.window.oprawaControl('info'),null);
    active=[first];
    assert.equal(p.window.oprawaControl('forward')[0],18);
    first.isConnected=false;
    active=[second];
    assert.equal(p.window.oprawaControl('forward')[0],18);
    assert.equal(second.currentTime,18);
    assert.equal(first.currentTime,18);
});

test('blocked play promises, throwing media methods and temporary metadata are safe',async()=>{
    const {window:w,a}=fullscreen();
    a.pause();
    a.play=()=>Promise.reject(new Error('blocked'));
    assert.equal(w.oprawaControl('play'),null);
    await Promise.resolve();
    a.play=()=>{throw new Error('unavailable');};
    assert.equal(w.oprawaControl('play'),null);
    a.currentTime=NaN;
    assert.equal(w.oprawaControl('info'),null);
});

test('leaving the app interrupts a pending play even before the first playing event',()=>{
    const p=fullscreen();
    p.a.pause();
    p.send('pause',p.a);
    p.a.readyState=1;
    p.window.oprawaControl('play');
    assert.equal(p.a.paused,false);
    p.window.oprawaPause();
    assert.equal(p.a.paused,true);
});
