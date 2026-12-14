// In-place controls and numeric diagnostics. No stream URLs, credentials, text or network requests.
(() => {
    'use strict';
    if (location.origin !== 'https://boosty.to' || window.oprawaPlayback) return;
    const records = new WeakMap();
    const observed = new WeakSet();
    const playing = new Set();
    let fullRoot = null;
    let fullVideo = null;
    let recent = null;
    let soundRequested = false;
    let starting = null;

    function stats(v) {
        if (!records.has(v)) records.set(v, {running:false, start:null, count:0, elapsed:0});
        return records.get(v);
    }

    function target() {
        const full = document.fullscreenElement;
        if (!full) return null;
        if (full.tagName === 'VIDEO') return full;
        if (full === fullRoot && fullVideo && fullVideo.isConnected !== false) return fullVideo;
        return null;
    }

    function observe(root) {
        if (observed.has(root)) return;
        observed.add(root);
        for (const event of ['play','playing','waiting','pause','seeking','ended','emptied']) {
            root.addEventListener(event, listen, true);
        }
        for (const v of root.querySelectorAll('video')) {
            if (!v.paused && !v.ended) {
                stats(v).running = v.readyState >= 3;
                playing.add(v);
                recent = v;
            }
        }
    }

    // On fullscreen change inspect only the actual fullscreen element and open player trees.
    // Do not walk posts or read any addresses. Cache the element between overlay updates.
    function entered() {
        fullVideo = null;
        const full = fullRoot = document.fullscreenElement;
        if (!full) return;
        if (full.tagName === 'VIDEO') fullVideo = full;
        else {
            const roots = [full], videos = [];
            for (const root of roots) {
                videos.push(...root.querySelectorAll('video'));
                for (const el of [root, ...root.querySelectorAll('*')]) {
                    if (el.shadowRoot) {
                        observe(el.shadowRoot);
                        roots.push(el.shadowRoot);
                    }
                }
            }
            if (videos.length === 1) fullVideo = videos[0];
            else if (videos.includes(recent)) fullVideo = recent;
        }
        if (fullVideo) {
            recent = fullVideo;
            if (!fullVideo.paused && fullVideo.readyState >= 3) startWithSound(fullVideo);
        }
        quietOthers();
    }

    // Only the explicit TV Watch gesture opts the selected player into sound.
    // Leave subsequent user changes and system volume alone.
    function startWithSound(v) {
        if (!soundRequested || !v || v !== target() ||
            !document.fullscreenElement?.hasAttribute?.('data-oprawa-view')) return;
        soundRequested = false;
        if (v.muted) {
            if (!v.paused) starting = {v, start:v.currentTime};
            v.muted = false;
        }
    }
    window.oprawaWatch = () => { soundRequested = true; };
    // Restrict navigation to the real, currently fullscreen player menu. No
    // application settings, account controls, video URLs or quality APIs.
    window.oprawaQuality = (value,previous) => {
        const full=document.fullscreenElement;
        if(!full||!['720','480','1080','auto'].includes(value))return -1;
        const root=full.querySelector?.('.shadow-root-container')?.shadowRoot;
        if(!root)return -1;
        const visible=e=>e&&e.getClientRects().length&&e.getBoundingClientRect().width>0;
        const find=(node,pattern)=>node&&[...node.querySelectorAll('*')].find(
            e=>!e.childElementCount&&visible(e)&&pattern.test(e.textContent.trim()));
        const sub=[...root.querySelectorAll('.sub-menu')].find(visible);
        const main=[...root.querySelectorAll('.settings-menu')].find(visible);
        if(sub){
            const target=value==='auto'?/^(Авто(?:матически)?|Auto)(?:\s|$|\()/i:new RegExp('^'+value+'(?:p|р)?(?:\\s*\\d{2})?$','i');
            const choice=find(sub,target);
            if(choice){choice.click();return 10;}
            // After a manual choice Boosty appends the current resolution to
            // "Other", sometimes in a nested label.
            const title=/^(Другое|Other|Advanced)/i;
            const other=find(sub,title)||[...sub.querySelectorAll('.quality-label')].find(
                e=>visible(e)&&title.test(e.textContent.trim()));
            if(other&&previous<3&&value!=='auto'){other.click();return 3;}
        }else if(main&&previous<2){
            const quality=find(main,/^(Качество|Quality)$/i);
            if(quality){quality.click();return 2;}
        }else if(!main&&previous===0){
            const gear=root.querySelector('.settings-icon-wrapper');
            if(gear){gear.click();return 1;}
        }
        return previous;
    };
    // The site can intentionally treat a scripted play button as a muted preview.
    // Start the existing element audibly inside the very same trusted OK gesture,
    // before Chromium consumes transient activation for requestFullscreen().
    window.oprawaActivate = root => {
        if (!soundRequested) return;
        const v = root?.querySelector('video');
        if (!v) return;
        if (v.muted) v.muted = false;
        v.play()?.catch(() => {});
    };

    function quietOthers() {
        const main = target();
        if (!main || main.paused || main.ended) return;
        for (const other of playing) {
            if (other !== main) {
                if (!other.paused && !other.ended) other.pause();
                playing.delete(other);
            }
        }
    }

    function listen({type, target:v}) {
        if (v.tagName !== 'VIDEO') return;
        // A preview can be paused asynchronously by WebView when it becomes
        // audible. Retry once only if it never advanced and nobody issued a command.
        if (type === 'pause' && starting?.v === v) {
            const start = starting.start;
            starting = null;
            if (v === target() && !v.ended && v.paused && !v.seeking &&
                    !document.hidden && Math.abs(v.currentTime - start) < 0.4) {
                v.play()?.catch(() => {});
            }
        }
        if (['emptied','pause','ended'].includes(type)) playing.delete(v);
        if (type === 'emptied') {
            records.delete(v);
            if (v === recent) recent = null;
            return;
        }
        if (type === 'play' || type === 'playing') {
            const main = target();
            if (main && main !== v && !main.paused && !main.ended) {
                v.pause();
                return;
            }
            playing.add(v);
        }
        const s = stats(v);
        if (type === 'waiting') {
            if (s.running && !v.seeking && !v.paused && s.start === null) {
                s.start = performance.now();
                s.count++;
            }
            return;
        }
        if (s.start !== null) {
            s.elapsed += performance.now() - s.start;
            s.start = null;
        }
        s.running = type === 'playing';
        if (s.running) {
            recent = v;
            startWithSound(v);
            quietOthers();
        }
    }

    observe(document);
    document.addEventListener('pointerdown', e => {
        starting = null;
        for (const el of e.composedPath()) if (el.shadowRoot) observe(el.shadowRoot);
    }, true);
    document.addEventListener('fullscreenchange', () => {
        if (!document.fullscreenElement) {soundRequested = false;starting = null;}
        entered();
    }, true);
    entered();
    window.oprawaPause = () => {
        starting = null;
        soundRequested = false;
        // A key can start a video and send the app to the background before the
        // asynchronous play/playing events have reached the observed shadow root.
        const main = target();
        if (main && !main.paused) main.pause();
        for (const v of playing) if (!v.paused) v.pause();
    };

    function bufferedUntil(v,t) {
        const ranges = v.buffered;
        for (let i=0; i<ranges.length; i++) {
            if (ranges.start(i) <= t && t <= ranges.end(i)) {
                const end = ranges.end(i);
                return Number.isFinite(end) ? end : t;
            }
        }
        return t;
    }

    // Called on demand by the TV remote. A numeric key restores a local position only
    // in the current recording. Never select an inline player or cause a mode change.
    window.oprawaControl = command => {
        try {
            if (command !== 'info') starting = null;
            if (!document.fullscreenElement) return null;
            // A quality change can replace the video but leave the fullscreen root intact.
            if (!target()) entered();
            const v = target();
            if (!v || !Number.isFinite(v.currentTime) || v.currentTime < 0) return null;
            const duration = Number.isFinite(v.duration) && v.duration > 0 ? v.duration : 0;
            if (command === 'toggle') command = v.paused || v.ended ? 'play' : 'pause';
            if (command === 'play') {
                if (v.paused || v.ended) {
                    v.play()?.catch(() => {});
                    if (v.paused) return null;
                }
            } else if (command === 'pause') {
                if (!v.paused) v.pause();
            } else if (command === 'back' || command === 'forward') {
                if (!duration) return null;
                const next = v.currentTime + (command === 'forward' ? 10 : -10);
                v.currentTime = Math.max(0, Math.min(next, duration));
            } else if (Number.isFinite(command)) {
                if (!duration || command < 0 || command >= duration) return null;
                v.currentTime = command;
            } else if (command !== 'info') return null;
            const t = v.currentTime;
            if (!Number.isFinite(t) || t < 0) return null;
            return [Math.floor(t), Math.floor(duration), v.paused || v.ended ? 1 : 0,
                Math.floor(bufferedUntil(v,t)), v.seeking ? 1 : 0];
        } catch (_) {
            // Media can disappear while Boosty changes quality or closes the player.
            return null;
        }
    };

    // Only the viewer's diagnostic overlay calls this, never the navigation code.
    window.oprawaPlayback = () => {
        const v = target() || (recent?.isConnected !== false ? recent : null);
        if (!v) return null;
        const s = stats(v);
        const t = v.currentTime;
        const ahead = bufferedUntil(v,t) - t;
        const q = v.getVideoPlaybackQuality?.();
        const ms = s.elapsed + (s.start === null ? 0 : performance.now() - s.start);
        return [v.videoWidth,v.videoHeight,Math.floor(ahead*10),q?.droppedVideoFrames ?? -1,
            q?.totalVideoFrames ?? -1,s.count,Math.round(ms/100),s.start === null ? 0 : 1];
    };
})();
