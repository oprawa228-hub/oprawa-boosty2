// Document-scoped playback adapter. Only successful Boosty post responses that
// the current page itself requested are eligible. No requests, cookies or headers.
(() => {
'use strict';
if (window !== window.top || location.origin !== 'https://boosty.to' || window.oprawaPick) return;
const posts = new Map();
// Keep request order even for removed / locked posts. No response may cross a reset.
const latest = new Map();
let sequence = 0, discardThrough = 0;
const id = /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i;
const supported = /^(?:hls|ondemand_hls|dash|dash_sep|dash_uni|ondemand_dash|tiny|mobile|lowest|low|medium|sd|hd|high|full|fullhd|full_hd)$/;
function eligible(url) {
    if (!url) return false;
    try {
        const u = new URL(url);
        return u.origin === 'https://api.boosty.to' &&
            /^\/v1\/(?:feed|blog\/[^/]+)\/post(?:\/[0-9a-f-]{36})?\/?$/i.test(u.pathname);
    } catch { return false; }
}
function validAddress(url) {
    if (typeof url !== 'string' || url.length > 12288 || !/^https:\/\/[^/?#]/.test(url) ||
        /[\s\\\u0000-\u001f\u007f]/.test(url)) return false;
    try {
        const u = new URL(url);
        return !!u.hostname && !u.username && !u.password;
    } catch { return false; }
}
function ingest(body, serial) {
    if (serial <= discardThrough) return;
    const list = body?.data?.posts ?? (body?.id ? [body] : body?.data);
    if (!Array.isArray(list)) return;
    for (const row of list.slice(0,100)) {
        const p = row?.post ?? row;
        if (typeof p?.id !== 'string' || !id.test(p.id)) continue;
        if (serial < (latest.get(p.id) || 0)) continue;
        latest.delete(p.id);
        latest.set(p.id, serial);
        posts.delete(p.id);
        if (p.hasAccess !== true || !Array.isArray(p.data)) continue;
        const videos = [];
        for (const b of p.data) {
            if (b?.type !== 'ok_video' || b.isInvalid || !Array.isArray(b.playerUrls)) continue;
            const choices = [];
            for (const v of b.playerUrls) {
                if (typeof v?.type !== 'string' || !supported.test(v.type) || !validAddress(v.url)) continue;
                choices.push([v.type,v.url]);
                if (choices.length === 16) break;
            }
            if (choices.length) videos.push(choices);
            if (videos.length === 16) break;
        }
        if (videos.length) {
            posts.set(p.id,{videos, at:Date.now(), blog:p.blog?.blogUrl});
            if (posts.size > 80) posts.delete(posts.keys().next().value);
        }
    }
    // Keep every marker until the entire page is checked, including the last row.
    while (latest.size > 200) {
        const first = latest.keys().next().value;
        discardThrough = Math.max(discardThrough, latest.get(first));
        latest.delete(first);
    }
}
const reset = () => {
    discardThrough = sequence;
    latest.clear();
    posts.clear();
};
function denied(serial) {
    // Discard older offers, including a parse that has not finished yet.
    // A delayed denial cannot revoke a newer successful refresh.
    discardThrough = Math.max(discardThrough,serial);
    for (const [key,stamp] of latest) if (stamp <= serial) {
        latest.delete(key);
        posts.delete(key);
    }
}
// In the first page Boosty embeds the already rendered posts as inert JSON.
// Only inspect the post collections. Never evaluate script text or persist the page.
function initial() {
    try {
        const node = document.getElementById('initial-state');
        if (!node || node.type !== 'text/plain' || node.textContent.length > 12000000) return;
        const posts = JSON.parse(node.textContent)?.posts;
        if (posts?.postsList?.data) ingest(posts.postsList,1);
        if (posts?.currentPost?.data) ingest(posts.currentPost.data,1);
    } catch {}
}
sequence = 1;
if (typeof document !== 'undefined') {
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded',initial,{once:true});
    else initial();
}
window.addEventListener('pagehide',reset);
window.addEventListener('storage',e=>{ if (!e.key || /auth|session|logout/i.test(e.key)) reset(); });
function pick(path, index) {
    if (typeof path !== 'string' || !/^\/[\w.-]+\/posts\/[0-9a-f-]{36}$/i.test(path)) return null;
    const [,author,,key] = path.split('/');
    const p = posts.get(key);
    if (!p || Date.now()-p.at > 3600000 || (typeof p.blog === 'string' &&
        p.blog.toLowerCase() !== author.toLowerCase())) return null;
    const i = Number.isInteger(index) ? index : 0;
    return p.videos[i] ? [p.videos.length,p.videos[i]] : null;
}
Object.defineProperty(window,'oprawaPick',{value:pick});
if (typeof window.fetch === 'function') {
    const fetch = window.fetch;
    window.fetch = function(...args) {
        const serial = ++sequence;
        const result = fetch.apply(this,args);
        result.then(r => {
            if (serial <= discardThrough || !r || !eligible(r.url)) return;
            if (r.status === 401 || r.status === 403) denied(serial);
            else if (r.ok) r.clone().json().then(body => ingest(body,serial)).catch(()=>{});
        }).catch(()=>{});
        return result;
    };
}
if (typeof XMLHttpRequest !== 'undefined') {
    const send = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.send = function(...args) {
        const serial = ++sequence;
        this.addEventListener('loadend',function() {
            if (serial <= discardThrough || !eligible(this.responseURL)) return;
            if (this.status === 401 || this.status === 403) { denied(serial); return; }
            if (this.status !== 200) return;
            try {
                if (this.responseType === 'json') ingest(this.response,serial);
                else if (!this.responseType || this.responseType === 'text') ingest(JSON.parse(this.responseText),serial);
            } catch {}
        }, {once:true});
        return send.apply(this,args);
    };
}
})();
