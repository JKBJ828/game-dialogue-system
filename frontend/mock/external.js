// 演示环境使用内存快照，绝不根据请求路径访问本机磁盘。
export function createExternalDemo(db, nextId, checkIntegrity) {
  const sources = new Map(), bindings = new Map(), snapshots = new Map()
  const list = projectId => [...sources.values()].filter(s => s.projectId === projectId)
  function removeChapter(id) {
    bindings.delete(id)
    snapshots.delete(id)
  }
  function removeProject(id) {
    for (const s of list(id)) {
      for (const b of bindings.values()) if (b.sourceId === s.id) removeChapter(b.chapterId)
      sources.delete(s.id)
    }
  }
  function snapshot(id) {
    snapshots.set(id, structuredClone({
      chapter: db.chapters.find(c => c.id === id),
      nodes: db.nodes.filter(n => n.chapterId === id),
      edges: db.edges.filter(e => e.chapterId === id),
      binding: bindings.get(id)
    }))
  }
  function imported(binding) {
    binding.lastWritebackStatus = 'IMPORTED'
    binding.lastWritebackMessage = '已导入内存示例'
  }
  function write(b, onlyAuto) {
    const id = b.chapterId
    let status = 'SYNCED', message = '已模拟写回，未修改本机文件'
    if (onlyAuto && !sources.get(b.sourceId).autoWriteback) {
      status = 'PAUSED'
      message = '自动写回已关闭'
    } else if (!checkIntegrity(id).passed) {
      status = 'DRAFT'
      message = '结构检查未通过，仅保留草稿'
    }
    b.lastWritebackStatus = status
    b.lastWritebackMessage = message
    if (status === 'SYNCED') snapshot(id)
    return { bound:true, status, message }
  }
  function handle(url, method, body, send) {
    const [, , , type, key, action] = url.pathname.split('/')
    const id = Number(key)
    const fail = message => send(null,400,message)
    if (type === 'projects') {
      if (!db.projects.some(p => p.id === id)) return fail('项目不存在')
      const items = list(id)
      if (method === 'GET') return send({ demo:true, sources:items,
        bindings:[...bindings.values()].filter(b => items.some(s => s.id === b.sourceId)) })
      if (method === 'POST' && action === 'import') {
        const path = body.path?.trim()
        if (!path) return fail('请输入示例文件名')
        if (items.some(s => s.filePath === path)) return send({ importedFileCount:0, importedChapterCount:0, skippedFiles:[path] })
        const src = { id:nextId(), projectId:id, categoryName:body.categoryName || '演示分类',
          filePath:path, fieldMappingJson:'{}', autoWriteback:1, presetType:body.presetType }
        sources.set(src.id,src)
        const chapterId = nextId(), start = nextId(), end = nextId()
        const itemKey = 'demo_' + chapterId
        db.chapters.push({ id:chapterId, projectId:id, chapterCode:itemKey, title:'示例对话', summary:'仅在内存中演示', versionNo:1, entryNodeId:start })
        for (const [i,nodeId] of [start,end].entries()) db.nodes.push({ id:nodeId, chapterId, nodeKey:i?'N002':'N001',
          nodeType:i?'END':'START', speaker:'旁白', content:i?'旅程结束。':'旅程开始。', emotion:'normal',
          nextNodeKey:i?null:'N002', posX:100+i*260, posY:160 })
        db.edges.push({id:nextId(),chapterId,sourceNodeId:start,targetNodeId:end,targetNodeKey:'N002',sortOrder:1})
        const b = { id:nextId(), chapterId, sourceId:src.id, itemKey, customHeadersJson:'{}' }
        imported(b)
        bindings.set(chapterId,b)
        snapshot(chapterId)
        return send({importedFileCount:1,importedChapterCount:1,sources:[src]})
      }
    }
    if (type === 'sources') {
      const src = sources.get(id)
      if (!src) return fail('数据源不存在')
      const linked = [...bindings.values()].filter(b => b.sourceId === id)
      if (method === 'PUT') {
        if (body.categoryName) src.categoryName = body.categoryName
        if (body.autoWriteback != null) src.autoWriteback = Number(!!body.autoWriteback)
        if (body.fieldMappingJson) src.fieldMappingJson = body.fieldMappingJson
        return send(src)
      }
      if (method === 'DELETE') {
        for (const b of linked) {
          removeChapter(b.chapterId)
          if (url.searchParams.get('deleteChapters') === 'true') {
            db.chapters = db.chapters.filter(c => c.id !== b.chapterId)
            for (const k of ['versions','nodes','edges']) db[k] = db[k].filter(x => x.chapterId !== b.chapterId)
          }
        }
        sources.delete(id)
        return send(null)
      }
      if (method === 'POST' && action === 'reimport') {
        for (const b of linked) {
          const snap = structuredClone(snapshots.get(b.chapterId))
          Object.assign(db.chapters.find(c => c.id === b.chapterId),snap.chapter)
          for (const k of ['nodes','edges']) db[k] = db[k].filter(x => x.chapterId !== b.chapterId).concat(snap[k])
          Object.assign(b,snap.binding)
          imported(b)
        }
        return send({source:src,importedChapterCount:linked.length})
      }
    }
    if (type === 'chapters') {
      const binding = bindings.get(id)
      if (!binding) return fail('章节未绑定')
      if (action === 'writeback' && method === 'POST') return send(write(binding,url.searchParams.get('onlyAuto') === 'true'))
      if (action === 'meta' && method === 'PUT') {
        const chapter = db.chapters.find(c => c.id === id)
        if (body.itemKey) chapter.chapterCode = binding.itemKey = body.itemKey
        if (body.customHeadersJson) binding.customHeadersJson = body.customHeadersJson
        for (const k of ['title','summary']) if (body[k] != null) chapter[k] = body[k]
        return send({chapter,binding,writeback:write(binding,true)})
      }
    }
    return fail('未知演示操作')
  }
  return { list, handle, removeChapter, removeProject }
}
