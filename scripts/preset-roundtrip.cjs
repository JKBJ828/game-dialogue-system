// node scripts/preset-roundtrip.cjs tmp/<audit-dir> [--observe]
// Only fresh copies inside this workspace are ever passed to the local backend.
const fs=require('node:fs'), path=require('node:path'), assert=require('node:assert/strict')
const {isDeepStrictEqual:equal}=require('node:util')
const root=fs.realpathSync(path.join(__dirname,'..','tmp'))
const audit=fs.realpathSync(process.argv[2])
assert.equal(path.dirname(audit),root)
const observe=process.argv.includes('--observe')
const presets={day_events:'guaji_day',night_events:'guaji_night',tower_events:'guaji_tower',endings:'guaji_endings',narrator_pet_lines:'guaji_pet_lines'}
const files=Object.keys(presets).map(k=>k+'.json')
const read=(dir,file)=>fs.readFileSync(path.join(dir,file),'utf8')
const working=fs.mkdtempSync(path.join(audit,observe?'before-':'verify-'))
const baseline=path.join(audit,'baseline')
const orig={},expected={},results={}
for(const f of files){
  fs.copyFileSync(path.join(baseline,f),path.join(working,f),fs.constants.COPYFILE_EXCL)
  orig[f]=read(baseline,f)
  expected[f]=JSON.parse(orig[f])
  results[f]={count:0,edits:0}
}
async function api(url,method='GET',data){
  const r=await fetch('http://127.0.0.1:5173/api/'+url,{method,headers:{'Content-Type':'application/json'},body:JSON.stringify(data)})
  const j=await r.json()
  assert.equal(j.code,200,url+' '+j.message)
  return j.data
}
// Match each existing JSON token in order, keeping all punctuation and whitespace.
function render(text,obj){
  const parts=s=>s.match(/"(?:\\.|[^"\\])*"|true|false|null|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?/g)
  const after=parts(JSON.stringify(obj))
  let i=0
  const out=text.replace(/"(?:\\.|[^"\\])*"|true|false|null|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?/g,token=>{
    const next=after[i++]
    return JSON.parse(token)===JSON.parse(next)?token:next
  })
  assert.equal(i,after.length)
  assert.deepEqual(JSON.parse(out),obj)
  return out
}
function check(f,stage){
  const actual=read(working,f),doc=JSON.parse(actual),ref=expected[f]
  const changed=ref.pools?Object.keys(ref.pools).filter(k=>!equal(ref.pools[k],doc.pools[k])):
    (ref.events||ref.endings).filter((o,i)=>!equal(o,(doc.events||doc.endings)[i])).map(o=>o.id)
  results[f][stage]={unexpected:changed,semantic:equal(doc,ref),bytes:actual===render(orig[f],ref)}
  if(!observe) assert.ok(results[f][stage].bytes, f+' '+stage+' '+JSON.stringify(results[f][stage]))
}
;(async()=>{
  const code='PRESET_'+Date.now()
  const p=await api('projects','POST',{name:code,code,genre:'AVG'})
  try{
    const endpoint='external/projects/'+p.id
    const imported=await api(endpoint+'/import','POST',{path:working,presetType:'auto'})
    assert.equal(imported.importedFileCount,5)
    const {sources,bindings}=await api(endpoint)
    console.log(working,bindings.length,'chapters')
    for(const s of sources){
      const f=path.basename(s.filePath)
      assert.equal(path.resolve(s.filePath),path.join(working,f))
      assert.equal(s.presetType,presets[path.parse(f).name])
      const doc=expected[f],rows=bindings.filter(b=>b.sourceId===s.id)
      const items=doc.events||doc.endings
      assert.equal(rows.length,items?.length||Object.keys(doc.pools).length)
      assert.equal(read(working,f),orig[f])
      const save=async id=>{
        const r=await api('external/chapters/'+id+'/writeback','POST')
        assert.equal(r.status,'SYNCED',r.message)
      }
      for(const b of rows){
        await save(b.chapterId)
        results[f].count++
        if(!observe)check(f,'unchanged')
      }
      check(f,'unchanged')
      for(const b of rows){
        const item=items?.find(o=>o.id===b.itemKey)
        const g=await api('chapters/'+b.chapterId+'/graph')
        const nodes=g.nodes.sort((a,b)=>a.nodeKey.localeCompare(b.nodeKey))
        const lines=doc.pools?.[b.itemKey]||item.epilogue_lines||item.lines
        const script=item?.script, chat=item?.chat_messages
        const texts=script?script.flatMap(t=>[t.text,...(t.choices||[]).map(c=>c.reply)]):chat?chat.map(m=>m.text):lines
        assert.deepEqual(nodes.filter(n=>n.remark!=='single_end'&&n.remark!=='csv_single_end').map(n=>n.content),texts)
        const mark='【测试'+b.itemKey+'】"引号"\\换行\n '
        const edit=async(n,value)=>{
          await api('nodes/'+n.id,'PUT',{...n,content:value})
          results[f].edits++
        }
        const changed=nodes[0].content+mark
        await edit(nodes[0],changed)
        if(chat)chat[0].text=changed
        else if(script){
          assert.deepEqual(lines,script.map(t=>t.text))
          lines[0]=script[0].text=changed
          const choices=script.flatMap(t=>t.choices||[])
          const replies=nodes.filter(n=>n.remark==='choice_reply')
          assert.equal(replies.length,choices.length)
          for(const [i,c] of choices.entries()){
            c.reply+=mark
            await edit(replies[i],c.reply)
            const edge=g.edges.find(e=>e.targetNodeId===replies[i].id)
            assert.equal(edge.optionText,c.label)
            c.label+='【测试】'
            await api('edges/'+edge.id,'PUT',{...edge,optionText:c.label})
            results[f].edits++
          }
        }else lines[0]=changed
        await save(b.chapterId)
        if(!observe)check(f,'edited')
      }
      check(f,'edited')
      results[f].backup=read(working,f+'.bak')===orig[f]
      assert.ok(results[f].backup)
      if(!observe){
        await api('external/sources/'+s.id+'/reimport','POST')
        const again=(await api(endpoint)).bindings.filter(b=>b.sourceId===s.id)
        assert.equal(again.length,rows.length)
        for(const b of again)await save(b.chapterId)
        check(f,'reimported')
      }
      console.log(f,JSON.stringify(results[f]))
    }
    for(const f of files)if(!observe)check(f,'reimported')
  }finally{
    if((await api('projects')).some(q=>q.id===p.id&&q.code===code))await api('projects/'+p.id+'?cascade=true','DELETE')
    fs.writeFileSync(working+'.json',JSON.stringify(results,null,2))
  }
})().catch(e=>{console.error(e.stack?.slice(0,900));process.exitCode=1})
