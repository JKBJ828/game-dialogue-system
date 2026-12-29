/**
 * Vite 开发期可选 Mock 中间件 (仅当 VITE_USE_MOCK=true 时启用)
 * 镜像 Spring Boot 后端完整 REST API 与图算法逻辑，便于无 MySQL 环境预览演示
 */
import { createExternalDemo } from './external.js'

export function mockApiPlugin() {
  let seq = 100
  const nextId = () => ++seq

  const networks = new Map()
  const db = {
    projects: [
      { id: 1, name: '星穹遗迹：失落纪元', code: 'STAR_RELIC', description: '一款架空奇幻题材的回合制角色扮演游戏，围绕古代星核遗迹展开多分支探索剧情。', genre: 'RPG', status: 1, createdBy: '张策划', createdAt: '2026-11-01 10:00:00' },
      { id: 2, name: '雾都侦探录', code: 'MIST_DETECTIVE', description: '维多利亚风格悬疑推理文字冒险游戏，包含大量证词分歧与多结局汇合。', genre: 'AVG', status: 1, createdBy: '李文案', createdAt: '2026-11-12 14:30:00' }
    ],
    chapters: [
      { id: 1, projectId: 1, chapterCode: 'CH01', title: '第一章：星核遗迹的入口', summary: '林夜与莉拉抵达沉没神殿大门，面对苏醒的古代守卫，可选择交涉、战斗或潜行，最终在星核大厅汇合。', sortOrder: 1, entryNodeId: 1, versionNo: 2 },
      { id: 2, projectId: 1, chapterCode: 'CH02', title: '第二章：回响大厅的抉择', summary: '深入遗迹中层，探索古代星象仪的秘密（含循环、死节点、悬空目标用于完整性校验演示）。', sortOrder: 2, entryNodeId: 10, versionNo: 1 },
      { id: 3, projectId: 2, chapterCode: 'EP01', title: '序幕：浓雾中的来信', summary: '贝克街事务所收到一封匿名求助信。', sortOrder: 1, entryNodeId: 20, versionNo: 1 }
    ],
    characters: [
      { id: 1, projectId: 1, charCode: 'CHAR_PROTAG', name: '林夜', roleType: '主角', avatarColor: '#3b82f6', personality: '冷静果断，略带吐槽属性', description: '年轻的星象学徒，持有残缺的星核罗盘。' },
      { id: 2, projectId: 1, charCode: 'CHAR_LYRA', name: '莉拉', roleType: '同伴', avatarColor: '#10b981', personality: '热情直率，擅长机关术', description: '遗迹探索协会的资深考古队员，熟悉古代符文。' },
      { id: 3, projectId: 1, charCode: 'CHAR_GUARD', name: '古代守卫', roleType: 'NPC', avatarColor: '#f59e0b', personality: '古板威严，按指令行事', description: '沉睡千年的构装体守卫，负责考验进入星核大厅的来访者。' },
      { id: 4, projectId: 1, charCode: 'CHAR_NARRATOR', name: '旁白', roleType: '旁白', avatarColor: '#64748b', personality: '客观沉稳，营造氛围', description: '场景描写与系统提示旁白。' }
    ],
    glossaries: [
      { id: 1, projectId: 1, term: '星核', aliases: '星之核心,星辰核', category: '世界观', definition: '古代文明遗留的高能晶石装置，是维系浮空遗迹运转的能量中枢。' },
      { id: 2, projectId: 1, term: '星象罗盘', aliases: '星盘,导航仪', category: '道具', definition: '主角林夜随身携带的遗物，可感应附近星核碎片的空间波动。' },
      { id: 3, projectId: 1, term: '遗迹探索协会', aliases: '考古会,探索团', category: '组织', definition: '由帝国学者与冒险者组成的民间学术组织，致力于发掘古代文明。' }
    ],
    items: [
      { id: 1, projectId: 1, itemCode: 'compass', name: '星象罗盘', aliases: '星盘', category: 'key_item', subCategory: '剧情关键道具', description: '感应星核碎片空间波动的古代遗物。', flavorText: '表盘上的指针总是指向沉没神殿深处。', noteTags: '<第一章关键道具>', lastSyncStatus: 'LOCAL' }
    ],
    sensitiveWords: [
      { id: 1, word: '暴力血腥', level: 'HIGH', category: '违禁', replacement: '激烈战斗' },
      { id: 2, word: '赌博', level: 'HIGH', category: '违禁', replacement: '博弈' },
      { id: 3, word: '傻瓜', level: 'LOW', category: '脏话', replacement: '笨蛋' },
      { id: 4, word: '外挂', level: 'MEDIUM', category: '违规', replacement: '异常程序' },
      { id: 5, word: '充钱', level: 'LOW', category: '营销', replacement: '获取资源' }
    ],
    nodes: [
      { id: 1, chapterId: 1, nodeKey: 'N001', nodeType: 'START', characterId: 4, speaker: '旁白', emotion: 'normal', content: '幽暗的石阶尽头，一扇刻满星轨符文的青铜巨门缓缓浮现，空气中弥漫着星核共鸣的低鸣。', nextNodeKey: 'N002', posX: 40, posY: 200, remark: 'BGM: 遗迹探险' },
      { id: 2, chapterId: 1, nodeKey: 'N002', nodeType: 'DIALOGUE', characterId: 2, speaker: '莉拉', emotion: 'surprised', content: '快看！那就是传说中的星核密室大门，星象罗盘的指针都在剧烈震动了！', nextNodeKey: 'N003', posX: 300, posY: 200, remark: '特效: 罗盘发光' },
      { id: 3, chapterId: 1, nodeKey: 'N003', nodeType: 'BRANCH', characterId: 3, speaker: '古代守卫', emotion: 'angry', content: '外来者止步。未经星象议会许可，擅闯遗迹者将被视为入侵者。请表明你们的来意。', nextNodeKey: null, posX: 560, posY: 200, remark: '守卫苏醒动画' },
      { id: 4, chapterId: 1, nodeKey: 'N004', nodeType: 'DIALOGUE', characterId: 1, speaker: '林夜', emotion: 'normal', content: '我们持有星象罗盘，受遗迹探索协会委托前来修复失控的星核。', nextNodeKey: 'N007', posX: 870, posY: 40, remark: '路线A: 交涉成功' },
      { id: 5, chapterId: 1, nodeKey: 'N005', nodeType: 'DIALOGUE', characterId: 2, speaker: '莉拉', emotion: 'angry', content: '废话少说，这台老古董已经逻辑错乱了，林夜，掩护我破坏它的核心回路！', nextNodeKey: 'N007', posX: 870, posY: 200, remark: '路线B: 触发战斗' },
      { id: 6, chapterId: 1, nodeKey: 'N006', nodeType: 'DIALOGUE', characterId: 1, speaker: '林夜', emotion: 'normal', content: '先别惊动它，左侧通风管道足够我们绕过去，莉拉跟紧我。', nextNodeKey: 'N007', posX: 870, posY: 360, remark: '路线C: 潜行绕行' },
      { id: 7, chapterId: 1, nodeKey: 'N007', nodeType: 'DIALOGUE', characterId: 4, speaker: '旁白', emotion: 'normal', content: '无论经过怎样的波折，两人终于穿过青铜巨门，踏入了璀璨夺目的星核中央大厅。', nextNodeKey: 'N008', posX: 1150, posY: 200, remark: '三线汇合节点' },
      { id: 8, chapterId: 1, nodeKey: 'N008', nodeType: 'END', characterId: 2, speaker: '莉拉', emotion: 'happy', content: '我们成功进来了！看中央祭坛上的星核，它还在运转……真正的调查现在才开始。', nextNodeKey: null, posX: 1410, posY: 200, remark: '第一章结束' },

      { id: 10, chapterId: 2, nodeKey: 'C2_001', nodeType: 'START', characterId: 1, speaker: '林夜', emotion: 'normal', content: '大厅四周回荡着奇怪的回声，这里似乎存在时间循环装置，别像傻瓜一样乱闯。', nextNodeKey: 'C2_002', posX: 40, posY: 160, remark: '' },
      { id: 11, chapterId: 2, nodeKey: 'C2_002', nodeType: 'BRANCH', characterId: 2, speaker: '莉拉', emotion: 'surprised', content: '小心！前面的符文石碑有两条通道，用星盘探测一下，我们要往哪边走？', nextNodeKey: null, posX: 320, posY: 160, remark: '' },
      { id: 12, chapterId: 2, nodeKey: 'C2_003', nodeType: 'DIALOGUE', characterId: 1, speaker: '林夜', emotion: 'normal', content: '这条通道又把我们带回了石碑前面……果然是循环陷阱！', nextNodeKey: 'C2_002', posX: 640, posY: 50, remark: '构成循环' },
      { id: 13, chapterId: 2, nodeKey: 'C2_004', nodeType: 'DIALOGUE', characterId: 2, speaker: '莉拉', emotion: 'sad', content: '这里是一条没有出口的死胡同，而且尚未配置后续剧情跳转。', nextNodeKey: null, posX: 640, posY: 260, remark: '无出口死节点' },
      { id: 14, chapterId: 2, nodeKey: 'C2_005', nodeType: 'DIALOGUE', characterId: 4, speaker: '旁白', emotion: 'normal', content: '一段尚未接入主线的隐藏彩蛋台词，目标指向不存在的节点。', nextNodeKey: 'C2_999', posX: 320, posY: 360, remark: '孤立节点+无效目标' },

      { id: 20, chapterId: 3, nodeKey: 'EP1_001', nodeType: 'START', characterId: null, speaker: '旁白', emotion: 'normal', content: '伦敦的浓雾笼罩着窗棂，一封火漆封口的信函被悄悄塞进了门缝。', nextNodeKey: 'EP1_002', posX: 80, posY: 180, remark: '' },
      { id: 21, chapterId: 3, nodeKey: 'EP1_002', nodeType: 'END', characterId: null, speaker: '侦探', emotion: 'normal', content: '“午夜十二点，泰晤士河旧码头见。”——看来今晚又无眠了。', nextNodeKey: null, posX: 380, posY: 180, remark: '' }
    ],
    edges: [
      { id: 1, chapterId: 1, sourceNodeId: 1, targetNodeId: 2, targetNodeKey: 'N002', optionText: '', conditionExpr: '', sortOrder: 1 },
      { id: 2, chapterId: 1, sourceNodeId: 2, targetNodeId: 3, targetNodeKey: 'N003', optionText: '', conditionExpr: '', sortOrder: 1 },
      { id: 3, chapterId: 1, sourceNodeId: 3, targetNodeId: 4, targetNodeKey: 'N004', optionText: '出示星象罗盘并和平交涉', conditionExpr: 'has_item("compass")', sortOrder: 1 },
      { id: 4, chapterId: 1, sourceNodeId: 3, targetNodeId: 5, targetNodeKey: 'N005', optionText: '直接拔剑迎战古代守卫', conditionExpr: '', sortOrder: 2 },
      { id: 5, chapterId: 1, sourceNodeId: 3, targetNodeId: 6, targetNodeKey: 'N006', optionText: '寻找侧翼通道潜行绕过', conditionExpr: 'agility >= 15', sortOrder: 3 },
      { id: 6, chapterId: 1, sourceNodeId: 4, targetNodeId: 7, targetNodeKey: 'N007', optionText: '', conditionExpr: '', sortOrder: 1 },
      { id: 7, chapterId: 1, sourceNodeId: 5, targetNodeId: 7, targetNodeKey: 'N007', optionText: '', conditionExpr: '', sortOrder: 1 },
      { id: 8, chapterId: 1, sourceNodeId: 6, targetNodeId: 7, targetNodeKey: 'N007', optionText: '', conditionExpr: '', sortOrder: 1 },
      { id: 9, chapterId: 1, sourceNodeId: 7, targetNodeId: 8, targetNodeKey: 'N008', optionText: '', conditionExpr: '', sortOrder: 1 },

      { id: 10, chapterId: 2, sourceNodeId: 10, targetNodeId: 11, targetNodeKey: 'C2_002', optionText: '', conditionExpr: '', sortOrder: 1 },
      { id: 11, chapterId: 2, sourceNodeId: 11, targetNodeId: 12, targetNodeKey: 'C2_003', optionText: '走左侧发光走廊', conditionExpr: '', sortOrder: 1 },
      { id: 12, chapterId: 2, sourceNodeId: 12, targetNodeId: 11, targetNodeKey: 'C2_002', optionText: '被迫折返石碑', conditionExpr: '', sortOrder: 1 },
      { id: 13, chapterId: 2, sourceNodeId: 11, targetNodeId: 13, targetNodeKey: 'C2_004', optionText: '走右侧暗门', conditionExpr: '', sortOrder: 2 },
      { id: 14, chapterId: 2, sourceNodeId: 14, targetNodeId: null, targetNodeKey: 'C2_999', optionText: '前往未实装节点', conditionExpr: '', sortOrder: 1 },

      { id: 20, chapterId: 3, sourceNodeId: 20, targetNodeId: 21, targetNodeKey: 'EP1_002', optionText: '', conditionExpr: '', sortOrder: 1 }
    ],
    versions: [
      {
        id: 1,
        chapterId: 1,
        versionNo: 1,
        versionTag: 'v1.0-线性初稿',
        commitMessage: '完成第一章开场与守卫交涉初稿',
        nodeCount: 8,
        edgeCount: 9,
        createdBy: '张策划',
        createdAt: '2026-12-10 15:20:00',
        snapshotJson: null
      }
    ]
  }
  // Initialize v1 snapshot for chapter 1
  db.versions[0].snapshotJson = JSON.stringify({
    nodes: db.nodes.filter((n) => n.chapterId === 1),
    edges: db.edges.filter((e) => e.chapterId === 1)
  })

  function refreshGraph(chapterId) {
    const ch = db.chapters.find(c => c.id === chapterId)
    const nodes = db.nodes.filter(n => n.chapterId === chapterId)
    const starts = nodes.filter(n => n.nodeType === 'START')
    ch.entryNodeId = starts.length === 1 ? starts[0].id : null
    const byId = new Map(nodes.map(n => [n.id, n]))
    const out = new Map(nodes.map(n => [n.id, []]))
    for (const e of db.edges) {
      if (e.chapterId !== chapterId) continue
      e.targetNodeKey = byId.get(e.targetNodeId)?.nodeKey ?? e.targetNodeKey
      out.get(e.sourceNodeId)?.push(e)
    }
    for (const n of nodes) {
      const edges = out.get(n.id)
      n.nextNodeKey = edges.length === 1 ? edges[0].targetNodeKey : null
    }
  }

  function checkIntegrity(chapterId) {
    const ch = db.chapters.find((c) => c.id === chapterId)
    const nodes = db.nodes.filter((n) => n.chapterId === chapterId)
    const edges = db.edges.filter((e) => e.chapterId === chapterId)
    const idMap = new Map(nodes.map((n) => [n.id, n]))
    const keyMap = new Map(nodes.map((n) => [n.nodeKey, n]))
    const outMap = new Map(nodes.map((n) => [n.id, []]))

    const brokenTargets = []
    const deadEndNodes = []
    const cycles = []
    const orphanNodes = []

    for (const e of edges) {
      const src = idMap.get(e.sourceNodeId)
      if (!src) continue
      if (!e.targetNodeId || !idMap.has(e.targetNodeId)) {
        brokenTargets.push({
          nodeId: src.id,
          nodeKey: src.nodeKey,
          speaker: src.speaker,
          severity: 'ERROR',
          message: `连线选项「${e.optionText || '默认跳转'}」指向的目标节点 [${e.targetNodeKey || e.targetNodeId}] 不存在`
        })
      } else {
        outMap.get(src.id).push(e)
      }
    }

    for (const n of nodes) {
      if (n.nextNodeKey && !keyMap.has(n.nextNodeKey) && !brokenTargets.some((b) => b.nodeId === n.id)) {
        brokenTargets.push({
          nodeId: n.id,
          nodeKey: n.nodeKey,
          speaker: n.speaker,
          severity: 'ERROR',
          message: `节点声明的默认跳转目标 [${n.nextNodeKey}] 在当前章节中不存在`
        })
      }
      if (n.nodeType !== 'END' && outMap.get(n.id).length === 0) {
        deadEndNodes.push({
          nodeId: n.id,
          nodeKey: n.nodeKey,
          speaker: n.speaker,
          severity: 'ERROR',
          message: `非结束节点 [${n.nodeKey}] 没有任何有效跳转出口，会导致剧情卡死`
        })
      }
    }

    const color = new Map()
    const stack = []
    const seenCycles = new Set()
    const dfs = (u) => {
      color.set(u, 1)
      stack.push(u)
      for (const e of outMap.get(u) || []) {
        const v = e.targetNodeId
        const c = color.get(v) || 0
        if (c === 1) {
          const idx = stack.indexOf(v)
          const pathKeys = stack.slice(idx).map((id) => idMap.get(id).nodeKey)
          pathKeys.push(idMap.get(v).nodeKey)
          const sig = pathKeys.join(' -> ')
          if (!seenCycles.has(sig)) {
            seenCycles.add(sig)
            cycles.push({ pathKeys, description: `检测到有向环路: ${sig}` })
          }
        } else if (c === 0) {
          dfs(v)
        }
      }
      stack.pop()
      color.set(u, 2)
    }
    for (const n of nodes) {
      if ((color.get(n.id) || 0) === 0) dfs(n.id)
    }

    const reachable = new Set()
    const queue = []
    for (const n of nodes) {
      if (n.nodeType === 'START') {
        reachable.add(n.id)
        queue.push(n.id)
      }
    }
    while (queue.length) {
      const curr = queue.shift()
      for (const e of outMap.get(curr) || []) {
        if (e.targetNodeId && !reachable.has(e.targetNodeId)) {
          reachable.add(e.targetNodeId)
          queue.push(e.targetNodeId)
        }
      }
    }
    for (const n of nodes) {
      if (!reachable.has(n.id)) {
        orphanNodes.push({
          nodeId: n.id,
          nodeKey: n.nodeKey,
          speaker: n.speaker,
          severity: 'WARNING',
          message: `节点 [${n.nodeKey}] 无法从任何起始(START)节点到达，属于孤立节点`
        })
      }
    }

    const entries = nodes.filter(n => n.nodeType === 'START')
    const entryIssue = entries.length === 1 ? null : '章节应有一个 START 节点，当前有 ' + entries.length + ' 个'
    const errorCount = Number(!!entryIssue) + brokenTargets.length + deadEndNodes.length + cycles.length
    const warningCount = orphanNodes.length
    return {
      chapterId,
      chapterTitle: ch?.title || '',
      passed: errorCount === 0,
      totalNodes: nodes.length,
      totalEdges: edges.length,
      errorCount,
      entryIssue,
      warningCount,
      brokenTargets,
      deadEndNodes,
      cycles,
      orphanNodes
    }
  }

  function exportChapter(chapterId, format) {
    const ch = db.chapters.find((c) => c.id === chapterId)
    const nodes = db.nodes.filter((n) => n.chapterId === chapterId).sort((a, b) => a.nodeKey.localeCompare(b.nodeKey))
    const edges = db.edges.filter((e) => e.chapterId === chapterId).sort((a, b) => a.sortOrder - b.sortOrder)
    const idMap = new Map(nodes.map((n) => [n.id, n]))
    const bySrc = new Map()
    for (const e of edges) {
      if (!bySrc.has(e.sourceNodeId)) bySrc.set(e.sourceNodeId, [])
      bySrc.get(e.sourceNodeId).push(e)
    }
    const fmt = (format || 'json').toLowerCase()
    let content = ''
    if (fmt === 'csv') {
      const esc = (s) => `"${String(s ?? '').replace(/"/g, '""').replace(/\n/g, ' ')}"`
      const rows = ['node_key,node_type,speaker,emotion,content,options_and_targets,remark']
      for (const n of nodes) {
        const trans = (bySrc.get(n.id) || [])
          .map((e) => `${e.optionText || 'NEXT'}->${idMap.get(e.targetNodeId)?.nodeKey || e.targetNodeKey || ''}`)
          .join(' | ')
        rows.push([n.nodeKey, n.nodeType, n.speaker, n.emotion, n.content, trans, n.remark].map(esc).join(','))
      }
      content = rows.join('\n')
    } else if (fmt === 'lua') {
      const esc = (s) => String(s ?? '').replace(/\\/g, '\\\\').replace(/"/g, '\\"').replace(/\n/g, '\\n')
      const lines = [
        '-- Auto-generated by Game Dialogue Management System',
        `-- Chapter: ${ch.chapterCode} ${ch.title}`,
        'return {',
        `    chapterCode = "${esc(ch.chapterCode)}",`,
        '    nodes = {'
      ]
      for (const n of nodes) {
        lines.push(`        ["${esc(n.nodeKey)}"] = {`)
        lines.push(`            type = "${esc(n.nodeType)}",`)
        lines.push(`            speaker = "${esc(n.speaker)}",`)
        lines.push(`            emotion = "${esc(n.emotion)}",`)
        lines.push(`            text = "${esc(n.content)}",`)
        lines.push('            options = {')
        for (const e of bySrc.get(n.id) || []) {
          const tKey = idMap.get(e.targetNodeId)?.nodeKey || e.targetNodeKey || ''
          lines.push(`                { text = "${esc(e.optionText)}", condition = "${esc(e.conditionExpr)}", next = "${esc(tKey)}" },`)
        }
        lines.push('            }')
        lines.push('        },')
      }
      lines.push('    }', '}')
      content = lines.join('\n')
    } else {
      const entries = nodes.filter(n => n.nodeType === 'START')
      const entryNode = entries.length === 1 ? entries[0].nodeKey : ''
      const nodeDict = Object.create(null)
      for (const n of nodes) {
        nodeDict[n.nodeKey] = {
          id: n.nodeKey,
          type: n.nodeType,
          speaker: n.speaker,
          emotion: n.emotion,
          text: n.content,
          remark: n.remark,
          options: (bySrc.get(n.id) || []).map((e) => ({
            text: e.optionText || '',
            condition: e.conditionExpr || '',
            next: idMap.get(e.targetNodeId)?.nodeKey || e.targetNodeKey || null
          }))
        }
      }
      content = JSON.stringify({ chapterCode: ch.chapterCode, title: ch.title, version: ch.versionNo, entryNode, nodes: nodeDict }, null, 2)
    }
    return { filename: `${ch?.chapterCode || 'chapter'}.${fmt}`, format: fmt, content }
  }

  function auditChapter(chapterId, charLimit = 60) {
    const ch = db.chapters.find((c) => c.id === chapterId)
    const nodes = db.nodes.filter((n) => n.chapterId === chapterId)
    const glossaries = db.glossaries.filter((g) => g.projectId === ch?.projectId)
    let totalChars = 0
    let maxSingleNodeChars = 0
    const speakerWordCounts = {}
    const sensitiveHits = []
    const glossaryWarnings = []
    const overLimitNodes = []

    for (const n of nodes) {
      const text = n.content || ''
      const len = Array.from(text).length
      totalChars += len
      if (len > maxSingleNodeChars) maxSingleNodeChars = len
      const spk = n.speaker || '旁白'
      speakerWordCounts[spk] = (speakerWordCounts[spk] || 0) + len
      if (len > charLimit) {
        overLimitNodes.push({ nodeId: n.id, nodeKey: n.nodeKey, speaker: spk, charCount: len })
      }
      for (const sw of db.sensitiveWords) {
        if (sw.word && text.includes(sw.word)) {
          sensitiveHits.push({ nodeId: n.id, nodeKey: n.nodeKey, speaker: spk, word: sw.word, level: sw.level, replacement: sw.replacement, snippet: text })
        }
      }
      for (const g of glossaries) {
        const aliases = (g.aliases || '').split(/[,，]/).map((s) => s.trim()).filter(Boolean)
        for (const alias of aliases) {
          if (text.includes(alias)) {
            glossaryWarnings.push({ nodeId: n.id, nodeKey: n.nodeKey, usedAlias: alias, standardTerm: g.term })
          }
        }
      }
    }
    return {
      chapterId,
      totalNodes: nodes.length,
      totalChars,
      maxSingleNodeChars,
      overLimitCount: overLimitNodes.length,
      charLimit,
      speakerWordCounts,
      sensitiveHits,
      glossaryWarnings,
      overLimitNodes
    }
  }

  const readBody = (req) =>
    new Promise((resolve) => {
      let data = ''
      req.setEncoding('utf8')
      req.on('data', (chunk) => (data += chunk))
      req.on('end', () => {
        try {
          resolve(data ? JSON.parse(data) : {})
        } catch {
          resolve({})
        }
      })
    })

  const external = createExternalDemo(db, nextId, checkIntegrity)
  const send = (res, data, code = 200, message = 'success') => {
    res.setHeader('Content-Type', 'application/json; charset=utf-8')
    res.end(JSON.stringify({ code, message, data }))
  }

  return {
    name: 'mock-api-plugin',
    configureServer(server) {
      server.middlewares.use(async (req, res, next) => {
        if (!req.url || !req.url.startsWith('/api')) return next()
        const urlObj = new URL(req.url, 'http://localhost')
        const path = urlObj.pathname
        const method = req.method.toUpperCase()
        const body = ['POST', 'PUT'].includes(method) ? await readBody(req) : {}

        if (path.startsWith('/api/external/')) {
          return external.handle(urlObj, method, body, (...args) => send(res, ...args))
        }

        // Projects
        if (path === '/api/projects' && method === 'GET') return send(res, db.projects)
        if (path === '/api/projects' && method === 'POST') {
          const item = { ...body, id: nextId(), status: 1, createdAt: new Date().toISOString().slice(0, 19).replace('T', ' ') }
          db.projects.unshift(item)
          return send(res, item)
        }
        let m
        if ((m = path.match(/^\/api\/projects\/(\d+)\/character-network$/))) {
          const id = Number(m[1])
          if (!db.projects.some(p => p.id === id)) return send(res, null, 400, '项目不存在')
          const g = networks.get(id) || { revision: 0, nodes: [], edges: [] }
          if (method === 'GET') return send(res, g)
          if (method === 'PUT') {
            if (g.revision !== body.revision) return send(res, null, 409, '关系网已在其他页面更新，请重新加载')
            const ids = new Set(body.nodes.map(n => n.id))
            const occupied = new Set()
            if (ids.size !== body.nodes.length || body.nodes.some(n =>
              !db.characters.some(c => c.id === n.id && c.projectId === id) ||
              ![n.x,n.y].every(v => Number.isFinite(v) && Math.abs(v) <= 1e6))) return send(res, null, 400, '角色或坐标无效')
            for (const e of body.edges) {
              const forward = e.from + ':' + e.to, reverse = e.to + ':' + e.from
              if (occupied.has(forward) || (e.direction !== 'single' && occupied.has(reverse)) ||
                !ids.has(e.from) || !ids.has(e.to) || e.from === e.to ||
                !['single','double'].includes(e.direction ?? 'double') ||
                !Number.isInteger(e.color) || e.color < 0 || e.color >= 6 || e.label?.length > 24)
                return send(res, null, 400, '连线无效')
              occupied.add(forward)
              if (e.direction !== 'single') occupied.add(reverse)
            }
            const edges = body.edges.map(e => ({ ...e, direction:e.direction ?? 'double' }))
            networks.set(id, { ...body, edges, revision: g.revision + 1 })
            return send(res, g.revision + 1)
          }
        }
        if ((m = path.match(/^\/api\/projects\/(\d+)$/))) {
          const id = Number(m[1])
          if (method === 'PUT') {
            const idx = db.projects.findIndex((p) => p.id === id)
            if (idx >= 0) db.projects[idx] = { ...db.projects[idx], ...body, id }
            return send(res, db.projects[idx])
          }
          if (method === 'DELETE') {
            if (!db.projects.some(p => p.id === id)) return send(res, null, 400, '项目不存在')
            const cascade = urlObj.searchParams.get('cascade') === 'true'
            if (!cascade && [...db.characters, ...db.glossaries, ...db.chapters, ...external.list(id)].some(x => x.projectId === id)) {
              return send(res, null, 409, '项目仍有关联数据')
            }
            const ids = new Set(db.chapters.filter(c => c.projectId === id).map(c => c.id))
            db.versions = db.versions.filter(v => !ids.has(v.chapterId))
            db.edges = db.edges.filter(e => !ids.has(e.chapterId))
            db.nodes = db.nodes.filter(n => !ids.has(n.chapterId))
            db.characters = db.characters.filter(c => c.projectId !== id)
            db.glossaries = db.glossaries.filter(g => g.projectId !== id)
            networks.delete(id)
            external.removeProject(id)
            db.projects = db.projects.filter((p) => p.id !== id)
            db.chapters = db.chapters.filter((c) => c.projectId !== id)
            return send(res, null)
          }
        }

        // Chapters
        if (path === '/api/chapters' && method === 'GET') {
          const projectId = Number(urlObj.searchParams.get('projectId'))
          return send(res, db.chapters.filter((c) => c.projectId === projectId))
        }
        if (path === '/api/chapters' && method === 'POST') {
          const item = { ...body, id: nextId(), versionNo: 1, sortOrder: body.sortOrder || 1 }
          db.chapters.push(item)
          return send(res, item)
        }
        if ((m = path.match(/^\/api\/chapters\/(\d+)$/))) {
          const id = Number(m[1])
          if (method === 'PUT') {
            const idx = db.chapters.findIndex((c) => c.id === id)
            if (idx >= 0) db.chapters[idx] = { ...db.chapters[idx], ...body, id }
            return send(res, db.chapters[idx])
          }
          if (method === 'DELETE') {
            external.removeChapter(id)
            db.chapters = db.chapters.filter((c) => c.id !== id)
            db.versions = db.versions.filter(v => v.chapterId !== id)
            db.nodes = db.nodes.filter((n) => n.chapterId !== id)
            db.edges = db.edges.filter((e) => e.chapterId !== id)
            return send(res, null)
          }
        }
        if ((m = path.match(/^\/api\/chapters\/(\d+)\/graph$/)) && method === 'GET') {
          const id = Number(m[1])
          return send(res, {
            chapter: db.chapters.find((c) => c.id === id),
            nodes: db.nodes.filter((n) => n.chapterId === id),
            edges: db.edges.filter((e) => e.chapterId === id)
          })
        }
        if ((m = path.match(/^\/api\/chapters\/(\d+)\/integrity-check$/)) && method === 'GET') {
          return send(res, checkIntegrity(Number(m[1])))
        }
        if ((m = path.match(/^\/api\/chapters\/(\d+)\/export$/)) && method === 'GET') {
          return send(res, exportChapter(Number(m[1]), urlObj.searchParams.get('format') || 'json'))
        }
        if ((m = path.match(/^\/api\/chapters\/(\d+)\/audit$/)) && method === 'GET') {
          return send(res, auditChapter(Number(m[1]), Number(urlObj.searchParams.get('charLimit') || 60)))
        }
        if ((m = path.match(/^\/api\/chapters\/(\d+)\/versions$/))) {
          const id = Number(m[1])
          if (method === 'GET') {
            return send(res, db.versions.filter((v) => v.chapterId === id).sort((a, b) => b.versionNo - a.versionNo))
          }
          if (method === 'POST') {
            const ch = db.chapters.find((c) => c.id === id)
            const nextVer = (ch.versionNo || 0) + 1
            ch.versionNo = nextVer
            const nodes = db.nodes.filter((n) => n.chapterId === id)
            const edges = db.edges.filter((e) => e.chapterId === id)
            const ver = {
              id: nextId(),
              chapterId: id,
              versionNo: nextVer,
              versionTag: body.versionTag || `v${nextVer}.0`,
              commitMessage: body.commitMessage || '保存剧情快照',
              nodeCount: nodes.length,
              edgeCount: edges.length,
              createdBy: body.createdBy || '主策划',
              createdAt: new Date().toISOString().slice(0, 19).replace('T', ' '),
              snapshotJson: JSON.stringify({ nodes, edges })
            }
            db.versions.unshift(ver)
            return send(res, ver)
          }
        }
        if ((m = path.match(/^\/api\/chapters\/(\d+)\/versions\/(\d+)\/rollback$/)) && method === 'POST') {
          const chId = Number(m[1])
          const vId = Number(m[2])
          const ver = db.versions.find((v) => v.id === vId && v.chapterId === chId)
          if (ver && ver.snapshotJson) {
            const snap = JSON.parse(ver.snapshotJson)
            db.nodes = db.nodes.filter((n) => n.chapterId !== chId).concat(snap.nodes)
            db.edges = db.edges.filter((e) => e.chapterId !== chId).concat(snap.edges)
            refreshGraph(chId)
          }
          return send(res, null)
        }

        if ((m = path.match(/^\/api\/chapters\/(\d+)\/positions$/)) && method === 'PUT') {
          const chapter = Number(m[1])
          const map = new Map(db.nodes.filter(n => n.chapterId === chapter).map(n => [n.id, n]))
          if (!Array.isArray(body) || body.some(p => !map.has(p.id) || !Number.isFinite(p.posX) || !Number.isFinite(p.posY))) {
            return send(res, null, 400, '排版包含失效或跨章节点')
          }
          for (const { id, posX, posY } of body) Object.assign(map.get(id), { posX, posY })
          return send(res, null)
        }

        // Nodes & Edges
        if (path === '/api/nodes' || /^\/api\/nodes\/\d+$/.test(path) && method === 'PUT') {
          const id = Number(path.split('/').pop())
          const old = db.nodes.find(n => n.id === id)
          const chapter = body.chapterId ?? old?.chapterId
          const key = (body.nodeKey ?? old?.nodeKey ?? '').trim()
          if (!key || !db.chapters.some(c => c.id === chapter) || (old && old.chapterId !== chapter)) {
            return send(res, null, 400, '节点编码或章节无效')
          }
          if (db.nodes.some(n => n.id !== id && n.chapterId === chapter && n.nodeKey.toLowerCase() === key.toLowerCase())) {
            return send(res, null, 409, '编码已存在')
          }
          body.nodeKey = key
        }
        if (path === '/api/edges' || /^\/api\/edges\/\d+$/.test(path) && method === 'PUT') {
          const old = db.edges.find(e => e.id === Number(path.split('/').pop()))
          const e = { ...old, ...body }
          if ((old && (e.chapterId !== old.chapterId || e.sourceNodeId !== old.sourceNodeId)) ||
              ![e.sourceNodeId, e.targetNodeId].every(id => db.nodes.some(n => n.id === id && n.chapterId === e.chapterId))) {
            return send(res, null, 400, '节点不存在或不属于本章')
          }
          Object.assign(body, e)
        }
        if (path === '/api/nodes' && method === 'POST') {
          const item = { ...body, id: nextId(), posX: body.posX ?? 200, posY: body.posY ?? 200 }
          db.nodes.push(item)
          refreshGraph(item.chapterId)
          return send(res, item)
        }
        if ((m = path.match(/^\/api\/nodes\/(\d+)\/position$/)) && method === 'PUT') {
          const n = db.nodes.find((x) => x.id === Number(m[1]))
          if (n) {
            n.posX = body.posX
            n.posY = body.posY
          }
          return send(res, null)
        }
        if ((m = path.match(/^\/api\/nodes\/(\d+)$/))) {
          const id = Number(m[1])
          if (method === 'PUT') {
            const idx = db.nodes.findIndex((x) => x.id === id)
            if (idx >= 0) db.nodes[idx] = { ...db.nodes[idx], ...body, id }
            if (idx >= 0) refreshGraph(db.nodes[idx].chapterId)
            return send(res, db.nodes[idx])
          }
          if (method === 'DELETE') {
            const chapter = db.nodes.find(x => x.id === id)?.chapterId
            db.nodes = db.nodes.filter((x) => x.id !== id)
            db.edges = db.edges.filter((e) => e.sourceNodeId !== id && e.targetNodeId !== id)
            if (chapter) refreshGraph(chapter)
            return send(res, null)
          }
        }
        if (path === '/api/edges' && method === 'POST') {
          const tgt = db.nodes.find((n) => n.id === body.targetNodeId)
          const sortOrder = db.edges.filter(e => e.sourceNodeId === body.sourceNodeId)
            .reduce((max, e) => Math.max(max, e.sortOrder ?? 0), 0) + 1
          const item = { sortOrder, ...body, id: nextId(), targetNodeKey: tgt?.nodeKey || body.targetNodeKey || null }
          db.edges.push(item)
          refreshGraph(item.chapterId)
          return send(res, item)
        }
        if ((m = path.match(/^\/api\/edges\/(\d+)$/))) {
          const id = Number(m[1])
          if (method === 'PUT') {
            const idx = db.edges.findIndex((x) => x.id === id)
            const tgt = db.nodes.find((n) => n.id === body.targetNodeId)
            if (idx >= 0) db.edges[idx] = { ...db.edges[idx], ...body, id, targetNodeKey: tgt?.nodeKey || body.targetNodeKey }
            if (idx >= 0) refreshGraph(db.edges[idx].chapterId)
            return send(res, db.edges[idx])
          }
          if (method === 'DELETE') {
            const chapter = db.edges.find(x => x.id === id)?.chapterId
            db.edges = db.edges.filter((x) => x.id !== id)
            if (chapter) refreshGraph(chapter)
            return send(res, null)
          }
        }

        // Assets
        if (method === 'PUT' && (m = path.match(/^\/api\/projects\/(\d+)\/character-order$/))) {
          const pid = Number(m[1])
          if (!db.projects.some(p => p.id === pid)) return send(res, null, 400, '项目不存在')
          const members = db.characters.filter(c => c.projectId === pid)
          const { previous, ordered } = body
          if (!Array.isArray(previous) || previous.length !== members.length ||
            members.some((c,i) => c.id !== previous[i])) return send(res, null, 409, '角色列表已变化，请按最新列表重新排序')
          const byId = new Map(members.map(c => [c.id, c]))
          if (!Array.isArray(ordered) || ordered.length !== members.length ||
            new Set(ordered).size !== members.length || ordered.some(id => !byId.has(id))) {
            return send(res, null, 400, '角色不能缺失、重复或跨项目')
          }
          let i = 0
          db.characters = db.characters.map(c => c.projectId === pid ? byId.get(ordered[i++]) : c)
          return send(res, null)
        }
        if (path === '/api/characters' && method === 'GET') {
          const pid = Number(urlObj.searchParams.get('projectId'))
          return send(res, db.characters.filter((c) => c.projectId === pid))
        }
        if ((path === '/api/characters' && method === 'POST') ||
          (method === 'PUT' && (m = path.match(/^\/api\/characters\/(\d+)$/)))) {
          const old = method === 'PUT' ? db.characters.find(c => c.id === Number(m[1])) : null
          if (!db.projects.some(p => p.id === body.projectId) || (method === 'PUT' && old?.projectId !== body.projectId)) {
            return send(res, null, 400, '项目或角色不存在')
          }
          if (!body.name?.trim() || !body.charCode?.trim()) return send(res, null, 400, '请输入编码和名称')
          if (db.characters.some(c => c.projectId === body.projectId && c !== old &&
            (c.charCode.toLowerCase() === body.charCode.toLowerCase() || c.name === body.name))) {
            return send(res, null, 400, '当前项目已有相同的角色编码或名称')
          }
          const item = { ...old, ...body, id: old?.id ?? nextId() }
          if (old) Object.assign(old, item)
          else db.characters.push(item)
          return send(res, item)
        }
        if ((m = path.match(/^\/api\/characters\/(\d+)$/)) && method === 'DELETE') {
          const id = Number(m[1])
          const graph = networks.get(db.characters.find(c => c.id === id)?.projectId)
          if (graph?.nodes.some(n => n.id === id)) {
            graph.nodes = graph.nodes.filter(n => n.id !== id)
            graph.edges = graph.edges.filter(e => e.from !== id && e.to !== id)
            graph.revision++
          }
          db.characters = db.characters.filter((c) => c.id !== Number(m[1]))
          return send(res, null)
        }
        if (path === '/api/glossaries' && method === 'GET') {
          const pid = Number(urlObj.searchParams.get('projectId'))
          return send(res, db.glossaries.filter((g) => g.projectId === pid))
        }
        if (path === '/api/glossaries' && method === 'POST') {
          const item = { ...body, id: nextId() }
          db.glossaries.push(item)
          return send(res, item)
        }
        if ((m = path.match(/^\/api\/glossaries\/(\d+)$/)) && method === 'DELETE') {
          db.glossaries = db.glossaries.filter((g) => g.id !== Number(m[1]))
          return send(res, null)
        }
        if (path === '/api/sensitive-words' && method === 'GET') return send(res, db.sensitiveWords)
        if (path === '/api/sensitive-words' && method === 'POST') {
          const item = { ...body, id: nextId() }
          db.sensitiveWords.push(item)
          return send(res, item)
        }
        if ((m = path.match(/^\/api\/sensitive-words\/(\d+)$/)) && method === 'DELETE') {
          db.sensitiveWords = db.sensitiveWords.filter((s) => s.id !== Number(m[1]))
          return send(res, null)
        }
        if (path === '/api/items' && method === 'GET') {
          const pid = Number(urlObj.searchParams.get('projectId'))
          return send(res, { items: db.items.filter((x) => x.projectId === pid), detectedDataDir: '' })
        }
        if (path === '/api/items' && method === 'POST') {
          const item = { ...body, id: nextId(), lastSyncStatus: 'LOCAL', lastSyncMessage: '演示模式已保存' }
          db.items.push(item)
          return send(res, item)
        }
        if ((m = path.match(/^\/api\/items\/(\d+)$/)) && method === 'PUT') {
          const target = db.items.find((x) => x.id === Number(m[1]))
          if (!target) return send(res, null, 404, '未找到道具')
          Object.assign(target, body, { id: target.id })
          return send(res, target)
        }
        if ((m = path.match(/^\/api\/items\/(\d+)$/)) && method === 'DELETE') {
          db.items = db.items.filter((x) => x.id !== Number(m[1]))
          return send(res, null)
        }
        if ((m = path.match(/^\/api\/items\/(\d+)\/references$/)) && method === 'GET') {
          return send(res, [])
        }

        return next()
      })
    }
  }
}
