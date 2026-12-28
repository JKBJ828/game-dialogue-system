// BFS 以最少跳数分层。不可达节点单列，环路和悬空边不产生额外层级。
export function layoutGraph(nodes, edges) {
  const adj = new Map(nodes.map(n => [n.id, []]))
  for (const { sourceNodeId: from, targetNodeId: to } of edges) {
    if (adj.has(to)) adj.get(from)?.push(to)
  }
  const queue = nodes.filter(n => n.nodeType === 'START').map(n => n.id)
  if (!queue.length && nodes.length) queue.push(nodes[0].id)
  const depth = new Map(queue.map(id => [id, 0]))
  let last = 0
  for (let i = 0; i < queue.length; i++) {
    const from = queue[i]
    for (const to of adj.get(from)) {
      if (depth.has(to)) continue
      last = depth.get(from) + 1
      depth.set(to, last)
      queue.push(to)
    }
  }
  const rows = new Map()
  return nodes.map(({ id }) => {
    const column = depth.get(id) ?? last + 1
    const row = rows.get(column) ?? 0
    rows.set(column, row + 1)
    return { id, posX: 40 + column * 280, posY: 60 + row * 165 }
  })
}

export function nextNodeKey(nodes, prefix) {
  const used = new Set(nodes.map(n => n.nodeKey.toLowerCase()))
  let i = nodes.length
  let key
  do {
    key = prefix + '_' + String(++i).padStart(3, '0')
  } while (used.has(key.toLowerCase()))
  return key
}
