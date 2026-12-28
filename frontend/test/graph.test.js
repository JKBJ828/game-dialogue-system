import { test } from 'node:test'
import assert from 'node:assert/strict'
import { Readable } from 'node:stream'
import { layoutGraph, nextNodeKey } from '../src/domain/graph.js'
import { mockApiPlugin } from '../mock/mockApiPlugin.js'

function api() {
  let handle
  mockApiPlugin().configureServer({ middlewares: { use: fn => { handle = fn } } })
  return async (url, method = 'GET', data = {}) => {
    let result
    const req = Object.assign(Readable.from([JSON.stringify(data)]), { url: '/api/' + url, method })
    await handle(req, { setHeader() {}, end(value) { result = JSON.parse(value) } }, () => assert.fail(url))
    return result
  }
}

test('删除中间节点后避免编码冲突', () => {
  assert.equal(nextNodeKey([{nodeKey:'ch_001'},{nodeKey:'ch_003'}], 'CH'), 'CH_004')
})

test('三条路径在同一列汇合，计算不改变原坐标', async () => {
  const { data: g } = await api()('chapters/1/graph')
  const positions = layoutGraph(g.nodes, g.edges)
  assert.deepEqual(positions.map(n => n.posX), [40, 320, 600, 880, 880, 880, 1160, 1440])
  assert.equal(new Set(positions.map(p => p.posX + ',' + p.posY)).size, 8)
  assert.equal(g.nodes[0].posY, 200)
})

test('有环图可排版，不可达节点单列，断链不产生虚节点', async () => {
  const request = api()
  const { data: g } = await request('chapters/2/graph')
  const p = layoutGraph(g.nodes, g.edges)
  assert.deepEqual(p.map(n => n.posX), [40, 320, 600, 600, 880])
  const { data: r } = await request('chapters/2/integrity-check')
  assert.deepEqual([r.errorCount, r.warningCount], [4, 1])
})

test('混入其他章节的排版请求不改变原坐标', async () => {
  const request = api()
  const bad = await request('chapters/1/positions','PUT',[{id:1,posX:777,posY:0},{id:10,posX:0,posY:0}])
  assert.equal(bad.code,400)
  assert.equal((await request('chapters/1/graph')).data.nodes[0].posX,40)
})

test('重命名同步引用，跨章连线被拒绝', async () => {
  const request = api()
  await request('nodes/7','PUT',{nodeKey:'MERGE'})
  assert.equal((await request('chapters/1/integrity-check')).data.passed,true)
  assert.equal((await request('edges','POST',{chapterId:1,sourceNodeId:1,targetNodeId:10})).code,400)
})

test('删除入口后检查不通过，恢复快照后通过', async () => {
  const request = api()
  await request('nodes/1','DELETE')
  assert.ok((await request('chapters/1/integrity-check')).data.entryIssue)
  await request('chapters/1/versions/1/rollback','POST')
  assert.ok((await request('chapters/1/integrity-check')).data.passed)
})

test('关系网拒绝过期修订、跨项目和非法关系，删除原档同步清理连线', async () => {
  const request = api()
  const path = 'projects/1/character-network'
  const nodes = [{id:1,x:-120,y:100},{id:2,x:240,y:130}]
  const link = {from:1,to:2,color:5,label:'同伴'}
  const save = (edges,revision=0) => request(path,'PUT',{nodes,edges,revision})
  assert.equal((await save([link])).data,1)
  assert.equal((await save([])).code,409)
  assert.equal((await save([link,{...link,from:2,to:1}],1)).code,400)
  assert.equal((await save([{...link,color:6}],1)).code,400)
  assert.equal((await save([{...link,to:1}],1)).code,400)
  assert.equal((await request('projects/2/character-network','PUT',{nodes,edges:[],revision:0})).code,400)
  assert.equal((await save([{...link,direction:'other'}],1)).code,400)
  assert.deepEqual((await request(path)).data,{nodes,edges:[{...link,direction:'double'}],revision:1})
  assert.equal((await save([{...link,direction:'single'}],1)).data,2)
  const a = {...link,direction:'single'}, b = {...a,from:2,to:1}
  assert.equal((await save([a,a],2)).code,400)
  assert.equal((await save([link,b],2)).code,400)
  assert.equal((await save([b,{...link,direction:'double'}],2)).code,400)
  assert.equal((await save([a,b],2)).data,3)
  assert.deepEqual((await request(path)).data.edges,[a,b])
  await request('characters/2','DELETE')
  assert.deepEqual((await request(path)).data,{nodes:nodes.slice(0,1),edges:[],revision:4})
})

test('项目删除需要显式确认，清除项目资料且不影响其他项目和全局词库', async () => {
  const request = api()
  const list = async path => (await request(path)).data
  const other = await list('chapters/3/graph')
  const words = await list('sensitive-words')
  assert.equal((await request('projects/1','DELETE')).code,409)
  assert.equal((await request('projects/1?cascade=false','DELETE')).code,409)
  assert.ok((await list('chapters/1/graph')).nodes.length)
  assert.equal((await request('projects/1?cascade=true','DELETE')).code,200)
  assert.deepEqual((await list('projects')).map(p=>p.id),[2])
  for (const path of ['chapters','characters','glossaries']) {
    assert.deepEqual(await list(path+'?projectId=1'),[])
  }
  for (const id of [1,2]) {
    const graph = await list('chapters/'+id+'/graph')
    assert.deepEqual([graph.nodes,graph.edges,await list('chapters/'+id+'/versions')],[[],[],[]])
  }
  assert.deepEqual(await list('chapters/3/graph'),other)
  assert.deepEqual(await list('sensitive-words'),words)
  assert.equal((await request('projects/2?cascade=true','DELETE')).code,200)
  assert.deepEqual(await list('projects'),[])
})

test('角色排序保持同项目完整集合，并拒绝重复、跨项目及过期列表', async () => {
  const req = api()
  const ids = async () => (await req('characters?projectId=1')).data.map(c => c.id)
  const previous = await ids()
  const save = ordered => req('projects/1/character-order','PUT',{ previous, ordered })
  assert.equal((await save(previous.slice(1))).code,400)
  assert.equal((await save([...previous.slice(1),previous[1]])).code,400)
  const other = (await req('characters','POST',{ projectId:2, charCode:'OTHER', name:'其他角色' })).data
  assert.equal((await save([...previous.slice(1),other.id])).code,400)
  assert.deepEqual(await ids(),previous)
  const reversed = [...previous].reverse()
  assert.equal((await save(reversed)).code,200)
  assert.deepEqual(await ids(),reversed)
  assert.equal((await save(previous)).code,409)
  assert.deepEqual(await ids(),reversed)
})

test('外部同步演示支持七个接口，模拟写回与重导、解绑及项目清理',async () => {
  const request = api()
  const path = 'external/projects/1'
  const read = async () => (await request(path)).data
  assert.equal((await read()).demo,true)
  const add = () => request(path+'/import','POST',{path:'sample.csv'})
  await add()
  const {sources:[src],bindings:[b]} = await read()
  const source = 'external/sources/'+src.id, chapter = 'external/chapters/'+b.chapterId
  assert.equal((await add()).data.importedFileCount,0)
  await request(source,'PUT',{autoWriteback:false})
  assert.equal((await request(chapter+'/writeback?onlyAuto=true','POST')).data.status,'PAUSED')
  await request(chapter+'/meta','PUT',{title:'修改后'})
  assert.equal((await request(chapter+'/writeback','POST')).data.status,'SYNCED')
  await request(chapter+'/meta','PUT',{title:'草稿'})
  await request(source+'/reimport','POST')
  assert.equal((await request('chapters/'+b.chapterId+'/graph')).data.chapter.title,'修改后')
  await request(source,'DELETE')
  assert.equal((await read()).bindings.length,0)
  assert.ok((await request('chapters/'+b.chapterId+'/graph')).data.chapter)
  await add()
  const {sources:[other]} = await read()
  await request('projects/1?cascade=true','DELETE')
  assert.equal((await request('external/sources/'+other.id,'PUT')).code,400)
})
