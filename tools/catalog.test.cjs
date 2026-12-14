const test=require('node:test');
const assert=require('node:assert/strict');
const rules=require('../app/src/main/assets/catalog.js');
const post='/any.name/posts/af6209cd-aadf-4393-b642-8e6018040aba';
test('allow only Boosty publication routes and author paths',()=>{
 assert.ok(rules.post(post));
 for(const p of [null,undefined,post+'/buy','https://other.invalid/', '/foo/posts/not-a-post',post+'?signed=1','/app/posts/'+post.split('/').pop()])assert.equal(rules.post(p),false);
 for(const p of ['/name','/test_9','/any.name','/a-b'])assert.ok(rules.author(p));
 for(const p of [null,'/app','/settings','/catalog','/','/..','/./','/../a','//foo','/x/a','/foo?x=5','/user#text'])assert.equal(rules.author(p),false);
});
test('clean UI metadata',()=>{
 assert.equal(rules.clean('  Моя \n запись  '),'Моя запись');
 assert.equal(rules.clean('x'.repeat(1000)).length,160);
 assert.equal(rules.clean(null),'');
});
const img=currentSrc=>({localName:'img',currentSrc});
const bg=backgroundImage=>({style:{backgroundImage}});
test('turn single CSS previews and image elements into plain HTTPS addresses',()=>{
 const url='https://images.invalid/a.png?x=1&mode=cover';
 for(const val of [img(url),{localName:'img',src:url},bg('url("'+url+'")'),bg("url('"+url+"')"),bg('url( '+url+' )')])
     assert.equal(rules.art(val),url);
 assert.equal(rules.art({localName:'video',currentSrc:url}),'');
 assert.equal(rules.art(bg('url('+url+'), url('+url+')')),'');
 assert.equal(rules.art(bg('linear-gradient(red, blue)')),'');
 const max='https://images.invalid/'.padEnd(2048,'x');
 assert.equal(rules.art(img(max)),max);
 assert.equal(rules.art(img(max+'x')),'');
});
test('no data, insecure addresses, credentials or video formats in artwork',()=>{
 for(const bad of ['','/relative','http://img.invalid/cover','data:image/png,0','blob:https://img.invalid/',
     'javascript:void(0)','https://name@img.invalid/a','https://img.invalid/\\a','https://img.invalid/a\nb',
     'https://img.invalid/a.m3u8?x=1','https://img.invalid/a.MP4','https://img.invalid/a.webm',
     'https://img.invalid/a%2Empd','https://img.invalid/?f=a.m4v&n=9']){
     assert.equal(rules.art(img(bad)),'',bad);
     assert.equal(rules.art(bg('url("'+bad+'")')),'',bad);
 }
});
