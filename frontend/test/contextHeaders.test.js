import test from 'node:test'
import assert from 'node:assert/strict'
import {
  parseHeadersObject,
  extractContextChips,
  objectToHeaderRows,
  headerRowsToObject
} from '../src/domain/contextHeaders.js'

test('extractContextChips prioritizes timing/location fields and skips long narrative fields', () => {
  const raw = JSON.stringify({
    id: 'tower_001_pre',
    title: '旧书廊 · 启程',
    summary: '站在旧书廊入口',
    floor: 1,
    timing: 'pre',
    source: 'tower',
    custom_tag: 'demo',
    empty_field: '',
    nested: { a: 1 }
  })

  const chips = extractContextChips(raw)
  assert.deepEqual(
    chips.map((c) => c.key),
    ['source', 'floor', 'timing', 'custom_tag']
  )
  assert.equal(chips[0].label, '来源')
  assert.equal(chips[1].label, '层数')
  assert.equal(chips[1].value, '1')
  assert.equal(chips[3].label, 'custom_tag')
})

test('header rows preserve number, boolean, string, and json types on roundtrip', () => {
  const original = {
    source: 'tower',
    floor: 12,
    require_solo_hero: true,
    tags: ['boss', 'act1']
  }
  const rows = objectToHeaderRows(original)
  assert.deepEqual(
    rows.map((r) => [r.key, r.type]),
    [
      ['source', 'string'],
      ['floor', 'number'],
      ['require_solo_hero', 'boolean'],
      ['tags', 'json']
    ]
  )
  const rebuilt = headerRowsToObject(rows)
  assert.deepEqual(rebuilt, original)
})

test('headerRowsToObject rejects duplicate keys and invalid numbers', () => {
  assert.throws(
    () => headerRowsToObject([
      { key: 'floor', type: 'number', value: '1' },
      { key: 'floor', type: 'number', value: '2' }
    ]),
    /重复/
  )
  assert.throws(
    () => headerRowsToObject([{ key: 'floor', type: 'number', value: 'abc' }]),
    /数字/
  )
  assert.deepEqual(parseHeadersObject('{bad json'), {})
})
