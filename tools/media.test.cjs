const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/media.js'), 'utf8');
const site = 'https://boosty.to';
const api = 'https://api.boosty.to';
const id = n => '00000000-0000-0000-0000-' + String(n).padStart(12, '0');
const route = (n = 1) => '/fixture/posts/' + id(n);
const single = api + '/v1/blog/fixture/post/' + id(1);
const feed = api + '/v1/feed/post/?limit=3';
const blog = api + '/v1/blog/fixture/post';
const media = (type = 'hls', suffix = type) => ({type, url:'https://cdn.invalid/' + suffix});
const video = (...choices) => ({type:'ok_video', playerUrls:choices});
const post = (n = 1, data = [video(media())]) => ({id:id(n), blog:{blogUrl:'fixture'}, hasAccess:true, data});
const picked = (type = 'hls') => [1, [[type, media(type).url]]];
const settle = () => new Promise(resolve => setImmediate(resolve));

// Only fake transports are provided. URL parses strings, no real requests can be sent.
function page({origin = site, frame = false, hasFetch = true, hasXhr = true, document} = {}) {
    let now = 10000000;
    const calls = [], events = new Map(), queue = [];
    const window = {
        addEventListener(name, fn) {
            if (!events.has(name)) events.set(name, []);
            events.get(name).push(fn);
        }
    };
    window.top = frame ? {} : window;
    function fetch(...args) {
        calls.push({kind:'fetch', args, receiver:this});
        assert.ok(queue.length, 'unexpected additional request');
        return queue.shift();
    }
    class Xhr extends EventTarget {
        send(...args) { calls.push({kind:'xhr', args, receiver:this}); }
        finish(body, {url = single, status = 200, type = 'json', text} = {}) {
            this.responseURL = url;
            this.status = status;
            this.responseType = type;
            this.response = type === 'json' ? body : null;
            this.responseText = text ?? JSON.stringify(body);
            this.dispatchEvent(new Event('loadend'));
        }
    }
    const send = Xhr.prototype.send;
    if (hasFetch) window.fetch = fetch;
    if (hasXhr) window.XMLHttpRequest = Xhr;
    const context = vm.createContext({window, document, location:{origin}, URL, Date:{now:() => now},
        XMLHttpRequest:window.XMLHttpRequest});
    const install = () => vm.runInContext(source, context);
    install();
    const hooks = [window.fetch, Xhr.prototype.send, window.oprawaPick];
    install();
    assert.deepEqual([window.fetch, Xhr.prototype.send, window.oprawaPick], hooks);
    assert.equal(calls.length, 0);
    return {
        window, calls, fetch, send, Xhr, events,
        emit(name, key) { for (const fn of events.get(name) || []) fn({key}); },
        advance(ms) { now += ms; },
        pick(p = route(), index) {
            const result = window.oprawaPick(p, index);
            return result == null ? result : JSON.parse(JSON.stringify(result));
        },
        async receive(body, {url = single, ok = true, status = 200, json = () => Promise.resolve(body)} = {}) {
            let clones = 0;
            const response = {url, ok, status, clone() { clones++; return {json}; }};
            const promise = Promise.resolve(response);
            queue.push(promise);
            const request = {url:single}, options = {method:'GET'};
            const result = window.fetch(request, options);
            assert.equal(result, promise);
            assert.equal(await result, response);
            assert.equal(calls.at(-1).receiver, window);
            assert.deepEqual(calls.at(-1).args, [request, options]);
            await settle();
            return clones;
        },
        async reject() {
            const rejection = Promise.reject(new Error('synthetic failure'));
            queue.push(rejection);
            assert.equal(window.fetch(single), rejection);
            await assert.rejects(rejection, /synthetic failure/);
            await settle();
        },
        request() {
            const xhr = new Xhr();
            xhr.send(null);
            assert.equal(calls.at(-1).receiver, xhr);
            assert.deepEqual(calls.at(-1).args, [null]);
            return xhr;
        }
    };
}

test('initial post lists and single posts only use accessible videos, without sending requests', () => {
    const payload={posts:{postsList:{data:{posts:[post(),{...post(2),hasAccess:false}]}},currentPost:{data:post(3)}}};
    const p=page({document:{readyState:'complete',getElementById:name=>name==='initial-state'?
        {type:'text/plain',textContent:JSON.stringify(payload)}:null}});
    assert.deepEqual(p.pick(),picked());
    assert.equal(p.pick(route(2)),null);
    assert.deepEqual(p.pick(route(3)),picked());
    assert.equal(p.calls.length,0);
});
test('denial invalidates previous and still outstanding media offers on both transports', async()=>{
    for(const status of [401,403]) {
        const p=page();
        await p.receive(post());
        const late=p.request();
        await p.receive(null,{status,ok:false});
        late.finish(post());
        assert.equal(p.pick(),null);
        await p.receive(post());
        p.request().finish(null,{status});
        assert.equal(p.pick(),null);
    }
});
test('late denial cannot remove a newer grant', async()=>{
    const p=page();
    const late=p.request();
    await p.receive(post());
    late.finish(null,{status:403});
    assert.deepEqual(p.pick(),picked());
});
test('new access decision takes priority over late initial document', async()=>{
    let ready;
    const p=page({document:{readyState:'loading',addEventListener:(name,fn)=>{if(name==='DOMContentLoaded')ready=fn},
        getElementById:()=>({type:'text/plain',textContent:JSON.stringify({posts:{postsList:{data:{posts:[post()]}}}})})}});
    await p.receive({...post(),hasAccess:false});
    ready();
    assert.equal(p.pick(),null);
});

test('only the top-level HTTPS site is eligible and repeated installation is harmless', () => {
    for (const scenario of [{frame:true}, {origin:'http://boosty.to'}, {origin:api},
        {origin:site + '.invalid'}, {origin:'null'}, {origin:site + ':8443'}]) {
        const p = page(scenario);
        assert.equal(p.window.oprawaPick, undefined);
        assert.equal(p.window.fetch, p.fetch);
        assert.equal(p.Xhr.prototype.send, p.send);
        assert.equal(p.events.size, 0);
    }
    const p = page();
    assert.equal(p.events.get('pagehide').length, 1);
    assert.equal(p.events.get('storage').length, 1);
    assert.equal(p.pick(), null);
});

test('fetch and xhr ignore foreign final origins, lookalikes, unrelated paths and failed responses', async () => {
    const p = page();
    for (const url of ['', 'not a URL', '/v1/feed/post/', feed.replace('https:', 'http:'),
        feed.replace('boosty.to', 'boosty.to.invalid'), feed.replace('boosty.to', 'boosty.to:8443'),
        feed.replace(api, site), api + '/v1/feed/', single + '/comment/', blog + '/unexpected',
        api + '/v1/search/blog/post/', api + '/v1/blog/fixture/video_stream']) {
        assert.equal(await p.receive(post(), {url}), 0);
        p.request().finish(post(), {url});
        assert.equal(p.pick(), null);
    }
    assert.equal(await p.receive(post(), {ok:false}), 0);
    for (const status of [0, 204, 301, 401, 403, 404, 500]) p.request().finish(post(), {status});
    assert.equal(p.pick(), null);
});

test('fetch observes one clone, preserves the response and accepts post, feed and blog envelopes', async () => {
    const p = page({hasXhr:false});
    assert.equal(await p.receive(post()), 1);
    assert.deepEqual(p.pick(), picked());
    await p.receive({data:{posts:[{post:post(2)}, post(3)]}}, {url:feed});
    await p.receive({data:[post(4), {post:post(5)}]}, {url:blog});
    for (let n = 2; n <= 5; n++) assert.deepEqual(p.pick(route(n)), picked());
    assert.equal(p.calls.length, 3);
});

test('XHR handles json, text and implicit text once per send, never a binary response', () => {
    const p = page({hasFetch:false});
    const xhr = p.request();
    xhr.finish(post());
    xhr.finish(post(2));
    assert.deepEqual(p.pick(), picked());
    assert.equal(p.pick(route(2)), null);
    xhr.send();
    xhr.finish({data:{posts:[post(2)]}}, {url:feed, type:'text'});
    p.request().finish({data:[post(3)]}, {url:blog, type:''});
    assert.deepEqual(p.pick(route(2)), picked());
    assert.deepEqual(p.pick(route(3)), picked());
    p.request().finish(post(4), {url:blog, type:'arraybuffer'});
    assert.equal(p.pick(route(4)), null);
    assert.equal(p.calls.length, 4);
});

test('strict access check, a later lock revokes previous choices, reopening requires a new response', async () => {
    const p = page();
    for (const hasAccess of [undefined, null, false, 1, 'true', {}, []]) {
        await p.receive({...post(), hasAccess});
        assert.equal(p.pick(), null);
    }
    await p.receive({data:[post(),post(2)]}, {url:blog});
    assert.deepEqual(p.pick(), picked());
    p.request().finish({data:{posts:[{post:{...post(),hasAccess:false}}]}}, {url:feed});
    assert.equal(p.pick(), null);
    assert.deepEqual(p.pick(route(2)), picked());
    await p.receive(post(1, [video(media('dash'))]));
    assert.deepEqual(p.pick(), picked('dash'));
    await p.receive(post(1, []));
    assert.equal(p.pick(), null);
});

test('only canonical publication paths match and an explicit author must agree', async () => {
    const p = page();
    await p.receive(post());
    for (const k of [null, 1, [], '/fixture', route() + '/', route() + '?x', route() + '#x',
        site + route(), route().replace('fixture', 'other'), route(9), '/fixture/posts/bad']) {
        assert.equal(p.pick(k), null);
    }
    assert.deepEqual(p.pick(route().replace('fixture','FIXTURE')), picked());
    assert.deepEqual(p.pick(route(), 0), picked());
    assert.equal(p.pick(route(), -1), null);
    assert.equal(p.pick(route(), 1), null);
});

test('several videos retain ordering and independent choices, invalid and non-video blocks are ignored', () => {
    const p = page();
    p.request().finish(post(1, [null, {type:'video',playerUrls:[media()]},
        {...video(media()), isInvalid:true}, video(), video(media('high'),media('hls')),
        video(media('unknown')), {type:'ok_video',playerUrls:{}}, video(media('dash'))]));
    assert.deepEqual(p.pick(), [2, [['high',media('high').url], ['hls',media().url]]]);
    assert.deepEqual(p.pick(route(), 1), [2, [['dash',media('dash').url]]]);
    assert.equal(p.pick(route(), 2), null);
});

test('malformed choices, unsupported formats, oversized values and non-HTTPS locations are dropped', async () => {
    const p = page();
    const bad = [null, {}, 0, {url:true,type:'hls'}, {type:{},url:media().url},
        ...['', 'file:///local', 'blob:invalid', '//cdn.invalid/x', 'http://cdn.invalid/x',
            'https://cdn.invalid/' + 'x'.repeat(12289)].map(url => ({type:'hls',url})),
        ...['', 'html', 'webrtc', 'mp4', 'unknown', 'hls_extra', 'hls '].map(type => media(type))];
    await p.receive(post(1, [video(...bad)]));
    assert.equal(p.pick(), null);
    const types = ['hls', 'ondemand_hls', 'dash', 'dash_sep', 'dash_uni', 'ondemand_dash',
        'tiny', 'mobile', 'lowest', 'low', 'medium', 'sd', 'hd', 'high', 'full', 'fullhd', 'full_hd'];
    for (const type of types) {
        await p.receive(post(1, [video(...bad, media(type))]));
        assert.deepEqual(p.pick(), picked(type));
    }
});

test('empty bodies, invalid post ids, malformed json and rejected fetch do not poison subsequent results', async () => {
    const p = page();
    for (const body of [undefined,null,'',{},[],{data:[]},{data:{posts:null}},
        {data:{posts:[null, [], 42, {post:{}}]}}, {...post(),id:'bad'}, {...post(),data:null}]) {
        await p.receive(body);
        assert.equal(p.pick(), null);
    }
    await p.reject();
    await p.receive(post(), {json:() => Promise.reject(new SyntaxError())});
    await p.receive(post(), {json:() => { throw new SyntaxError(); }});
    p.request().finish(null, {type:'text', text:'{'});
    assert.equal(p.pick(), null);
    await p.receive(post());
    assert.deepEqual(p.pick(), picked());
});

test('pagehide, login-related storage changes, storage clear and expiration drop in-memory choices', () => {
    const p = page();
    for (const key of ['AUTH', 'Session', 'logout', null]) {
        p.request().finish(post());
        p.emit('storage','theme');
        assert.deepEqual(p.pick(), picked());
        p.emit('storage',key);
        assert.equal(p.pick(), null);
    }
    p.request().finish(post());
    p.emit('pagehide');
    assert.equal(p.pick(), null);
    p.request().finish(post());
    p.advance(3599999);
    assert.deepEqual(p.pick(), picked());
    p.advance(2);
    assert.equal(p.pick(), null);
});

test('collection limits bound the retained posts, videos and choices', async () => {
    const p = page();
    await p.receive({data:Array.from({length:101}, (_,i) => post(i+1))}, {url:blog});
    assert.equal(p.pick(route(20)), null);
    assert.deepEqual(p.pick(route(21)), picked());
    assert.deepEqual(p.pick(route(100)), picked());
    assert.equal(p.pick(route(101)), null);
    const block = video(...Array.from({length:17}, (_,i) => media('hls',i)));
    await p.receive(post(1, Array(17).fill(block)));
    const [count, choices] = p.pick(route(), 15);
    assert.equal(count,16);
    assert.equal(choices.length,16);
    assert.equal(p.pick(route(),16), null);
});

test('malformed HTTPS choices and user-info addresses are not playable', async () => {
    const p = page();
    const urls = ['https://', 'https://:443/', 'https:///cdn.invalid', 'https://bad host.invalid/',
        'https://cdn.invalid:70000/', 'https://foo@cdn.invalid/', 'https://cdn.invalid/\\broken'];
    await p.receive(post(1, [video(...urls.map(url => ({type:'hls',url})))]));
    assert.equal(p.pick(), null);
});

test('a late fetch body or XHR cannot restore choices after pagehide or sign-out', async () => {
    for (const [event, key] of [['pagehide'], ['storage','logout']]) {
        const p = page(), xhr = p.request();
        let finish;
        const json = () => new Promise(resolve => { finish = resolve; });
        await p.receive(null, {json});
        p.emit(event, key);
        xhr.finish(post(1));
        finish(post(2));
        await settle();
        assert.equal(p.pick(), null);
        assert.equal(p.pick(route(2)), null);
        await p.receive(post());
        assert.deepEqual(p.pick(), picked());
    }
});

test('a newer lock wins over a late feed body, unaffected posts are still available', async () => {
    const p = page();
    let finish;
    await p.receive(null, {url:feed, json:() => new Promise(resolve => { finish = resolve; })});
    p.request().finish({...post(),hasAccess:false});
    finish({data:{posts:[post(),post(2)]}});
    await settle();
    assert.equal(p.pick(), null);
    assert.deepEqual(p.pick(route(2)), picked());
});

test('a stale XHR cannot overwrite a more recent successful post response', async () => {
    const p = page(), xhr = p.request();
    await p.receive(post(1, [video(media('high'))]));
    xhr.finish({data:[post(1), post(2)]}, {url:blog});
    assert.deepEqual(p.pick(), picked('high'));
    assert.deepEqual(p.pick(route(2)), picked());
});

test('bounded post markers cannot be evicted to resurrect a lock within a late page', async () => {
    const p = page(), xhr = p.request();
    const lockedPage = start => ({data:Array.from({length:100}, (_,i) =>
        ({...post(i + start), hasAccess:false}))});
    await p.receive(lockedPage(1), {url:blog});
    await p.receive(lockedPage(101), {url:blog});
    xhr.finish({data:[post(201),post(1)]}, {url:blog});
    assert.equal(p.pick(), null);
    await p.receive(post());
    assert.deepEqual(p.pick(), picked());
});
