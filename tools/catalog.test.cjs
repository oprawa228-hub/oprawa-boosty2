const test=require('node:test');
const assert=require('node:assert/strict');
const rules=require('../app/src/main/assets/catalog.js');
const post='/any.name/posts/af6209cd-aadf-4393-b642-8e6018040aba';
test('allow only Boosty publication routes and author paths',()=>{
 assert.ok(rules.post(post));
 for(const p of [post+'/buy','https://other.invalid/', '/foo/posts/not-a-post',post+'?signed=1','/app/posts/'+post.split('/').pop()])assert.equal(rules.post(p),false);
 for(const p of ['/name','/test_9','/any.name','/a-b'])assert.ok(rules.author(p));
 for(const p of ['/app','/settings','/catalog','/','/..','/./','/../a','//foo','/x/a','/foo?x=5','/user#text'])assert.equal(rules.author(p),false);
});
test('hero and three columns, left edge hands control to the rail',()=>{
 const next=(n,k,len=10)=>rules.next(n,k,len,true,3);
 assert.equal(next(0,21),-1);
 assert.equal(next(0,20),1);
 assert.equal(next(0,22),1);
 assert.equal(next(1,21),-1);
 assert.equal(next(3,19),0);
 assert.equal(next(3,22),3);
 assert.equal(next(5,20),8);
 assert.equal(next(8,19),5);
 assert.equal(next(6,20,8),7);
 assert.equal(next(7,20,8),7);
});
test('lists with no hero, partial rows and empty lists',()=>{
 assert.equal(rules.next(0,21,0,false,4),-1);
 assert.equal(rules.next(0,20,6,false,4),4);
 assert.equal(rules.next(4,21,6,false,4),-1);
 assert.equal(rules.next(5,19,6,false,4),1);
 for(let len=1;len<70;len++)for(let n=0;n<len;n++)for(const key of [19,20,21,22]){
    const x=rules.next(n,key,len,true,3);
    assert.ok(x>=-1 && x<len);
    if(x===-1)assert.equal(key,21);
 }
});
test('clean UI metadata and Russian counter',()=>{
 assert.equal(rules.clean('  Моя \n запись  '),'Моя запись');
 assert.equal(rules.clean('x'.repeat(1000)).length,160);
 assert.equal(rules.plural(12,'автор','автора','авторов'),'12 авторов');
 assert.equal(rules.plural(21,'автор','автора','авторов'),'21 автор');
});
