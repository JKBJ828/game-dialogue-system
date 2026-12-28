<template>
  <main class="network">
    <header class="mast">
      <a href="#/" @click="leave"><el-icon><ArrowLeft /></el-icon>返回工作台</a>
      <span class="divider"></span>
      <el-icon class="brand-icon"><Share /></el-icon>
      <h1>角色关系网</h1>
      <span class="project">{{ projectName }}</span>
      <span class="status" :class="{ warn: failed }"><i></i>{{ status }}</span>
    </header>
    <div class="workspace">
      <aside v-show="!folded">
        <div class="library-title"><h2>角色库</h2><span>{{ people.length }}</span></div>
        <el-input v-model="query" placeholder="搜索名称、编码或定位" :prefix-icon="Search" clearable />
        <p class="hint">拖动角色卡到画布，或点击 ＋ 添加</p>
        <div class="roster">
          <div v-for="c in results" :key="c.id" class="brief" :class="{ used: byId.has(c.id) }"
               :data-character="c.id" :draggable="!byId.has(c.id)" @dragstart="startDrag($event, c.id)" @dragend="incoming = null">
            <NetworkAvatar :person="c" />
            <div class="brief-text">
              <div><strong :title="c.name">{{ c.name }}</strong><span>{{ c.roleType || 'NPC' }}</span></div>
              <small :title="summary(c)">{{ summary(c) }}</small>
            </div>
            <button v-if="byId.has(c.id)" class="locate" :aria-label="'定位' + c.name" title="已加入，点击定位" @click="locate(c.id)">
              <el-icon><Aim /></el-icon>
            </button>
            <button v-else :aria-label="'添加' + c.name" title="添加到画布" @click="place(c.id)">
              <el-icon><Plus /></el-icon>
            </button>
          </div>
          <p v-if="!results.length && !loading" class="hint">{{ people.length ? '没有匹配的角色' : '请先在工作台的角色库中创建角色' }}</p>
        </div>
        <button class="add-all" :disabled="!available.length" @click="addAll">
          <el-icon><Plus /></el-icon>{{ available.length ? '加入全部可见角色' : '没有待加入的角色' }}
        </button>
      </aside>
      <section class="surface">
        <div class="bar">
          <button :title="folded ? '展开角色库' : '收起角色库'" @click="folded = !folded; closeTools()">
            <el-icon><Expand v-if="folded" /><Fold v-else /></el-icon>
          </button>
          <span class="stats"><b>{{ graph.nodes.length }}</b> 个角色 <i>·</i> <b>{{ graph.edges.length }}</b> 条关系</span>
          <span class="spacer"></span>
          <button title="撤销 Ctrl+Z" aria-label="撤销" :disabled="!history.length" @click="undo(true)"><el-icon><RefreshLeft /></el-icon></button>
          <button title="重做 Ctrl+Y" aria-label="重做" :disabled="!future.length" @click="undo(false)"><el-icon><RefreshRight /></el-icon></button>
          <span class="divider"></span>
          <button :disabled="graph.nodes.length < 2" @click="arrange"><el-icon><Refresh /></el-icon>环形排布</button>
          <button :disabled="!graph.nodes.length" title="将头像移至最近的空网格中心" @click="tidy">
            <el-icon><Grid /></el-icon>自动整理
          </button>
        </div>
        <div v-if="failed" class="error" role="alert">{{ failed }}
          <button v-if="!loading && !conflict" @click="save">重试保存</button>
          <button @click="reload">重新加载</button>
        </div>
        <div ref="stage" class="stage" :class="{ entering: incoming, linking: linking, moving: gesture }"
             @drop.prevent="drop" @dragover.prevent="dragOver" @wheel.prevent="wheel"
             @pointerdown="begin($event)" @pointermove="move" @pointerup="end" @pointercancel="cancelMove">
          <svg class="grid-paper" aria-hidden="true">
            <defs>
              <pattern id="network-dots" patternUnits="userSpaceOnUse" width="22" height="22">
                <circle cx="11" cy="11" r="1" fill="#cbd7e8" />
              </pattern>
              <pattern id="network-grid" patternUnits="userSpaceOnUse" :width="CELL" :height="CELL"
                       :patternTransform="'translate('+view.x+' '+view.y+') scale('+view.k+')'">
                <rect :width="CELL" :height="CELL" fill="url(#network-dots)" v-if="view.k > 0.4" />
                <path :d="`M0 ${CELL/2}H${CELL} M${CELL/2} 0V${CELL}`" stroke="#dce6f4" vector-effect="non-scaling-stroke" />
              </pattern>
            </defs>
            <rect width="100%" height="100%" fill="url(#network-grid)" />
          </svg>
          <div v-if="!graph.nodes.length && !loading" class="empty">
            <svg width="176" height="110" viewBox="0 0 176 110" aria-hidden="true">
              <path d="M34 76 88 29 142 76Z" stroke="#a7bce4" stroke-width="2" stroke-dasharray="5 5" fill="none" />
              <g v-for="(pt,i) in [[34,76],[88,29],[142,76]]" :key="i" :transform="'translate('+pt.join(' ')+')'">
                <circle r="26" fill="white" stroke="#dce6f6" stroke-width="2"/>
                <circle r="21" :fill="['#e6f4f0','#e0eaff','#f0e9ff'][i]"/>
                <g :fill="['#40a18e','#5685dd','#9877d5'][i]"><circle cy="-6" r="6"/><path d="M-11 11Q-11 0 0 2Q11 0 11 11Z"/></g>
              </g>
            </svg>
            <h2>{{ incoming ? '松开以放置角色' : '从角色库拖入第一个角色' }}</h2>
            <p>左键点击头像，选择箭头和颜色后拉出关系线</p>
          </div>
          <div class="world" :style="{ transform: 'translate(' + view.x + 'px,' + view.y + 'px) scale(' + view.k + ')' }">
            <svg class="wires" overflow="visible">
              <defs>
                <marker v-for="([,color],i) in palette" :key="i" :id="'arrow-'+i" markerUnits="userSpaceOnUse"
                        markerWidth="16" markerHeight="16" refX="15" refY="8" orient="auto-start-reverse">
                  <path d="M0 0 L16 8 L0 16 L3.5 8 Z" :fill="color" />
                </marker>
              </defs>
              <g v-for="(e,i) in wires" :key="e.from + '-' + e.to" class="wire" :class="emphasis(e)" :style="{ color: palette[e.color][1] }"
                 @pointerdown.stop @click.stop="openEdge(i,$event)">
                <title>{{ edgeName(e) }} · 点击编辑</title>
                <line v-if="e.segment" v-bind="e.segment" class="ink" :marker-start="e.start" :marker-end="e.end" />
                <line v-bind="e.hit" class="hit" />
              </g>
              <line v-if="preview?.segment" class="rubber" v-bind="preview.segment" :marker-start="preview.start"
                    :marker-end="preview.end" :stroke="palette[preview.color][1]" />
            </svg>
            <template v-for="(e,i) in wires" :key="'label'+i">
              <button v-if="e.label" class="edge-label" :class="emphasis(e)" :style="edgeStyle(e)" :aria-label="edgeName(e)"
                      :title="edgeName(e) + ' · ' + e.label + ' · 点击编辑'"
                      @pointerdown.stop @click.stop="openEdge(i,$event)">{{ e.label }}</button>
            </template>
            <button v-for="n in displayed" :key="n.id" class="person" :data-id="n.id" :aria-label="person(n.id).name"
                    :class="{ selected: selectedId === n.id, target: previewTarget === n.id }"
                    @pointerenter="hoverId=n.id" @pointerleave="hoverId=null"
                    :style="{ left:n.x+'px', top:n.y+'px' }" @pointerdown.stop="begin($event,n.id)"
                    @click.stop="choose(n,$event)">
              <NetworkAvatar :person="person(n.id)" />
              <span class="name" :title="person(n.id).name">{{ person(n.id).name }}</span>
            </button>
          </div>
          <div v-if="menu" ref="popup" class="popup" :style="{ left: menu.x+'px', top:menu.y+'px' }"
               @pointerdown.stop @wheel.stop @click.stop>
            <div class="popup-head">
              <NetworkAvatar v-if="menu.id" :person="person(menu.id)" />
              <strong>{{ menu.id ? person(menu.id).name : edgeName(menu) }}</strong>
              <button aria-label="关闭菜单" @click="closeTools"><el-icon><Close /></el-icon></button>
            </div>
            <div class="directions" role="group" aria-label="箭头类型">
              <button aria-label="单箭头" :aria-pressed="menu.direction === 'single'" @click="menu.direction='single'">
                <span aria-hidden="true">→</span>单箭头
              </button>
              <button aria-label="双箭头" :disabled="hasOpposite" :aria-pressed="menu.direction === 'double'" @click="menu.direction='double'">
                <span aria-hidden="true">↔</span>双箭头
              </button>
            </div>
            <p v-if="hasOpposite" class="paired-note">已有反向单箭头。删除其中一条后，可将另一条改为双箭头或调换方向。</p>
            <button v-else-if="!menu.id" class="reverse" :disabled="menu.direction !== 'single'" @click="reverse">
              <el-icon><Switch /></el-icon>调换方向
            </button>
            <div class="colors" aria-label="关系线颜色">
              <button v-for="([name,color],i) in palette" :key="name" :aria-label="name" :title="name"
                      :aria-pressed="menu.color === i" :style="{ background:color }" @click="menu.color=i">
                <el-icon v-if="menu.color === i"><Check /></el-icon>
              </button>
            </div>
            <el-input v-model="menu.label" maxlength="24" placeholder="关系名称（可选）" @keydown.enter.prevent="applyMenu" />
            <button class="primary" @click="applyMenu"><el-icon><Share /></el-icon>{{ menu.id ? '拉出关系线' : '保存关系' }}</button>
            <button class="danger" @click="remove"><el-icon><Delete /></el-icon>{{ menu.id ? '移除头像' : '删除关系线' }}</button>
          </div>
          <div v-if="linking" class="tip" @pointerdown.stop>
            <i :style="{ background:palette[linking.color][1] }"></i>点击另一个头像完成连线
            <button @click="closeTools">取消</button>
          </div>
          <div v-else-if="graph.nodes.length" class="instructions">左键点头像打开菜单 · 拖动空白处平移 · 滚轮缩放</div>
          <div class="zoom" @pointerdown.stop>
            <button aria-label="缩小" @click="zoom(0.83)"><el-icon><Minus /></el-icon></button>
            <button title="恢复 100%" @click="zoom(1/view.k)">{{ Math.round(view.k * 100) }}%</button>
            <button aria-label="放大" @click="zoom(1.2)"><el-icon><Plus /></el-icon></button>
            <span class="divider"></span><button @click="fit"><el-icon><FullScreen /></el-icon>适应画布</button>
          </div>
        </div>
      </section>
    </div>
  </main>
</template>
<script setup>
import { ref, computed, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { ArrowLeft, Share, Search, Aim, Plus, Minus, FullScreen, Grid, Refresh, Switch, Fold, Expand,
  Check, Delete, Close, RefreshLeft, RefreshRight } from '@element-plus/icons-vue'
import { ElIcon, ElInput, ElMessage } from '../ui.js'
import NetworkAvatar from './NetworkAvatar.vue'
import { useCharacterNetwork } from '../domain/useCharacterNetwork.js'
import { palette, conflictsWith, circle, CELL, snapToGrid, arrowSegment, zoomAt, frame, toWorld, withoutPerson } from '../domain/network.js'

const props = defineProps({ projectId: Number, projectName: String })
const stage = ref(null), popup = ref(null), query = ref(''), folded = ref(false)
const view = ref({ x:0, y:0, k:1 }), incoming = ref(null), focusId = ref(null)
const menu = ref(null), linking = ref(null), cursor = ref({ x:0, y:0 }), gesture = ref(null)
const { people, graph, status, failed, loading, saving, conflict, save, load, commit, step, history, future } =
  useCharacterNetwork(props.projectId, () => nextTick(fit))

const directory = computed(() => new Map(people.value.map(c => [c.id, c])))
const person = id => directory.value.get(id)
const summary = c => c.personality || c.description || c.charCode
const results = computed(() => people.value.filter(c =>
  [c.name,c.roleType,c.charCode,c.keywords].join(' ').toLowerCase().includes(query.value.toLowerCase().trim())))
const displayed = computed(() => {
  const g = gesture.value
  return g?.id && g.moved ? graph.value.nodes.map(n => n.id === g.id ? g.point : n) : graph.value.nodes
})
const byId = computed(() => new Map(displayed.value.map(n => [n.id, n])))
const available = computed(() => results.value.filter(c => !byId.value.has(c.id)))
const edgeName = e => person(e.from).name + (e.direction === 'single' ? ' → ' : ' ↔ ') + person(e.to).name
const directions = computed(() => new Set(graph.value.edges.map(e => e.from + ':' + e.to)))
const selectedId = computed(() => menu.value?.id ?? linking.value?.from ?? focusId.value)
function emphasis(e) {
  const id = selectedId.value
  if (id == null) return ''
  return e.from === id || e.to === id ? 'highlighted' : 'muted'
}
const hoverId = ref(null)
// 悬停在可补反向单箭头的头像上时，原线和预览线同时让出中线。
const previewTarget = computed(() => {
  const draft = linking.value, id = hoverId.value
  if (draft?.direction !== 'single' || id == null || !byId.value.has(id)) return null
  return graph.value.edges.some(e => e.direction === 'single' && e.from === id && e.to === draft.from) ? id : null
})
const paired = e => e.direction === 'single' && directions.value.has(e.to + ':' + e.from)
const hasOpposite = computed(() => menu.value?.index != null && paired(graph.value.edges[menu.value.index]))
function wire(e) {
  const a = byId.value.get(e.from), b = e.to ? byId.value.get(e.to) : cursor.value
  const marker = 'url(#arrow-' + e.color + ')'
  const split = paired(e) || (previewTarget.value != null && e.from === previewTarget.value && e.to === linking.value.from)
  const segment = arrowSegment(a,b,person(e.from).name,person(e.to)?.name,split)
  return {
    ...e, start:e.direction === 'single' ? null : marker, end:marker,
    split, segment, hit:segment || { x1:a.x, y1:a.y, x2:b.x, y2:b.y }
  }
}
const wires = computed(() => graph.value.edges.map(wire))
const preview = computed(() => linking.value && wire({ ...linking.value, to:previewTarget.value }))
function edgeStyle(e) {
  const {x1,y1,x2,y2} = e.segment || e.hit
  const width = Math.min(140, e.label.length * 13 + 24)
  const short = Math.abs(x2-x1) < width + 34 && Math.abs(y2-y1) < 62
  const vertical = Math.abs(y2-y1) > Math.abs(x2-x1)
  let dx = short && vertical ? width/2+8 : 0
  let dy = short && !vertical ? -21 : 0
  if (e.split) {
    // 竖向或较短的平行线把标签放在各自外侧，留出两条独立的点击区域。
    dx = vertical ? Math.sign(y1-y2) * (width/2+6) : 0
    dy = !vertical && short ? Math.sign(x2-x1)*21 : 0
  }
  return { left:((x1+x2)/2+dx)+'px', top:((y1+y2)/2+dy)+'px', color:palette[e.color][1] }
}
function closeTools() {
  menu.value = linking.value = focusId.value = null
}
function leave(e) {
  if (saving.value || (failed.value && !loading.value && !window.confirm('离开会丢失未保存的改动，仍要离开吗？'))) e.preventDefault()
}
function reload() {
  if (!loading.value && !window.confirm('重新加载会放弃未保存的修改，继续吗？')) return
  closeTools()
  load()
}
function undo(back) {
  closeTools()
  cancelMove()
  step(back)
  if (!graph.value.nodes.length) fit()
}
function fit() {
  if (!stage.value) return
  closeTools()
  view.value = frame(graph.value.nodes, stage.value.clientWidth, stage.value.clientHeight)
}
function local(e) {
  const b = stage.value.getBoundingClientRect()
  return { x:e.clientX-b.left, y:e.clientY-b.top }
}
function zoom(factor, x = stage.value.clientWidth/2, y = stage.value.clientHeight/2) {
  if (gesture.value) return
  menu.value = null
  view.value = zoomAt(view.value, factor, x, y)
  cursor.value = toWorld(view.value, x, y)
}
function wheel(e) {
  const { x,y } = local(e)
  zoom(e.deltaY > 0 ? 1/1.12 : 1.12,x,y)
}
function locate(id) {
  closeTools()
  const n = byId.value.get(id)
  view.value = { k:1, x:stage.value.clientWidth/2-n.x, y:stage.value.clientHeight/2-n.y-15 }
  focusId.value = id
}

function startDrag(e, id) {
  if (byId.value.has(id)) return e.preventDefault()
  closeTools()
  incoming.value = id
  e.dataTransfer.effectAllowed = 'copy'
  e.dataTransfer.setData('application/x-character-id', String(id))
}
function dragOver(e) {
  if (incoming.value) e.dataTransfer.dropEffect = 'copy'
}
function drop(e) {
  const id = Number(e.dataTransfer.getData('application/x-character-id'))
  if (!incoming.value || id !== incoming.value || !person(id)) return
  incoming.value = null
  const {x,y} = local(e)
  place(id, toWorld(view.value,x,y))
}
function place(id, pos) {
  if (byId.value.has(id)) return locate(id)
  closeTools()
  if (!pos) {
    const w = stage.value.clientWidth, h = stage.value.clientHeight
    const center = toWorld(view.value,w/2,h/2-10)
    pos = center
    for (let i=1; displayed.value.some(n => Math.abs(n.x-pos.x)<135 && Math.abs(n.y-pos.y)<145); i++) {
      const radius = 149 * Math.ceil(i / 6)
      pos = { x:center.x+Math.round(radius*Math.cos(i*Math.PI/3)), y:center.y+Math.round(radius*Math.sin(i*Math.PI/3)) }
    }
  }
  commit({ ...graph.value, nodes:[...graph.value.nodes, { id, ...pos }] })
  const v = view.value, px=pos.x*v.k+v.x, py=pos.y*v.k+v.y
  if (px < 50 || py < 45 || px > stage.value.clientWidth-50 || py > stage.value.clientHeight-105) fit()
  focusId.value = id
}
function addAll() {
  if (!graph.value.nodes.length) {
    commit({ ...graph.value, nodes:circle(available.value.map(c=>c.id)) })
  } else {
    const originX = Math.max(...graph.value.nodes.map(n=>n.x)) + 178
    const top = Math.min(...graph.value.nodes.map(n=>n.y))
    const added = available.value.map((c,i) => ({ id:c.id, x:originX+176*(i%4), y:top+164*Math.floor(i/4) }))
    commit({ ...graph.value, nodes:graph.value.nodes.concat(added) })
  }
  fit()
}
function arrange() {
  commit({ ...graph.value, nodes:circle(graph.value.nodes.map(n=>n.id)) })
  fit()
}

function tidy() {
  closeTools()
  const before = graph.value.nodes
  const nodes = snapToGrid(before)
  if (nodes.every((n,i) => n.x === before[i].x && n.y === before[i].y)) return
  commit({ ...graph.value, nodes })
  const v = view.value
  const visible = n => {
    const x = n.x*v.k+v.x, y = n.y*v.k+v.y
    return x >= 44*v.k && x <= stage.value.clientWidth-44*v.k &&
      y >= 44*v.k && y <= stage.value.clientHeight-76*v.k
  }
  if (nodes.some((n,i) => visible(before[i]) && !visible(n))) fit()
}

// 指针移动时只更新预览，松开后再写入一次。
let suppressClick = false
function begin(e,id) {
  if (e.button !== 0 || !e.isPrimary) return
  suppressClick = false
  if (!id) closeTools()
  if (linking.value || loading.value) return
  menu.value = null
  e.currentTarget.setPointerCapture(e.pointerId)
  gesture.value = { pointer:e.pointerId, id, x:e.clientX, y:e.clientY, moved:false,
    start:id ? byId.value.get(id) : view.value }
}
function move(e) {
  if (linking.value) {
    const { x,y } = local(e)
    cursor.value = toWorld(view.value,x,y)
  }
  const g = gesture.value
  if (!g || g.pointer !== e.pointerId) return
  const dx=e.clientX-g.x, dy=e.clientY-g.y
  if (!g.moved && Math.hypot(dx,dy)<4) return
  g.moved = true
  if (g.id) {
    g.point = { id:g.id, x:Math.round(g.start.x+dx/view.value.k), y:Math.round(g.start.y+dy/view.value.k) }
  } else {
    view.value = { ...g.start, x:g.start.x+dx, y:g.start.y+dy }
  }
}
function end(e) {
  const g = gesture.value
  if (!g || g.pointer !== e.pointerId) return
  suppressClick = g.moved
  if (g.moved && g.id) commit({ ...graph.value, nodes:displayed.value })
  gesture.value = null
}
function cancelMove() {
  if (gesture.value && !gesture.value.id) view.value = gesture.value.start
  gesture.value = null
}
let lastColor = 0
async function pop(data,x,y) {
  menu.value = { ...data, x, y }
  await nextTick()
  if (!popup.value || !menu.value) return
  const { offsetWidth:w, offsetHeight:h } = popup.value
  const room = stage.value.clientWidth-w-10
  const bottom = stage.value.clientHeight-h-10
  if (data.id) {
    // 比较头像周围的候选位置，优先露出高亮的箭头和关系名。
    const v = view.value, n = byId.value.get(data.id)
    const cx = v.x+n.x*v.k, cy = v.y+n.y*v.k, gap = 45*v.k+10
    const sides = [cx+gap,cx-gap-w]
    const candidates = sides.flatMap(px => [[px,y],[px,cy-h+44]])
    for (const py of [cy-gap-h,cy+80*v.k+10]) {
      for (const px of [cx-w/2,cx,cx-w]) candidates.push([px,py])
    }
    // 靠近边缘时，允许菜单再向外让出一段距离。
    for (const side of [-1,1]) {
      const px = cx + side*(gap+CELL*v.k) - (side < 0 ? w : 0)
      candidates.push([px,y],[px,cy-h+44])
    }
    const related = wires.value.filter(e => e.from === data.id || e.to === data.id)
    let best = Infinity
    for (const [px,py] of candidates) {
      const left = Math.max(8,Math.min(room,px)), top = Math.max(8,Math.min(bottom,py))
      const covers = (a,b,pad) => a>left-pad && a<left+w+pad && b>top-pad && b<top+h+pad
      let score = covers(cx,cy,gap-1) ? 10000 : 0
      for (const other of displayed.value) {
        if (other.id !== data.id && covers(v.x+other.x*v.k,v.y+other.y*v.k,44*v.k)) score += 8
      }
      for (const e of related) {
        const {x1,y1,x2,y2} = e.hit
        for (let i=0;i<=10;i++) {
          const a = v.x+(x1+(x2-x1)*i/10)*v.k, b = v.y+(y1+(y2-y1)*i/10)*v.k
          if (covers(a,b,10*v.k)) score += i===5 && e.label ? 6 : 1
        }
      }
      if (score < best) { best = score; x = left; y = top }
      if (!score) break
    }
  }
  menu.value.x = Math.max(8, Math.min(room, x))
  menu.value.y = Math.max(8, Math.min(y,bottom))
}
function choose(n,e) {
  if (suppressClick && e.detail) { suppressClick = false; return }
  focusId.value = null
  if (linking.value) {
    const draft = linking.value
    if (draft.from === n.id) return ElMessage.warning('请选择另一个角色')
    const next = { ...draft, to:n.id }
    const existing = graph.value.edges.findIndex(line => conflictsWith(line,next))
    if (existing >= 0) {
      closeTools()
      const line = graph.value.edges[existing]
      ElMessage.info(line.direction !== 'single' ? '已有双箭头，不能再添加其他连线' :
        draft.direction === 'double' ? '已有单箭头，请直接编辑已有关系' : '该方向已有单箭头，可直接编辑')
      return openEdge(existing,e)
    }
    commit({ ...graph.value, edges:[...graph.value.edges, next] })
    return closeTools()
  }
  const v = view.value
  pop({ id:n.id, direction:'single', color:lastColor, label:'' },n.x*v.k+v.x+45*v.k+10,n.y*v.k+v.y-44)
}
function openEdge(index,e) {
  if (linking.value) return
  const edge = graph.value.edges[index]
  const { x,y } = local(e)
  pop({ index, ...edge, direction:edge.direction ?? 'double', label:edge.label || '' },x+10,y-35)
}
function reverse() {
  const { from, to } = menu.value
  menu.value.from = to
  menu.value.to = from
}
function applyMenu() {
  const m = menu.value
  const label = m.label.trim(), { color, direction } = m
  lastColor = color
  if (m.id) {
    if (graph.value.nodes.length < 2) return ElMessage.info('请先再拖入一位角色')
    const n = byId.value.get(m.id)
    cursor.value = { x:n.x, y:n.y }
    linking.value = { from:m.id, color, label, direction }
  } else {
    const next = { from:m.from, to:m.to, color, label, direction }
    if (graph.value.edges.some((e,i) => i !== m.index && conflictsWith(e,next))) {
      return ElMessage.warning('与另一条单箭头冲突，请先删除其中一条')
    }
    const edges = graph.value.edges.map((e,i) => i === m.index ? next : e)
    commit({ ...graph.value, edges })
  }
  menu.value = null
}
function remove() {
  const m = menu.value
  const next = m.id ? withoutPerson(graph.value,m.id) :
    { ...graph.value, edges:graph.value.edges.filter((e,i)=>i!==m.index) }
  closeTools()
  commit(next)
  if (m.id) ElMessage.success('已从画布移除，角色库原档保留')
}
function keydown(e) {
  if (e.key === 'Escape') { cancelMove(); closeTools() }
  if (e.target.closest('input, textarea, [contenteditable]')) return
  if ((e.ctrlKey || e.metaKey) && ['z','y'].includes(e.key.toLowerCase())) {
    e.preventDefault()
    undo(e.key.toLowerCase() === 'z' && !e.shiftKey)
  }
}
onMounted(() => window.addEventListener('keydown',keydown))
onBeforeUnmount(() => window.removeEventListener('keydown',keydown))
</script>
<style scoped>
.network { --accent:#3067d1; --rule:#e0e6ef; --muted:#687994; width:100%;height:100dvh;display:flex;flex-direction:column; color:#1c2e48; font-size:14px; }
button,a { border:0; background:none; color:inherit; font:inherit; cursor:pointer; display:inline-flex; align-items:center; justify-content:center; gap:6px; border-radius:7px; }
button:disabled { opacity:.4; cursor:default; }
button:focus-visible,a:focus-visible { outline:2px solid #427bee; outline-offset:3px; }
.el-icon { font-size:17px; }
h1,h2 { font-size:17px; font-weight:600; }
.mast,.bar,.library-title,.status,.popup-head,.colors,.zoom,.tip { display:flex;align-items:center; }
.mast { height:60px; flex:none; padding:0 24px; background:#132239; color:#fff; gap:12px; }
.mast a { text-decoration:none; color:#d4e1f4; font-size:13px; }
.mast a:hover { color:white; }
.divider { height:18px; width:1px; background:var(--rule); margin:0 8px; }
.mast .divider { background:#41516a; }
.brand-icon { color:#86b6ff; font-size:21px; }
.project { font-size:13px; color:#b2c5e0; max-width:36vw; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.status { gap:7px; margin-left:auto; font-size:12px; color:#c6d4e6; white-space:nowrap; }
.status i,.tip i { width:8px; height:8px; border-radius:50%; background:#4bd8a7; }
.warn i { background:#f79e68; }
.workspace { display:flex; flex:1;min-height:0; }
aside { width:286px; flex:none; background:#fff; border-right:1px solid var(--rule); display:flex; flex-direction:column; padding:20px 16px 15px; }
.library-title { margin-bottom:14px; gap:9px; }
.library-title span { font-size:12px; font-weight:bold; color:var(--accent); background:#eef4ff; padding:2px 8px; border-radius:12px; }
.hint { font-size:12px; color:var(--muted); margin:12px 0; line-height:1.7; }
.roster { flex:1; min-height:0; overflow:auto; padding:2px; margin:0 -2px 14px; }
.brief { display:flex; align-items:center;gap:11px; padding:12px 9px 12px 11px; background:#fff;
  border:1px solid var(--rule); border-radius:11px; margin-bottom:10px; cursor:grab; user-select:none; }
.brief:hover { border-color:#99bafa; background:#f7faff; }
.brief.used { background:#f6f9fd; cursor:default; }
.brief-text { flex:1; min-width:0; }
.brief-text div { display:flex; align-items:center; gap:7px; margin-bottom:6px; }
.brief-text span { font-size:11px; color:#526885; background:#eaf0f8; padding:1px 5px; border-radius:4px;flex:none; }
.brief-text strong,.brief-text small,.popup-head strong { white-space:nowrap; text-overflow:ellipsis; overflow:hidden; }
.brief-text small { color:var(--muted); display:block; font-size:12px; }
.brief button { color:#456fab; width:26px; height:28px; flex:none; }
.brief button:hover,.bar button:not(:disabled):hover,.zoom button:hover,.popup-head button:hover { background:#e7efff; color:#245dc1; }
.brief .locate { color:#269578; }
.add-all,.primary { background:var(--accent); color:white; padding:10px 8px; font-weight:500; }
.add-all:not(:disabled):hover,.primary:hover { background:#1c54be; }
.surface { flex:1; min-width:0; display:flex;flex-direction:column; position:relative; }
.bar { flex-wrap:wrap; gap:6px; padding:8px 18px; background:white; border-bottom:1px solid var(--rule); }
.bar button,.zoom button,.popup-head button { color:#47607e; font-size:13px; padding:8px; }
.stats { color:var(--muted); font-size:13px; padding-left:6px; }
.stats b { font-size:15px; color:#273e5b; }
.stats i { margin:0 6px; font-style:normal; }
.spacer { flex:1; }
.error { background:#fff3e5; padding:9px 18px; color:#ab460d; }
.error button,.tip button { font-size:13px; font-weight:600; margin-left:10px; color:var(--accent); }
.stage { position:relative; flex:1; min-height:0; overflow:hidden; cursor:grab; user-select:none; touch-action:none;
  background-color:#f6f9fe; }
.grid-paper { position:absolute; inset:0; width:100%; height:100%; pointer-events:none; }
.entering { box-shadow:inset 0 0 0 3px #6a9af0; background-color:#eef5ff; }
.empty { color:#445e82; position:absolute; inset:0; display:flex; align-items:center; justify-content:center; flex-direction:column; pointer-events:none; padding-bottom:36px; text-align:center; }
.empty h2 { margin:18px 0 8px; font-size:19px; }
.empty p,.instructions { color:#7485a0; font-size:13px; }
.world,.wires { position:absolute; left:0; top:0; width:1px; height:1px; transform-origin:0 0; pointer-events:none; }
.ink,.rubber { stroke-width:3; pointer-events:none; }
.ink { stroke:currentColor; }
.rubber { stroke-dasharray:8 5; }
.hit { stroke:transparent; stroke-width:18; pointer-events:stroke; cursor:pointer; }
.wire:hover .ink { stroke-width:5; }
.wire.highlighted .ink { stroke-width:4; filter:drop-shadow(0 0 4px currentColor); }
.edge-label.highlighted { box-shadow:0 0 9px color-mix(in srgb,currentColor 48%,transparent); font-weight:600; }
.wire.muted,.edge-label.muted { opacity:.26; }
.wire.muted:hover,.edge-label.muted:hover { opacity:1; }
.person.target { outline:3px dashed var(--accent); outline-offset:4px; }
.edge-label { position:absolute; transform:translate(-50%,-50%); border-radius:16px; background:white; font-size:13px; line-height:20px;
  pointer-events:auto; border:1.5px solid; padding:1px 10px; max-width:140px; display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
.edge-label:hover { box-shadow:0 2px 8px #233f752b; }
.person { position:absolute; width:86px; height:86px; transform:translate(-50%,-50%); pointer-events:auto;
  border-radius:50%; border:4px solid white; background:white; box-shadow:0 0 0 1px #b5c5db,0 4px 16px #1c385327; }
.person .avatar { width:100%; height:100%; border-radius:50%; }
.person .name { position:absolute; top:calc(100% + 9px); left:50%; transform:translateX(-50%); line-height:24px;
  max-width:160px; font-weight:600; font-size:14px; padding:1px 12px; border-radius:16px; box-shadow:0 1px 5px #253f6819; background:#fff;
  overflow:hidden; white-space:nowrap; text-overflow:ellipsis; }
.person:hover,.person.selected { box-shadow:0 0 0 3px #4279dc,0 0 0 9px #3e79ee1a; }
.moving,.moving .person { cursor:grabbing; }
.linking,.linking .person { cursor:crosshair; }
.linking .hit,.linking .edge-label { pointer-events:none; }
.popup,.zoom,.tip { background:#fff; border:1px solid #dbe3f0; box-shadow:0 6px 25px #25375417; position:absolute; border-radius:12px; cursor:default; }
.popup { width:min(244px,97%); padding:13px; display:grid; gap:10px; z-index:4; max-height:calc(100% - 16px); overflow:auto; }
.popup-head { gap:9px; min-width:0; }
.popup-head .avatar { width:32px;height:32px;border-radius:50%; }
.popup-head button { margin-left:auto; padding:4px; }
.directions { display:flex; padding:3px; gap:3px; background:#eff3fa; border-radius:9px; }
.directions button { flex:1; height:32px; font-size:13px; color:#506481; }
.directions span { font-size:20px; line-height:1; }
.directions [aria-pressed=true] { color:var(--accent); background:white; box-shadow:0 1px 4px #18355c21; font-weight:600; }
.paired-note { margin:0; font-size:12px; line-height:1.6; color:var(--muted); }
.reverse { color:var(--accent); font-size:13px; padding:3px; }
.reverse:hover:not(:disabled) { background:#eef4ff; }
.colors { justify-content:space-between; padding:5px 3px; }
.colors button { width:25px;height:25px; border-radius:50%;color:#fff; }
.colors [aria-pressed=true] { outline:2px solid #9babc2; outline-offset:2px; }
.danger { color:#c6414f; padding:7px; font-size:13px; }
.danger:hover { background:#fff0f1; }
.zoom { right:19px; bottom:18px; padding:4px 6px; }
.tip { top:16px; left:50%; transform:translateX(-50%); padding:10px 16px; gap:10px; white-space:nowrap; }
.instructions { position:absolute; left:20px; bottom:28px; pointer-events:none; }
@media(max-width:980px) { aside { width:250px; } .instructions { display:none; } }
@media(max-width:720px) {
  aside { width:138px; padding:14px 8px; }
  .brief { padding:8px 3px; gap:4px; flex-wrap:wrap; }
  .brief .avatar { width:30px; height:30px; }
  .brief-text span,.brief-text small,.project,.brand-icon,.stats { display:none; }
  .brief-text div { margin:0; }
  .mast { padding:0 10px; gap:5px; }
  .mast h1 { font-size:15px; }
  .bar { padding:8px 4px; gap:2px; }
  .zoom { padding:3px; bottom:8px; right:4px; }
  .zoom button { padding:5px; }
  .tip { white-space:normal; width:94%; }
  .tip button { flex:none; }
}
</style>
