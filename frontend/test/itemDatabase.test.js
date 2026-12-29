import test from 'node:test'
import assert from 'node:assert/strict'
import {
  formatRpgMakerIndex,
  filterItems,
  countByCategoryTab,
  splitStatChips,
  formatItemInsertion,
  sourceFileName
} from '../src/domain/itemDatabase.js'

const sample = [
  {
    id: 1,
    projectId: 6,
    itemCode: 'traveler_sword',
    name: '旅人短剑',
    aliases: '新手短剑',
    category: 'equipment',
    subCategory: '武器',
    description: '',
    flavorText: '剑柄上的皮绳已经磨旧。',
    statsSummary: 'STR+2 SPD+1 · 套装: 轻风套装(3件套) · 出售: 10G',
    sourceFile: 'E:\\guaji\\game\\data\\items.json'
  },
  {
    id: 2,
    projectId: 6,
    itemCode: 'adventure_ration',
    name: '冒险干粮',
    category: 'consumable',
    subCategory: '可使用道具',
    flavorText: '有些干，但足够支撑下一段旅程。',
    sourceFile: 'E:\\guaji\\game\\data\\items.json'
  },
  {
    id: 3,
    projectId: 6,
    itemCode: 'old_watch',
    name: '旧怀表',
    category: 'key_item',
    subCategory: '剧情关键道具',
    flavorText: '打开表盖，听见微弱而规律的滴答声。',
    sourceFile: 'E:\\guaji\\game\\data\\items.json'
  },
  {
    id: 4,
    projectId: 6,
    itemCode: 'col_starlight_pebble',
    name: '星光露珠石',
    category: 'collectible',
    subCategory: '拾遗 · 小物',
    description: '半透明小石子。',
    flavorText: '「等夜里再拿出来给火堆看。」',
    sourceFile: 'E:\\guaji\\game\\data\\collectibles.json'
  },
  {
    id: 5,
    projectId: 6,
    itemCode: 'sokoban_stamp_01',
    name: '初次搬运',
    category: 'stamp',
    subCategory: '推箱子纪念章',
    sourceFile: 'E:\\guaji\\game\\data\\minigame_sokoban.json'
  }
]

test('formats 4-digit RPG Maker database index', () => {
  assert.equal(formatRpgMakerIndex(0), '0001')
  assert.equal(formatRpgMakerIndex(26), '0027')
  assert.equal(formatRpgMakerIndex(104), '0105')
})

test('counts and filters category tabs accurately including combined key_item + collectible', () => {
  const counts = countByCategoryTab(sample)
  assert.deepEqual(counts, {
    all: 5,
    consumable: 1,
    equipment: 1,
    key_collectible: 2,
    stamp: 1
  })
  assert.deepEqual(
    filterItems(sample, { tab: 'key_collectible' }).map((i) => i.itemCode),
    ['old_watch', 'col_starlight_pebble']
  )
})

test('searches across name, aliases, flavorText, statsSummary, and sourceFile filter', () => {
  assert.equal(filterItems(sample, { query: '新手短剑' }).length, 1)
  assert.equal(filterItems(sample, { query: '轻风套装' })[0].itemCode, 'traveler_sword')
  assert.equal(filterItems(sample, { source: 'collectibles.json' })[0].itemCode, 'col_starlight_pebble')
  assert.equal(sourceFileName('E:\\guaji\\game\\data\\items.json'), 'items.json')
})

test('splits stat chips and formats dialogue insertion snippets', () => {
  assert.deepEqual(splitStatChips(sample[0].statsSummary), [
    'STR+2 SPD+1',
    '套装: 轻风套装(3件套)',
    '出售: 10G'
  ])
  assert.equal(formatItemInsertion(sample[2], 'bracket'), '【旧怀表】')
  assert.equal(formatItemInsertion(sample[2], 'rpg_code'), '\\I[old_watch]旧怀表')
  assert.equal(formatItemInsertion(sample[2], 'condition'), 'has_item("old_watch")')
})
