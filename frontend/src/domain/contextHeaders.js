// 通用触发上下文与表头键值转换工具（不绑定特定游戏结构）

const HIDDEN_IN_CHIP_BAR = new Set([
  'id', 'title', 'summary', 'description', 'ending_text', 'lines', 'chat_lines', 'script', 'text', 'content'
])

const CONTEXT_PRIORITY = [
  'source', 'location', 'scene', 'map_id', 'chapter_id',
  'floor', 'min_floor', 'timing', 'time_of_day', 'day', 'min_day',
  'trigger_type', 'trigger_event_id', 'event_kind', 'type',
  'condition', 'min_affinity', 'require_solo_hero', 'cg_id', 'bg', 'bgm'
]

const FRIENDLY_LABELS = {
  source: '来源',
  location: '地点',
  scene: '场景',
  map_id: '地图',
  chapter_id: '章节组',
  floor: '层数',
  min_floor: '最低层数',
  timing: '时机',
  time_of_day: '时段',
  day: '天数',
  min_day: '最低天数',
  trigger_type: '触发方式',
  trigger_event_id: '前置事件',
  event_kind: '事件类型',
  type: '类型',
  condition: '条件',
  min_affinity: '好感要求',
  require_solo_hero: '单人条件',
  cg_id: 'CG',
  bg: '背景',
  bgm: '音乐',
  speaker: '默认说话人'
}

export function parseHeadersObject(rawJson) {
  if (!rawJson || typeof rawJson !== 'string') return {}
  try {
    const parsed = JSON.parse(rawJson)
    if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
      return parsed
    }
  } catch {
    return {}
  }
  return {}
}

export function extractContextChips(rawJsonOrObj) {
  const obj = typeof rawJsonOrObj === 'string' ? parseHeadersObject(rawJsonOrObj) : (rawJsonOrObj || {})
  const keys = Object.keys(obj).filter((k) => {
    if (HIDDEN_IN_CHIP_BAR.has(k)) return false
    const v = obj[k]
    if (v === null || v === undefined || v === '') return false
    if (typeof v === 'object') return false
    return true
  })

  keys.sort((a, b) => {
    const ia = CONTEXT_PRIORITY.indexOf(a)
    const ib = CONTEXT_PRIORITY.indexOf(b)
    if (ia !== -1 && ib !== -1) return ia - ib
    if (ia !== -1) return -1
    if (ib !== -1) return 1
    return a.localeCompare(b)
  })

  return keys.map((key) => {
    const val = obj[key]
    const label = FRIENDLY_LABELS[key] || key
    const text = typeof val === 'boolean' ? (val ? '是' : '否') : String(val)
    const priority = CONTEXT_PRIORITY.indexOf(key) !== -1
    return {
      key,
      label,
      value: text,
      rawValue: val,
      priority,
      tooltip: `${key} = ${JSON.stringify(val)}`
    }
  })
}

export function objectToHeaderRows(obj) {
  if (!obj || typeof obj !== 'object' || Array.isArray(obj)) return []
  return Object.entries(obj).map(([key, val]) => {
    if (typeof val === 'number') {
      return { key, type: 'number', value: String(val) }
    }
    if (typeof val === 'boolean') {
      return { key, type: 'boolean', value: val ? 'true' : 'false' }
    }
    if (val !== null && typeof val === 'object') {
      return { key, type: 'json', value: JSON.stringify(val) }
    }
    return { key, type: 'string', value: val == null ? '' : String(val) }
  })
}

export function headerRowsToObject(rows) {
  const out = {}
  const seen = new Set()
  for (const row of rows || []) {
    const key = String(row?.key || '').trim()
    if (!key) continue
    if (seen.has(key)) {
      throw new Error(`字段名重复：${key}`)
    }
    seen.add(key)
    const type = row.type || 'string'
    const raw = row.value == null ? '' : String(row.value)
    if (type === 'number') {
      const trimmed = raw.trim()
      if (!trimmed || Number.isNaN(Number(trimmed))) {
        throw new Error(`字段「${key}」的值不是有效数字`)
      }
      out[key] = Number(trimmed)
    } else if (type === 'boolean') {
      out[key] = raw.trim().toLowerCase() === 'true'
    } else if (type === 'json') {
      try {
        out[key] = JSON.parse(raw)
      } catch {
        throw new Error(`字段「${key}」不是合法的 JSON`)
      }
    } else {
      out[key] = raw
    }
  }
  return out
}
