<template>
  <div class="inspector-panel">
    <div v-if="!node" class="empty-tip">
      <el-empty description="点击画布中的对话节点进行编辑" :image-size="72" />
    </div>

    <div v-else class="inspector-body">
      <div class="panel-header">
        <span>节点属性编辑</span>
        <el-button type="danger" size="small" plain @click="$emit('delete-node', node.id)">
          删除节点
        </el-button>
      </div>

      <el-form label-position="top" size="small">
        <div class="form-row">
          <el-form-item label="节点编码 (Key)" style="flex: 1">
            <el-input v-model="form.nodeKey" placeholder="如 N001" />
          </el-form-item>
          <el-form-item label="节点类型" style="flex: 1">
            <el-select v-model="form.nodeType" style="width: 100%">
              <el-option label="起始节点 (START)" value="START" />
              <el-option label="普通对话 (DIALOGUE)" value="DIALOGUE" />
              <el-option label="分支选择 (BRANCH)" value="BRANCH" />
              <el-option label="结束节点 (END)" value="END" />
            </el-select>
          </el-form-item>
        </div>

        <div class="form-row">
          <el-form-item label="说话人" style="flex: 1">
            <el-select
              v-model="form.speaker"
              filterable
              allow-create
              default-first-option
              style="width: 100%"
            >
              <el-option v-for="c in characters" :key="c.id" :label="c.name" :value="c.name" />
            </el-select>
          </el-form-item>
          <el-form-item label="表情" style="flex: 1">
            <el-select v-model="form.emotion" style="width: 100%">
              <el-option label="默认 (normal)" value="normal" />
              <el-option label="开心 (happy)" value="happy" />
              <el-option label="愤怒 (angry)" value="angry" />
              <el-option label="惊讶 (surprised)" value="surprised" />
              <el-option label="悲伤 (sad)" value="sad" />
            </el-select>
          </el-form-item>
        </div>

        <details v-if="imageSrc(speakerCard, 'sprite')" class="speaker-art">
          <summary>查看{{ form.speaker }}的角色立绘</summary>
          <img :src="imageSrc(speakerCard, 'sprite')" :alt="form.speaker + '的角色立绘'" />
        </details>
        <el-form-item>
          <template #label>
            <div class="content-label-row">
              <span>台词内容 ({{ Array.from(form.content || '').length }} 字)</span>
              <el-select
                v-if="items.length"
                :model-value="null"
                filterable
                size="small"
                placeholder="+ 插入道具"
                class="quick-item-select"
                @change="insertItemToContent"
              >
                <el-option
                  v-for="it in items"
                  :key="it.id"
                  :label="`${it.name} (${it.itemCode})`"
                  :value="it.id"
                />
              </el-select>
            </div>
          </template>
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="4"
            placeholder="请输入策划撰写的台词正文..."
          />
        </el-form-item>

        <el-form-item label="演出/音效备注">
          <el-input v-model="form.remark" placeholder="如 BGM、镜头特效、语音ID等" />
        </el-form-item>

        <el-button type="primary" size="small" style="width: 100%" @click="saveNode">
          保存节点修改
        </el-button>
      </el-form>

      <el-divider content-position="left">分支连线 / 跳转出口 ({{ outgoingEdges.length }})</el-divider>

      <div class="edge-list">
        <div v-for="edge in outgoingEdges" :key="edge.id" class="edge-item">
          <div class="edge-top">
            <span class="edge-arrow">
              →
              <el-tag size="small" :type="findTargetKey(edge) ? 'primary' : 'danger'">
                {{ findTargetKey(edge) || (edge.targetNodeKey + ' (缺失)') }}
              </el-tag>
            </span>
            <el-button type="danger" link size="small" @click="$emit('delete-edge', edge.id)">删除</el-button>
          </div>
          <el-select
            :model-value="findTargetKey(edge) ? edge.targetNodeId : null"
            size="small" placeholder="请选择有效的跳转目标" style="margin-top: 6px"
            @change="targetNodeId => emit('update-edge', edge, { targetNodeId })"
          >
            <el-option v-for="n in allNodes" :key="n.id" :label="n.nodeKey" :value="n.id" />
          </el-select>
          <el-input
            :disabled="!findTargetKey(edge)"
            v-model="drafts[edge.id].optionText" maxlength="200"
            size="small"
            placeholder="选项文本（单链剧情可留空）"
            style="margin-top: 6px"
            @change="optionText => emit('update-edge', edge, { optionText })"
          />
          <el-input
            :disabled="!findTargetKey(edge)"
            v-model="drafts[edge.id].conditionExpr" maxlength="200"
            size="small"
            placeholder="触发条件表达式（可选，如 agility >= 15）"
            style="margin-top: 4px"
            @change="conditionExpr => emit('update-edge', edge, { conditionExpr })"
          />
          <el-select
            v-if="items.length && findTargetKey(edge)"
            :model-value="null"
            filterable
            size="small"
            placeholder="+ 快捷填入持有道具条件 (has_item)"
            style="width: 100%; margin-top: 4px"
            @change="itemId => applyItemCondition(edge, itemId)"
          >
            <el-option
              v-for="it in items"
              :key="it.id"
              :label="`持有【${it.name}】(${it.itemCode})`"
              :value="it.id"
            />
          </el-select>
        </div>
      </div>

      <div class="add-edge-box">
        <div class="sub-label">新增跳转连线</div>
        <el-select v-model="newEdge.targetNodeId" size="small" placeholder="选择目标节点" style="width: 100%">
          <el-option
            v-for="n in allNodes.filter((x) => x.id !== node.id)"
            :key="n.id"
            :label="`${n.nodeKey} - ${n.speaker}: ${n.content.slice(0, 14)}`"
            :value="n.id"
          />
        </el-select>
        <el-input
          v-model="newEdge.optionText" maxlength="200"
          size="small"
          placeholder="玩家选项文案（留空表示直接跳转）"
          style="margin-top: 6px"
        />
        <el-button
          size="small"
          type="success"
          plain
          style="width: 100%; margin-top: 6px"
          :disabled="!newEdge.targetNodeId"
          @click="addEdge"
        >
          + 添加连线
        </el-button>
      </div>
    </div>
  </div>
</template>

<script setup>
import {
  ElButton, ElDivider, ElEmpty, ElForm, ElFormItem, ElInput, ElOption, ElSelect, ElTag
} from '../ui.js'
import { reactive, watch, computed } from 'vue'
import { imageSrc } from '../domain/characterImages.js'
import { formatItemInsertion } from '../domain/itemDatabase.js'

const props = defineProps({
  node: { type: Object, default: null },
  allNodes: { type: Array, default: () => [] },
  outgoingEdges: { type: Array, default: () => [] },
  characters: { type: Array, default: () => [] },
  items: { type: Array, default: () => [] }
})

const emit = defineEmits(['save-node', 'delete-node', 'add-edge', 'update-edge', 'delete-edge'])

const form = reactive({
  id: null,
  nodeKey: '',
  nodeType: 'DIALOGUE',
  speaker: '',
  emotion: 'normal',
  content: '',
  remark: ''
})

const speakerCard = computed(() => props.characters.find(c => c.name === form.speaker))
const drafts = reactive({})
watch(() => props.outgoingEdges, (edges) => {
  for (const id of Object.keys(drafts)) {
    if (!edges.some(e => String(e.id) === id)) delete drafts[id]
  }
  for (const edge of edges) {
    drafts[edge.id] ??= { optionText: edge.optionText, conditionExpr: edge.conditionExpr }
  }
}, { immediate: true })

const newEdge = reactive({
  targetNodeId: null,
  optionText: ''
})

watch(
  () => props.node,
  (n) => {
    if (n) {
      Object.assign(form, {
        id: n.id,
        chapterId: n.chapterId,
        nodeKey: n.nodeKey,
        nodeType: n.nodeType,
        speaker: n.speaker,
        emotion: n.emotion || 'normal',
        content: n.content,
        remark: n.remark || ''
      })
    }
    newEdge.targetNodeId = null
    newEdge.optionText = ''
  },
  { immediate: true }
)

const findTargetKey = (edge) => {
  const t = props.allNodes.find((n) => n.id === edge.targetNodeId)
  return t ? t.nodeKey : ''
}

const saveNode = () => {
  emit('save-node', { ...form })
}

const insertItemToContent = (itemId) => {
  const target = props.items.find((x) => x.id === itemId)
  if (!target) return
  form.content = (form.content || '') + formatItemInsertion(target, 'bracket')
}

const applyItemCondition = (edge, itemId) => {
  const target = props.items.find((x) => x.id === itemId)
  if (!target) return
  const expr = formatItemInsertion(target, 'condition')
  drafts[edge.id].conditionExpr = expr
  emit('update-edge', edge, { conditionExpr: expr })
}

const addEdge = () => {
  emit('add-edge', {
    sourceNodeId: props.node.id,
    targetNodeId: newEdge.targetNodeId,
    optionText: newEdge.optionText,
    conditionExpr: ''
  })
  newEdge.targetNodeId = null
  newEdge.optionText = ''
}
</script>

<style scoped>
.inspector-panel {
  width: 280px;
  flex-shrink: 0;
  background: #ffffff;
  border-left: 1px solid #e5e7eb;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
}

.empty-tip {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
}

.inspector-body {
  padding: 14px;
}

.panel-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 14px;
  font-weight: 600;
  margin-bottom: 12px;
  color: #0f172a;
}

.form-row {
  display: flex;
  gap: 8px;
}

.edge-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.edge-item {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 8px;
}

.edge-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.edge-arrow {
  font-size: 12px;
  font-weight: 600;
  color: #475569;
}

.add-edge-box {
  margin-top: 12px;
  padding: 10px;
  background: #f0fdf4;
  border: 1px dashed #86efac;
  border-radius: 6px;
}

.sub-label {
  font-size: 12px;
  font-weight: 600;
  color: #166534;
  margin-bottom: 6px;
}
</style>

<style scoped>
.speaker-art { margin:0 0 12px; color:#3563ad; font-size:13px; }
.speaker-art summary { cursor:pointer; }
.speaker-art img { width:100%;max-height:320px;object-fit:contain;margin-top:8px; }
.content-label-row { display: flex; justify-content: space-between; align-items: center; width: 100%; gap: 6px; }
.quick-item-select { width: 112px; }
</style>
