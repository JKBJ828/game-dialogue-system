<template>
  <div
    ref="viewportRef"
    class="flow-viewport"
    @mousedown="onViewportMouseDown"
    @mousemove="onMouseMove"
    @mouseup="onMouseUp"
    @mouseleave="onMouseUp"
    @wheel.prevent="onWheel"
  >
    <!-- 画布右上角缩放与图例 -->
    <div class="canvas-hud" @mousedown.stop>
      <div class="legend">
        <span class="dot start"></span>起始
        <span class="dot dialogue"></span>对话
        <span class="dot branch"></span>分支
        <span class="dot end"></span>结束
      </div>
      <div class="zoom-controls">
        <el-button size="small" @click="zoomBy(0.85)">-</el-button>
        <span class="zoom-text">{{ Math.round(zoom * 100) }}%</span>
        <el-button size="small" @click="zoomBy(1.18)">+</el-button>
        <el-button size="small" @click="resetView">自适应</el-button>
      </div>
    </div>

    <!-- 连线提示 -->
    <div v-if="connectingSourceId" class="connect-banner">
      正在从节点 <b>{{ nodeMap.get(connectingSourceId)?.nodeKey }}</b> 创建分支连线，请点击目标节点，或
      <el-button size="small" type="danger" link @click="connectingSourceId = null">取消连线</el-button>
    </div>

    <!-- 可缩放平移的画布层 -->
    <div
      class="flow-stage"
      :style="{ transform: `translate(${pan.x}px, ${pan.y}px) scale(${zoom})` }"
    >
      <!-- SVG 有向边连线层 -->
      <svg class="edge-svg" width="3600" height="2000">
        <defs>
          <marker id="arrow-normal" markerWidth="10" markerHeight="10" refX="9" refY="3.5" orient="auto">
            <polygon points="0 0, 10 3.5, 0 7" fill="#64748b" />
          </marker>
          <marker id="arrow-branch" markerWidth="10" markerHeight="10" refX="9" refY="3.5" orient="auto">
            <polygon points="0 0, 10 3.5, 0 7" fill="#3b82f6" />
          </marker>
          <marker id="arrow-error" markerWidth="10" markerHeight="10" refX="9" refY="3.5" orient="auto">
            <polygon points="0 0, 10 3.5, 0 7" fill="#ef4444" />
          </marker>
        </defs>

        <g v-for="edge in renderedEdges" :key="edge.id">
          <path
            :d="edge.path"
            fill="none"
            :stroke="edge.isCycle ? '#ef4444' : edge.optionText ? '#3b82f6' : '#64748b'"
            :stroke-width="edge.isCycle ? 2.6 : 2"
            :stroke-dasharray="edge.isBackEdge ? '6,4' : ''"
            :marker-end="edge.isCycle ? 'url(#arrow-error)' : edge.optionText ? 'url(#arrow-branch)' : 'url(#arrow-normal)'"
          />
          <g v-if="edge.optionText" :transform="`translate(${edge.midX}, ${edge.midY})`">
            <rect
              :x="-edge.labelWidth / 2"
              y="-12"
              :width="edge.labelWidth"
              height="24"
              rx="12"
              fill="#ffffff"
              :stroke="edge.isCycle ? '#ef4444' : '#3b82f6'"
              stroke-width="1.2"
            />
            <text
              text-anchor="middle"
              dominant-baseline="central"
              font-size="11.5"
              :fill="edge.isCycle ? '#dc2626' : '#1d4ed8'"
            >
              {{ edge.shortLabel }}
            </text>
          </g>
        </g>
      </svg>

      <!-- 对话节点卡片层 -->
      <div
        v-for="node in nodes"
        :key="node.id"
        class="node-card"
        :class="[
          `type-${(node.nodeType || 'DIALOGUE').toLowerCase()}`,
          {
            selected: selectedNodeId === node.id,
            'has-error': errorNodeIds.has(node.id),
            'has-warning': !errorNodeIds.has(node.id) && warningNodeIds.has(node.id),
            'connect-target': connectingSourceId && connectingSourceId !== node.id
          }
        ]"
        :style="{ left: `${node.posX}px`, top: `${node.posY}px` }"
        @mousedown.stop="onNodeMouseDown($event, node)"
        @click.stop="onNodeClick(node)"
      >
        <div class="node-header">
          <span class="node-key">{{ node.nodeKey }}</span>
          <span class="node-type-tag">{{ typeLabel(node.nodeType) }}</span>
        </div>
        <div class="node-speaker">
          <span class="speaker-dot" :style="{ background: speakerColor(node.speaker) }"></span>
          <span class="speaker-name">{{ node.speaker || '旁白' }}</span>
          <span v-if="node.emotion && node.emotion !== 'normal'" class="emotion-tag">{{ node.emotion }}</span>
        </div>
        <div class="node-content">{{ node.content }}</div>
        <div class="node-footer">
          <span class="char-count">{{ Array.from(node.content || '').length }} 字</span>
          <button
            class="port-btn"
            title="从此节点拉出分支连线"
            @click.stop="startConnect(node.id)"
          >
            + 连线
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import {
  ElButton
} from 'element-plus'
import { computed, ref, reactive, watch, onMounted, onUnmounted } from 'vue'

const props = defineProps({
  nodes: { type: Array, default: () => [] },
  edges: { type: Array, default: () => [] },
  characters: { type: Array, default: () => [] },
  selectedNodeId: { type: Number, default: null },
  errorNodeIds: { type: Object, default: () => new Set() },
  warningNodeIds: { type: Object, default: () => new Set() },
  cycleNodeKeys: { type: Object, default: () => new Set() }
})

const emit = defineEmits(['select-node', 'move-node', 'create-edge'])

const NODE_W = 216
const NODE_H = 122

const viewportRef = ref(null)
const zoom = ref(1)
const pan = reactive({ x: 16, y: 24 })
const connectingSourceId = ref(null)

let dragState = null
let panState = null

const nodeMap = computed(() => new Map(props.nodes.map((n) => [n.id, n])))

const speakerColor = (name) => {
  const ch = props.characters.find((c) => c.name === name)
  return ch?.avatarColor || '#64748b'
}

const typeLabel = (t) => {
  const map = { START: '起始', DIALOGUE: '对话', BRANCH: '分支', END: '结束' }
  return map[t] || t
}

const renderedEdges = computed(() => {
  const result = []
  for (const e of props.edges) {
    const src = nodeMap.value.get(e.sourceNodeId)
    const tgt = nodeMap.value.get(e.targetNodeId)
    if (!src || !tgt) continue

    const sx = src.posX + NODE_W
    const sy = src.posY + NODE_H / 2
    const tx = tgt.posX
    const ty = tgt.posY + NODE_H / 2
    const isBackEdge = tx <= sx - 40

    let path = ''
    let midX = (sx + tx) / 2
    let midY = (sy + ty) / 2

    if (isBackEdge) {
      // 回环边向上弯曲，清晰展示循环路径
      const arcY = Math.min(src.posY, tgt.posY) - 55
      path = `M ${sx} ${sy} C ${sx + 70} ${arcY}, ${tx - 70} ${arcY}, ${tx} ${ty}`
      midX = (sx + tx) / 2
      midY = arcY + 12
    } else {
      const dx = Math.max(55, (tx - sx) * 0.48)
      path = `M ${sx} ${sy} C ${sx + dx} ${sy}, ${tx - dx} ${ty}, ${tx} ${ty}`
      midX = (sx + tx) / 2
      midY = (sy + ty) / 2
    }

    const shortLabel = e.optionText
      ? e.optionText.length > 12
        ? e.optionText.slice(0, 12) + '…'
        : e.optionText
      : ''
    const labelWidth = Math.max(70, shortLabel.length * 12 + 20)
    const isCycle = props.cycleNodeKeys.has(src.nodeKey) && props.cycleNodeKeys.has(tgt.nodeKey)

    result.push({
      ...e,
      path,
      midX,
      midY,
      shortLabel,
      labelWidth,
      isBackEdge,
      isCycle
    })
  }
  return result
})

const startConnect = (sourceId) => {
  connectingSourceId.value = sourceId
}

const onNodeClick = (node) => {
  if (connectingSourceId.value) {
    if (connectingSourceId.value !== node.id) {
      emit('create-edge', { sourceNodeId: connectingSourceId.value, targetNodeId: node.id })
    }
    connectingSourceId.value = null
    return
  }
  emit('select-node', node.id)
}

const onNodeMouseDown = (ev, node) => {
  if (ev.button !== 0 || connectingSourceId.value) return
  dragState = {
    node,
    startX: ev.clientX,
    startY: ev.clientY,
    origX: node.posX,
    origY: node.posY,
    moved: false
  }
}

const onViewportMouseDown = (ev) => {
  if (ev.button !== 0) return
  panState = {
    startX: ev.clientX,
    startY: ev.clientY,
    origPanX: pan.x,
    origPanY: pan.y
  }
}

const onMouseMove = (ev) => {
  if (dragState) {
    const dx = (ev.clientX - dragState.startX) / zoom.value
    const dy = (ev.clientY - dragState.startY) / zoom.value
    if (Math.abs(dx) > 2 || Math.abs(dy) > 2) dragState.moved = true
    dragState.node.posX = Math.max(10, Math.round(dragState.origX + dx))
    dragState.node.posY = Math.max(10, Math.round(dragState.origY + dy))
  } else if (panState) {
    pan.x = panState.origPanX + (ev.clientX - panState.startX)
    pan.y = panState.origPanY + (ev.clientY - panState.startY)
  }
}

const onMouseUp = () => {
  if (dragState && dragState.moved) {
    emit('move-node', {
      id: dragState.node.id,
      posX: dragState.node.posX,
      posY: dragState.node.posY
    })
  }
  dragState = null
  panState = null
}

// 缩放时保持鼠标下方的画布坐标不变，按钮默认以视口中心为锚点。
const zoomBy = (factor, event) => {
  const bounds = viewportRef.value.getBoundingClientRect()
  const x = event ? event.clientX - bounds.left : bounds.width / 2
  const y = event ? event.clientY - bounds.top : bounds.height / 2
  const scale = Math.min(1.5, Math.max(Math.min(0.1, zoom.value), zoom.value * factor))
  pan.x = x - (x - pan.x) * scale / zoom.value
  pan.y = y - (y - pan.y) * scale / zoom.value
  zoom.value = scale
}
const onWheel = ev => zoomBy(ev.deltaY > 0 ? 0.9 : 1 / 0.9, ev)

const resetView = () => {
  const viewport = viewportRef.value
  if (!viewport || !props.nodes.length) return
  // 布局坐标不含卡片尺寸。测量未缩放的卡片，单独留出图例、回环和边距。
  const cards = viewport.querySelectorAll('.node-card')
  if (!cards.length) return
  let left = Infinity, top = Infinity, right = -Infinity, bottom = -Infinity
  for (const card of cards) {
    left = Math.min(left, card.offsetLeft)
    top = Math.min(top, card.offsetTop)
    right = Math.max(right, card.offsetLeft + card.offsetWidth)
    bottom = Math.max(bottom, card.offsetTop + card.offsetHeight)
  }
  if (renderedEdges.value.some(e => e.isBackEdge)) top -= 55
  const width = viewport.clientWidth
  const height = viewport.clientHeight
  if (width <= 48 || height <= 90) return
  zoom.value = Math.min(1, (width - 48) / (right - left), (height - 90) / (bottom - top))
  pan.x = (width - (left + right) * zoom.value) / 2
  pan.y = (height + 42 - (top + bottom) * zoom.value) / 2
}
watch(() => props.nodes, () => {
  connectingSourceId.value = null
  resetView()
}, { flush: 'post' })
const resizeObserver = new ResizeObserver(resetView)
onMounted(() => resizeObserver.observe(viewportRef.value))
onUnmounted(() => resizeObserver.disconnect())
defineExpose({ resetView })
</script>

<style scoped>
.flow-viewport {
  position: relative;
  flex: 1;
  overflow: hidden;
  background-color: #f8fafc;
  background-image: radial-gradient(#cbd5e1 1px, transparent 1px);
  background-size: 20px 20px;
  cursor: grab;
  user-select: none;
}

.flow-viewport:active {
  cursor: grabbing;
}

.canvas-hud {
  position: absolute;
  top: 12px;
  right: 14px;
  z-index: 15;
  display: flex;
  align-items: center;
  gap: 12px;
  background: rgba(255, 255, 255, 0.94);
  padding: 6px 12px;
  border-radius: 8px;
  border: 1px solid #e2e8f0;
  box-shadow: 0 2px 6px rgba(15, 23, 42, 0.06);
}

.legend {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #475569;
}

.dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  display: inline-block;
}
.dot.start { background: #10b981; }
.dot.dialogue { background: #3b82f6; }
.dot.branch { background: #f59e0b; }
.dot.end { background: #8b5cf6; }

.zoom-controls {
  display: flex;
  align-items: center;
  gap: 4px;
}

.zoom-text {
  font-size: 12px;
  color: #334155;
  min-width: 40px;
  text-align: center;
}

.connect-banner {
  position: absolute;
  top: 12px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 18;
  background: #eff6ff;
  border: 1px solid #3b82f6;
  color: #1e40af;
  padding: 6px 16px;
  border-radius: 20px;
  font-size: 13px;
  box-shadow: 0 4px 12px rgba(59, 130, 246, 0.18);
}

.flow-stage {
  position: absolute;
  top: 0;
  left: 0;
  transform-origin: 0 0;
}

.edge-svg {
  position: absolute;
  top: 0;
  left: 0;
  pointer-events: none;
  overflow: visible;
}

.node-card {
  position: absolute;
  width: 216px;
  min-height: 122px;
  background: #ffffff;
  border-radius: 10px;
  border: 2px solid #cbd5e1;
  box-shadow: 0 3px 10px rgba(15, 23, 42, 0.08);
  cursor: pointer;
  transition: box-shadow 0.15s, border-color 0.15s;
  display: flex;
  flex-direction: column;
}

.node-card:hover {
  box-shadow: 0 6px 18px rgba(15, 23, 42, 0.14);
}

.node-card.type-start { border-top: 4px solid #10b981; }
.node-card.type-dialogue { border-top: 4px solid #3b82f6; }
.node-card.type-branch { border-top: 4px solid #f59e0b; }
.node-card.type-end { border-top: 4px solid #8b5cf6; }

.node-card.selected {
  border-color: #2563eb;
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.22);
}

.node-card.has-error {
  border-color: #ef4444;
  box-shadow: 0 0 0 3px rgba(239, 68, 68, 0.22);
}

.node-card.has-warning {
  border-color: #f59e0b;
  box-shadow: 0 0 0 3px rgba(245, 158, 11, 0.22);
}

.node-card.connect-target:hover {
  border-color: #10b981;
  box-shadow: 0 0 0 4px rgba(16, 185, 129, 0.3);
}

.node-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 6px 10px 4px;
  border-bottom: 1px solid #f1f5f9;
}

.node-key {
  font-size: 12px;
  font-weight: 700;
  color: #0f172a;
  font-family: Consolas, monospace;
}

.node-type-tag {
  font-size: 10.5px;
  padding: 1px 6px;
  border-radius: 4px;
  background: #f1f5f9;
  color: #475569;
  font-weight: 600;
}

.node-speaker {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px 2px;
}

.speaker-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.speaker-name {
  font-size: 12.5px;
  font-weight: 600;
  color: #1e293b;
}

.emotion-tag {
  font-size: 10px;
  color: #64748b;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  padding: 0 5px;
  border-radius: 3px;
}

.node-content {
  padding: 4px 10px 6px;
  font-size: 12px;
  color: #334155;
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
  flex: 1;
}

.node-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 4px 10px 6px;
  border-top: 1px dashed #f1f5f9;
}

.char-count {
  font-size: 11px;
  color: #94a3b8;
}

.port-btn {
  border: 1px solid #cbd5e1;
  background: #f8fafc;
  color: #334155;
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 4px;
  cursor: pointer;
}

.port-btn:hover {
  background: #3b82f6;
  color: #fff;
  border-color: #3b82f6;
}
</style>
