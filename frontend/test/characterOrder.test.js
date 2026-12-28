import test from 'node:test'
import assert from 'node:assert/strict'
import { reorderVisible } from '../src/domain/characterOrder.js'

test('角色卡向前及向后插入，保留其他卡的相对顺序', () => {
  const ids = [7,8,9,10,11]
  assert.deepEqual(reorderVisible(ids,ids,11,7), [11,7,8,9,10])
  assert.deepEqual(reorderVisible(ids,ids,7,11), [8,9,10,11,7])
  assert.deepEqual(ids,[7,8,9,10,11])
})
test('筛选排序只替换可见槽位，原位及无效拖放不提交', () => {
  const ids = [1,2,3,4,5], visible = [1,3,5]
  assert.deepEqual(reorderVisible(ids,visible,5,1),[5,2,1,4,3])
  assert.equal(reorderVisible(ids,visible,3,3),ids)
  assert.equal(reorderVisible(ids,visible,2,3),ids)
  assert.equal(reorderVisible(ids,visible,1,8),ids)
})
