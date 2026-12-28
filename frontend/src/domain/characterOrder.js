// 将拖动角色插入目标序位。筛选未命中的角色保留各自的原始位置。
export function reorderVisible(ids, visible, from, to) {
  const start = visible.indexOf(from)
  const end = visible.indexOf(to)
  if (start < 0 || end < 0 || start === end) return ids
  const order = visible.slice()
  order.splice(start, 1)
  order.splice(end, 0, from)
  const slots = new Set(visible)
  let index = 0
  return ids.map(id => slots.has(id) ? order[index++] : id)
}
