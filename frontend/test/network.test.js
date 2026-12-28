import { test } from 'node:test'
import assert from 'node:assert/strict'
import { frame, circle, CELL, snapToGrid, arrowSegment, toWorld, zoomAt, withoutPerson, between, conflictsWith, palette } from '../src/domain/network.js'

test('缩放保持光标对应的坐标，拖入位置按平移和缩放换算', () => {
  const v = { x:120,y:-60,k:0.5 }
  assert.deepEqual(toWorld(v,250,200),{x:260,y:520})
  assert.deepEqual(toWorld(zoomAt(v,1.6,250,200),250,200),{x:260,y:520})
})

test('环形排布与适应画布保留头像和姓名的显示空间', () => {
  for (const size of [1,2,5,32]) {
    const points = circle(Array.from({length:size},(_,i)=>i+1))
    const v = frame(points,900,500)
    assert.equal(new Set(points.map(n=>n.x+','+n.y)).size,size)
    for (const n of points) {
      const x = v.x + n.x*v.k, y = v.y + n.y*v.k
      assert.ok(x >= 82*v.k && x <= 900-82*v.k && y >= 62*v.k && y <= 500-96*v.k)
    }
  }
})

test('画布移除仅影响指定头像及相连关系，旧快照可供撤销', () => {
  const g = { nodes:circle([1,2,3]),edges:[{from:1,to:2},{from:2,to:3},{from:3,to:1}] }
  const copy = withoutPerson(g,2)
  assert.deepEqual(copy.nodes.map(n=>n.id),[1,3])
  assert.equal(copy.edges.length,1)
  assert.ok(between(copy.edges[0],1,3))
  assert.equal(g.edges.length,3)
  assert.equal(new Set(palette.map(c=>c[1])).size,6)
})

test('六人环形布局的相邻中心间距约为 222', () => {
  const nodes = circle([1,2,3,4,5,6])
  for (const [i,n] of nodes.entries()) {
    const next = nodes[(i+1)%nodes.length]
    assert.ok(Math.abs(Math.hypot(n.x-next.x,n.y-next.y)-222) < 1)
  }
})

test('整理对齐最近格心，同格保留最近头像并为其余头像找最近空格', () => {
  const nodes = [{id:1,x:-90,y:10},{id:2,x:-7,y:3},{id:3,x:-150,y:-2},{id:4,x:120,y:180}]
  const aligned = snapToGrid(nodes)
  assert.deepEqual(aligned, [
    {id:1,x:0,y:CELL}, {id:2,x:0,y:0}, {id:3,x:-CELL,y:0}, {id:4,x:CELL,y:CELL}
  ])
  assert.equal(nodes[0].x,-90)
  assert.deepEqual(snapToGrid(aligned),aligned)
  const stack = Array.from({length:60},(_,id)=>({id,x:0,y:0}))
  const sorted = snapToGrid(stack)
  assert.equal(new Set(sorted.map(n=>n.x+','+n.y)).size,60)
  assert.deepEqual(snapToGrid(stack.reverse()).reverse(), sorted)
})

test('箭头避开头像、姓名和重叠点，预览可直接指向光标', () => {
  const a = {x:0,y:0}, b = {x:0,y:CELL}
  assert.deepEqual(arrowSegment(a,b,'甲','乙'),{x1:0,y1:80,x2:0,y2:CELL-49})
  assert.deepEqual(arrowSegment(b,a,'乙','甲'),{x1:0,y1:CELL-49,x2:0,y2:80})
  assert.deepEqual(arrowSegment(a,{x:200,y:0},'甲'),{x1:49,y1:0,x2:200,y2:0})
  assert.equal(arrowSegment(a,a,'甲','乙'),null)
  assert.equal(arrowSegment(a,{x:8,y:40},'甲','乙'),null)
})

test('反向单箭头可共存，同向或任一双箭头均冲突', () => {
  const a = { from:1, to:2, direction:'single' }
  const b = { from:2, to:1, direction:'single' }
  assert.equal(conflictsWith(a,b),false)
  assert.ok(conflictsWith(a,{...a,color:2}))
  assert.ok(conflictsWith({...a,direction:'double'},b))
  assert.ok(conflictsWith(b,{...a,direction:'double'}))
  assert.ok(conflictsWith({from:1,to:2},b))
  assert.equal(conflictsWith(a,{...b,to:3}),false)
})

test('两个方向的平行线分离，水平、垂直、斜线箭头都落在头像外', () => {
  const a = {x:0,y:0}
  for (const b of [{x:198,y:0},{x:0,y:198},{x:198,y:198}]) {
    const u = arrowSegment(a,b,'甲','乙',true)
    const v = arrowSegment(b,a,'乙','甲',true)
    const offset = s => (s.y1*b.x - s.x1*b.y) / Math.hypot(b.x,b.y)
    assert.ok(offset(u)>20 && offset(v)<-20)
    assert.ok(Math.hypot(u.x2-b.x,u.y2-b.y) >= 48)
    assert.ok(Math.hypot(v.x2,v.y2) >= 48)
  }
})
