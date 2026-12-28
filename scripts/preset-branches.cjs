// 仅向本机工作台提交新建的副本目录。运行方式见复杂分支副本测试记录。
const fs = require('node:fs'), path = require('node:path'), assert = require('node:assert/strict')
const audit=fs.realpathSync(process.argv[2])
assert.equal(path.dirname(audit),fs.realpathSync(path.join(__dirname,'..','tmp')))
const observe=process.argv.includes('--observe')
const work=fs.mkdtempSync(path.join(audit,observe?'branches-before-':'branches-'))
const names=['tower_events','day_events','night_events','endings','narrator_pet_lines']
const files=names.map(n=>n+'.json')
const read=f=>fs.readFileSync(path.join(work,f),'utf8')
const json=f=>JSON.parse(read(f))
const write=(f,j)=>fs.writeFileSync(path.join(work,f),JSON.stringify(j,null,'\t')+'\n')
for(const f of files)fs.copyFileSync(path.join(audit,'baseline',f),path.join(work,f),fs.constants.COPYFILE_EXCL)
const tower=files[0], fixture=json(tower)
const events=fixture.events.filter(e=>e.script)
assert.equal(events.length,3)
// 仅在副本上给选项、步骤放入可追踪的附加字段，以检测错位。
events[0].script[1].choices.forEach((c,i)=>c.extra={slot:i})
events[0].script[2].camera={zoom:1.25}
write(tower,fixture)
const original=files.map(read)
async function api(url,method='GET',data) {
  const r=await fetch('http://127.0.0.1:5173/api/'+url,{method,headers:{'Content-Type':'application/json'},body:JSON.stringify(data)})
  const j=await r.json()
  assert.equal(j.code,200,url+' '+j.message)
  return j.data
}
const results=[]
function check(name,ok){
  console.log(ok?'PASS':'FAIL',name)
  results.push({name,ok})
  if(!observe)assert.ok(ok,name)
}
function paths(g){
  const out=[]
  function visit(id,seq){
    assert.ok(seq.length<=g.nodes.length*2)
    const node=g.nodes.find(n=>n.id===id)
    const next=[...seq,node.content]
    const edges=g.edges.filter(e=>e.sourceNodeId===id)
    if(!edges.length)out.push(next)
    for(const e of edges) visit(e.targetNodeId,e.optionText?[...next,'>'+e.optionText]:next)
  }
  visit(g.nodes.find(n=>n.nodeType==='START').id,[])
  return JSON.stringify(out)
}
// 独立按游戏播放器的顺序、reply 与 next_step 语义枚举可达路线。
function playable(steps){
  const out=[]
  function visit(i,seq){
    assert.ok(seq.length<=steps.length*3)
    if(i===steps.length){out.push(seq);return}
    const s=steps[i], next=[...seq,s.text]
    if(!s.choices?.length)return visit(i+1,next)
    for(const c of s.choices){
      assert.ok(c.label.trim())
      const a=[...next,'>'+c.label]
      if(c.reply)a.push(c.reply)
      visit(c.next_step??i+1,a)
    }
  }
  visit(0,[])
  return JSON.stringify(out)
}
;(async()=>{
 const code='BR_'+Date.now(), p=await api('projects','POST',{name:code,code,genre:'AVG'})
 console.log(work)
 try{
  const base='external/projects/'+p.id
  await api(base+'/import','POST',{path:work,presetType:'auto'})
  const {sources,bindings}=await api(base)
  assert.equal(bindings.length,44)
  for(const s of sources)assert.equal(path.dirname(s.filePath),work)
  const binding=k=>bindings.find(b=>b.itemKey===k)
  let id,source,key
  const select=k=>{key=k;id=binding(k).chapterId;source=binding(k).sourceId}
  const graph=()=>api('chapters/'+id+'/graph')
  const save=()=>api('external/chapters/'+id+'/writeback','POST')
  const reset=()=>api('external/sources/'+source+'/reimport','POST')
  const node=(nodeKey,content,nodeType='DIALOGUE')=>api('nodes','POST',{chapterId:id,nodeKey,nodeType,content,speaker:'牧师'})
  const edge=(a,b,optionText='',sortOrder=1)=>api('edges','POST',{chapterId:id,sourceNodeId:a.id,targetNodeId:b.id,optionText,sortOrder})
  const patch=(e,data)=>api('edges/'+e.id,'PUT',data)
  const del=n=>api('nodes/'+n.id,'DELETE')
  const get=()=>json(tower).events.find(e=>e.id===key)
  const out=(g,n)=>g.edges.filter(e=>e.sourceNodeId===n.id)
  const target=(g,e)=>g.nodes.find(n=>n.id===e.targetNodeId)
  async function verify(name){
    const before=await graph(), expect=paths(before)
    const other=json(tower).events.filter(e=>e.id!==key)
    const res=await save()
    check(name+' write',res.status==='SYNCED')
    if(res.status!=='SYNCED')return
    assert.deepEqual(other,json(tower).events.filter(e=>e.id!==key))
    const ev=get()
    check(name+' playable',!!ev.script && playable(ev.script)===expect)
    if(observe)await reset()
    if(!observe){
      assert.deepEqual(ev.lines,ev.script.map(s=>s.text))
      const raw=read(tower)
      await reset()
      check(name+' reload',paths(await graph())===expect)
      assert.equal((await save()).status,'SYNCED')
      assert.equal(read(tower),raw)
    }
  }
  async function reject(name,file=tower){
    const raw=read(file), r=await save()
    check(name,r.status==='DRAFT' && read(file)===raw)
    if(observe)fs.writeFileSync(path.join(work,file),raw)
    await reset()
  }
  select(events[0].id)
  let g=await graph(), [start,branch,a,b,join]=g.nodes
  const c=await node('EXTRA','第三个回复')
  await edge(branch,c,'第三个选项',3);await edge(c,join)
  await verify('add third option')
  g=await graph();branch=g.nodes[1]
  await patch(out(g,branch)[1],{sortOrder:0})
  await verify('reorder')
  check('choice metadata follows option',get().script[1].choices[0].extra?.slot===1)
  g=await graph();branch=g.nodes[1]
  await del(target(g,out(g,branch)[1]))
  await verify('delete middle reply')
  check('removed metadata not inherited',!get().script[1].choices[1].extra)
  g=await graph()
  await del(target(g,out(g,g.nodes[1])[1]))
  await verify('one remaining option')
  select(events[1].id)
  g=await graph();[start,branch,a,b,join]=g.nodes
  const extra=await node('SIDE','仅第一条路线经过')
  await patch(out(g,a)[0],{targetNodeId:extra.id})
  await edge(extra,join)
  await verify('different next steps then join')
  if(!observe){
    g=await graph()
    const side=g.nodes.find(n=>n.content==='仅第一条路线经过')
    join=g.nodes.find(n=>n.nodeType==='END')
    await api('edges/'+out(g,side)[0].id,'DELETE')
    for(let i=0;i<2;i++){
      const reply=await node('DEEP'+i,'二级回复'+i)
      await edge(side,reply,'二级'+i,i+1);await edge(reply,join)
    }
    await verify('nested branch and second join')
    g=await graph()
    const end=g.nodes.find(n=>n.nodeType==='END')
    await edge(end,g.nodes[0])
    await reject('cycle protected')
  }
  select(events[2].id)
  g=await graph();[start,branch,a,b,join]=g.nodes
  await patch(out(g,branch)[0],{optionText:''})
  await reject('missing label protected')
  g=await graph();[start,branch,a,b,join]=g.nodes
  await api('edges/'+out(g,branch)[0].id,'DELETE')
  await reject('orphan protected')
  g=await graph();[start,branch,a,b,join]=g.nodes
  await api('edges/'+out(g,b)[0].id,'DELETE')
  await api('nodes/'+b.id,'PUT',{...b,nodeType:'END'})
  await reject('partial early termination protected')
  select(fixture.events.find(e=>!e.script).id)
  g=await graph()
  const [x,y,z]=g.nodes
  await patch(out(g,x)[0],{optionText:'走原路'})
  const alt=await node('ALT','替代台词')
  await edge(x,alt,'绕道',2);await edge(alt,z)
  await verify('plain tower gains choices')
  for(const f of files.slice(1)){
    const j=json(f)
    select(j.pools?Object.keys(j.pools)[0]:(j.events||j.endings)[0].id)
    g=await graph()
    const extra=await node('BRANCH','不能静默丢失')
    await edge(g.nodes[0],extra,'额外路径',2)
    await edge(extra,g.nodes.at(-1))
    await reject(f+' cannot flatten',f)
  }
  if(!observe){
    assert.equal(read(tower+'.bak'),original[0])
    files.slice(1).forEach((f,i)=>assert.equal(read(f),original[i+1]))
    check('backup and other presets',true)
  }
 }finally{
   if((await api('projects')).some(q=>q.id===p.id&&q.code===code))await api('projects/'+p.id+'?cascade=true','DELETE')
   fs.writeFileSync(work+'.json',JSON.stringify(results,null,2))
 }
})().catch(e=>{console.error(e.stack.slice(0,750));process.exitCode=1})
