export const palette = [
  ['蓝色', '#3478ed'], ['绿色', '#109878'], ['橙色', '#e68a17'],
  ['红色', '#e24c62'], ['紫色', '#8955da'], ['灰色', '#62738a']
]

export function withoutPerson(graph, id) {
  return {
    nodes: graph.nodes.filter(n => n.id !== id),
    edges: graph.edges.filter(e => e.from !== id && e.to !== id)
  }
}

export function between(e, a, b) {
  return (e.from === a && e.to === b) || (e.to === a && e.from === b)
}

// 旧版无方向的关系同双箭头一样，占用两个方向。
export function conflictsWith(a,b) {
  return between(a,b.from,b.to) &&
    (a.direction !== 'single' || b.direction !== 'single' || a.from === b.from)
}

export function toWorld(view, x, y) {
  return { x: Math.round((x - view.x) / view.k), y: Math.round((y - view.y) / view.k) }
}

export function zoomAt(view, factor, x, y) {
  const k = Math.min(2, Math.max(Math.min(view.k, 0.15), view.k * factor))
  return { x: x - (x - view.x) * k / view.k, y: y - (y - view.y) * k / view.k, k }
}

export function frame(nodes, width, height) {
  if (!nodes.length) return { x: 0, y: 0, k: 1 }
  const xs = nodes.map(n => n.x), ys = nodes.map(n => n.y)
  const l = Math.min(...xs) - 82, r = Math.max(...xs) + 82
  const t = Math.min(...ys) - 62, b = Math.max(...ys) + 96
  const k = Math.min(1, Math.max(width - 36, 1) / (r - l), Math.max(height - 100, 1) / (b - t))
  return { x: (width - (l + r) * k) / 2, y: (height - 36 - (t + b) * k) / 2, k }
}

export function circle(ids) {
  const radius = ids.length <= 1 ? 0 : Math.max(200, ids.length * 37)
  return ids.map((id, i) => {
    const angle = (i * 2 + 1) * Math.PI / ids.length - Math.PI / 2
    return { id, x: Math.round(radius * Math.cos(angle)), y: Math.round(radius * Math.sin(angle)) }
  })
}

// 网格以画布原点为第一个格心，与平移和缩放无关。
export const CELL = 198
export function snapToGrid(nodes) {
  const occupied = new Set(), positions = new Map()
  const key = (x,y) => x + ',' + y
  const distance = (n,x,y) => Math.hypot(n.x - x, n.y - y)
  const reserve = (n,x,y) => {
    occupied.add(key(x,y))
    positions.set(n.id, { ...n, x, y })
  }
  const center = v => Math.round(v / CELL) * CELL || 0
  const candidates = nodes.map(n => {
    const x = center(n.x), y = center(n.y)
    return { n, x, y, d:distance(n,x,y) }
  }).sort((a,b) => a.d - b.d || a.n.id - b.n.id)

  // 先保留每格最近的头像，再让同格的其他头像逐圈寻找最近空位。
  const pending = []
  for (const c of candidates) {
    if (occupied.has(key(c.x,c.y))) pending.push(c)
    else reserve(c.n,c.x,c.y)
  }
  for (const {n,x,y} of pending) {
    let best = Infinity, bx, by
    const consider = (i,j) => {
      const px = x + i * CELL, py = y + j * CELL
      if (occupied.has(key(px,py))) return
      const d = distance(n,px,py)
      if (d < best) { best = d; bx = px; by = py }
    }
    for (let r = 1; (r - 0.5) * CELL < best; r++) {
      for (let i = -r; i <= r; i++) {
        consider(i,-r)
        consider(i,r)
        if (Math.abs(i) < r) { consider(-r,i); consider(r,i) }
      }
    }
    reserve(n,bx,by)
  }
  return nodes.map(n => positions.get(n.id))
}

// 头像半径 43，姓名牌在中心下方 48 至 74 像素。箭头留在两者之外。
function clearance(dx,dy,name,offset) {
  const radius = Math.sqrt(49 ** 2 - offset ** 2)
  if (dy <= 0) return radius
  const half = Math.min(80, 12 + Array.from(name).length * 7) + 5
  // 从偏移后的直线上求离开姓名牌的距离。
  const x = -dy * offset, y = dx * offset
  const enter = (44-y)/dy, exit = (80-y)/dy
  if (!dx) return Math.abs(x) <= half ? Math.max(radius,exit) : radius
  const left = (-half-x)/dx, right = (half-x)/dx
  const end = Math.min(exit,Math.max(left,right))
  return Math.max(enter,Math.min(left,right)) <= end ? Math.max(radius,end) : radius
}

export function arrowSegment(a,b,fromName,toName,paired = false) {
  const length = Math.hypot(b.x-a.x, b.y-a.y)
  if (!length) return null
  const dx = (b.x-a.x)/length, dy = (b.y-a.y)/length
  // 每条单箭头沿行进方向的右侧平移，反向线自然落在另一侧。
  const offset = paired ? 21 : 0
  const x = -dy * offset, y = dx * offset
  const start = clearance(dx,dy,fromName,offset)
  const end = toName == null ? 0 : clearance(-dx,-dy,toName,-offset)
  if (length <= start + end) return null
  return { x1:a.x+x+dx*start, y1:a.y+y+dy*start, x2:b.x+x-dx*end, y2:b.y+y-dy*end }
}
