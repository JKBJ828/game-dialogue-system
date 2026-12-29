export const ITEM_CATEGORY_TABS = [
  { key: 'all', label: '全部道具' },
  { key: 'consumable', label: '消耗品' },
  { key: 'equipment', label: '武器与防具' },
  { key: 'key_collectible', label: '重要道具 / 拾遗物' },
  { key: 'stamp', label: '印章与特权' }
]

export const ITEM_CATEGORY_OPTIONS = [
  { value: 'consumable', label: '常规消耗品 (consumable)', badge: '消耗', color: '#10b981' },
  { value: 'equipment', label: '武器与防具 (equipment)', badge: '装备', color: '#3b82f6' },
  { value: 'key_item', label: '重要剧情道具 (key_item)', badge: '重要', color: '#f59e0b' },
  { value: 'collectible', label: '旅途拾遗藏品 (collectible)', badge: '拾遗', color: '#8b5cf6' },
  { value: 'stamp', label: '纪念印章 / 特殊词条 (stamp)', badge: '印章', color: '#ec4899' }
]

export function categoryMeta(category) {
  return ITEM_CATEGORY_OPTIONS.find((c) => c.value === category) || ITEM_CATEGORY_OPTIONS[0]
}

export function formatRpgMakerIndex(zeroBasedIndex) {
  const n = Math.max(1, Number(zeroBasedIndex || 0) + 1)
  return String(n).padStart(4, '0')
}

export function matchesCategoryTab(item, tabKey) {
  if (!tabKey || tabKey === 'all') return true
  const cat = item?.category || 'consumable'
  if (tabKey === 'key_collectible') {
    return cat === 'key_item' || cat === 'collectible'
  }
  return cat === tabKey
}

export function sourceFileName(sourceFile) {
  if (!sourceFile) return ''
  const parts = String(sourceFile).split(/[/\\]/)
  return parts[parts.length - 1] || ''
}

export function filterItems(items = [], { tab = 'all', query = '', source = '' } = {}) {
  const q = String(query || '').trim().toLowerCase()
  return items.filter((it) => {
    if (!matchesCategoryTab(it, tab)) return false
    if (source) {
      const fn = sourceFileName(it.sourceFile)
      if (source === '__LOCAL__' ? !!fn : fn !== source) return false
    }
    if (!q) return true
    return [
      it.itemCode,
      it.name,
      it.aliases,
      it.subCategory,
      it.description,
      it.flavorText,
      it.shopFlavorText,
      it.noteTags,
      it.statsSummary
    ].some((v) => String(v || '').toLowerCase().includes(q))
  })
}

export function countByCategoryTab(items = []) {
  const counts = { all: items.length, consumable: 0, equipment: 0, key_collectible: 0, stamp: 0 }
  for (const it of items) {
    const cat = it?.category || 'consumable'
    if (cat === 'consumable') counts.consumable++
    else if (cat === 'equipment') counts.equipment++
    else if (cat === 'key_item' || cat === 'collectible') counts.key_collectible++
    else if (cat === 'stamp') counts.stamp++
  }
  return counts
}

export function itemMediaUrl(item, kind = 'icon') {
  if (!item?.id || !item?.projectId) return ''
  if (kind === 'illustration') {
    if (!item.hasIllustration) return ''
  } else if (!item.hasCustomIcon && !item.hasFileIcon) {
    return ''
  }
  const ver = encodeURIComponent(item.iconVersion || item.updatedAt || '1')
  return `/api/items/${item.id}/media/${kind}?projectId=${item.projectId}&v=${ver}`
}

export function splitStatChips(statsSummary) {
  if (!statsSummary) return []
  return String(statsSummary)
    .split(/\s*·\s*/)
    .map((s) => s.trim())
    .filter(Boolean)
}

export function formatItemInsertion(item, mode = 'bracket') {
  if (!item) return ''
  if (mode === 'plain') return item.name || item.itemCode || ''
  if (mode === 'rpg_code') return `\\I[${item.itemCode}]${item.name}`
  if (mode === 'condition') return `has_item("${item.itemCode}")`
  return `【${item.name}】`
}
