import { test } from 'node:test'
import assert from 'node:assert/strict'
import { setTimeout as wait } from 'node:timers/promises'
import { createWritebackQueue } from '../src/domain/writeback.js'

const a = { chapterId:1, sourceId:5 }, b = { chapterId:2, sourceId:5 }

test('跨章编辑不相互取消，同章合并，同一来源串行写回', async () => {
  const calls = []
  let release
  const gate = new Promise(resolve => { release = resolve })
  const q = createWritebackQueue(async ({chapterId}) => {
    calls.push(chapterId)
    await gate
  }, 1)
  q.schedule(a)
  q.schedule(a)
  q.schedule(b)
  await wait(20)
  assert.deepEqual(calls,[1])
  release()
  await wait(10)
  assert.deepEqual(calls,[1,2])
  assert.equal(q.busy(),false)
})

test('手动写回取消本章待执行请求，失败后其他章节仍能写回', async () => {
  const calls = []
  const q = createWritebackQueue(async (binding,auto) => {
    calls.push([binding.chapterId,auto])
    if (binding === a) throw new Error('offline')
  }, 1)
  q.schedule(a)
  const failed = q.run(a)
  q.schedule(b)
  await assert.rejects(failed,/offline/)
  await wait(20)
  assert.deepEqual(calls,[[1,false],[2,true]])
})
