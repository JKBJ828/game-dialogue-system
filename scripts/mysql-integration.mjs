// Only run on the project's local MySQL stack. No mock fallback.
import { strict as assert } from 'node:assert'
import { randomUUID } from 'node:crypto'

const base = 'http://127.0.0.1:5173/api'
let requests = 0, passed = 0
function pass(name) { console.log('PASS', ++passed, name) }
async function request(path, method = 'GET', body, expected = 200) {
  const res = await fetch(base + path, {
    method, headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body), signal: AbortSignal.timeout(15000), redirect: 'error'
  })
  const result = await res.json()
  requests++
  assert.equal(res.status, 200, method + ' ' + path)
  assert.equal(result.code, expected, method + ' ' + path + ' ' + result.message + ' (' + result.code + ')')
  return result.data
}
const post = (path, body, code) => request(path, 'POST', body, code)
const put = (path, body, code) => request(path, 'PUT', body, code)
const del = (path, code) => request(path, 'DELETE', undefined, code)
const temporary = []
async function create(path, data) {
  const row = await post(path, data)
  assert.ok(Number.isSafeInteger(row.id) && row.id > 0)
  temporary.unshift(path + '/' + row.id)
  return row.id
}

const initial = await request('/projects')
const project = initial.find(p => p.code === 'STAR_RELIC')
assert.ok(project, 'Requires original SQL fixtures')
const samples = await request('/chapters?projectId=' + project.id)
for (const [code, expected] of [['CH01', [8,9,0,0,268,40]], ['CH02', [5,5,4,1,130,28]]]) {
  const prefix = '/chapters/' + samples.find(c => c.chapterCode === code).id
  const graph = await request(prefix + '/integrity-check')
  const audit = await request(prefix + '/audit')
  const actual = [graph.totalNodes,graph.totalEdges,graph.errorCount,graph.warningCount,audit.totalChars,audit.maxSingleNodeChars]
  assert.deepEqual(actual, expected, 'Check sample data or mock mode before running')
  if (code === 'CH02') {
    assert.deepEqual(graph.cycles[0].pathKeys, ['C2_002','C2_003','C2_002'])
    assert.deepEqual([graph.brokenTargets.length,graph.deadEndNodes.length,graph.orphanNodes.length],[1,2,1])
    assert.deepEqual([audit.sensitiveHits.length,audit.glossaryWarnings.length],[0,0])
  }
  console.log(code, actual)
}
pass('SQL fixtures, graph and audit')
const code = 'IT_' + randomUUID()
try {
  const projectId = await create('/projects', { name: '临时接口回归', code, genre: 'RPG' })
  const created = await request('/projects')
  assert.ok(created.findIndex(p => p.id === project.id) < created.findIndex(p => p.id === projectId))
  const chapter = { projectId, chapterCode:'IT', title:'联调章节' }
  await post('/chapters', { ...chapter, projectId:-1 }, 400)
  await post('/characters', { projectId:-1, charCode:'TEST', name:'角色' }, 400)
  await post('/glossaries', { projectId:-1, term:'测试词' }, 400)
  const chapterId = await create('/chapters', chapter)
  const other = await create('/chapters', { ...chapter, chapterCode:'OTHER' })
  const path = '/chapters/' + chapterId
  const graph = () => request(path + '/graph')
  await del('/projects/' + projectId, 409)
  pass('empty project order, parent checks and protected deletion')

  const character = await create('/characters', { projectId, charCode:'NPC', name:'向导' })
  await create('/glossaries', { projectId, term:'星象罗盘', aliases:'星盘' })
  assert.equal((await request('/characters?projectId=' + projectId))[0].id, character)
  const content = '星盘，傻瓜🌙' + '甲'.repeat(55)
  const node = (nodeKey, nodeType, text='结束', id=chapterId) =>
    post('/nodes', { chapterId:id, nodeKey, nodeType, content:text, speaker:'向导', posX:80, posY:60 })
  const a = await node('A','START',content)
  const b = await node('B','END')
  const c = await node('C','END')
  const d = await node('D','END')
  const x = await node('X','START','跨章',other)
  assert.equal((await graph()).nodes.find(n => n.id === a.id).content,content)
  const audit = await request(path + '/audit?charLimit=60')
  assert.deepEqual([audit.totalChars,audit.maxSingleNodeChars,audit.overLimitCount,audit.overLimitNodes[0].nodeKey],[67,61,1,'A'])
  assert.ok(audit.sensitiveHits.some(h => h.word === '傻瓜'))
  assert.equal(audit.glossaryWarnings[0].standardTerm,'星象罗盘')
  assert.equal((await request(path + '/audit?charLimit=61')).overLimitCount,0)
  pass('utf8mb4 round trip, 60/61 limit, sensitive word and glossary')

  await post('/nodes', { chapterId, nodeKey:'a', content:'重复编码' }, 409)
  assert.equal((await graph()).nodes.length,4)
  pass('case-insensitive unique key')
  const edge = (target, sortOrder) => post('/edges', { chapterId, sourceNodeId:a.id, targetNodeId:target.id, sortOrder })
  const first = await edge(b,1)
  await edge(c,2)
  const last = await edge(d)
  assert.equal(last.sortOrder,3)
  await put('/edges/' + first.id, { targetNodeId:x.id }, 400)
  assert.equal((await graph()).edges[0].targetNodeId,b.id)
  assert.equal((await put('/edges/' + first.id, {targetNodeId:c.id})).targetNodeKey,'C')
  await put('/edges/' + first.id,{ targetNodeId:b.id, optionText:'归途', conditionExpr:'x >= 2' })
  await put('/nodes/' + b.id,{nodeKey:'RETURN'})
  assert.deepEqual((await graph()).edges.map(e=>e.targetNodeKey),['RETURN','C','D'])
  assert.equal((await request(path + '/integrity-check')).passed,true)
  pass('append order, target validation, edit and rename')

  const position = (id,posX) => ({ id, posX, posY:60 })
  const getX = async () => (await graph()).nodes.find(n=>n.id===a.id).posX
  await put(path + '/positions',[position(a.id,999),position(x.id,999)],400)
  assert.equal(await getX(),80)
  await put(path + '/positions',[position(a.id,42)])
  assert.equal(await getX(),42)
  pass('mixed batch rollback 80 -> 999 -> 80, valid write 42')

  const versions = await Promise.all(['a','b'].map(commitMessage=>post(path+'/versions',{commitMessage})))
  assert.deepEqual(versions.map(v=>v.versionNo).sort(),[2,3])
  const history = await request(path+'/versions')
  assert.deepEqual(history.map(v=>v.versionNo),[3,2])
  assert.ok(history.every(v=>!('snapshotJson' in v)))
  await post('/chapters/'+other+'/versions/'+history[0].id+'/rollback',{},400)
  pass('parallel snapshots v2/v3, version ownership')

  const file = async format => (await request(path+'/export?format='+format)).content
  const json = JSON.parse(await file('json'))
  assert.equal(json.entryNode,'A')
  assert.deepEqual(json.nodes.A.options.map(o=>o.next),['RETURN','C','D'])
  assert.equal(json.nodes.A.options[0].condition,'x >= 2')
  assert.ok((await file('csv')).includes(content))
  assert.ok((await file('lua')).includes('next = "RETURN"'))
  pass('JSON, CSV and Lua contents')

  await del('/nodes/'+a.id)
  assert.equal((await graph()).edges.length,0)
  await post(path+'/versions/'+history[0].id+'/rollback',{})
  const restored = await graph()
  const start = restored.nodes.find(n=>n.nodeKey==='A')
  assert.notEqual(start.id,a.id)
  assert.equal(restored.chapter.entryNodeId,start.id)
  assert.equal(start.posX,42)
  assert.equal(restored.edges.length,3)
  assert.ok(restored.edges.every(e=>e.sourceNodeId===start.id && restored.nodes.some(n=>n.id===e.targetNodeId && n.nodeKey===e.targetNodeKey)))
  assert.deepEqual(JSON.parse(await file('json')),json)
  pass('delete and restore, remapped IDs, stable export')
} finally {
  const errors = []
  for (const path of temporary) {
    try { await del(path) } catch (error) { errors.push(error) }
  }
  if (errors.length) throw new AggregateError(errors, 'Review temporary records for '+code)
  assert.ok(!(await request('/projects')).some(p=>p.code===code))
  console.log('Cleaned up',code)
}
console.log(passed,'groups passed,',requests,'HTTP requests including cleanup')

