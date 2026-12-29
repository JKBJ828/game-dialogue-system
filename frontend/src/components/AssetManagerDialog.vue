<template>
  <el-dialog v-model="visible" title="世界书（角色 · 道具图鉴 · 术语 · 敏感词）" width="min(1080px, 96vw)" top="3vh" class="worldbook" destroy-on-close>
    <el-tabs v-model="activeTab">
      <!-- 角色库 -->
      <el-tab-pane label="角色库" name="characters">
        <CharacterLibrary :key="projectId" :people="characters" :nodes="nodes" :project-id="projectId"
          :project-name="projectName" :sorting="sorting" @reorder="reorderCharacters" @updated="refreshCharacters" />
      </el-tab-pane>

      <!-- RPG Maker 风格道具图鉴库 -->
      <el-tab-pane :label="`道具图鉴库 (${items.length})`" name="items">
        <ItemLibrary
          :key="projectId"
          :project-id="projectId"
          :project-name="projectName"
          :items="items"
          :detected-data-dir="detectedDataDir"
          @updated="refreshItems"
          @locate-node="onLocateNode"
        />
      </el-tab-pane>

      <!-- 术语库 -->
      <el-tab-pane label="世界观术语库" name="glossaries">
        <div class="inline-form">
          <el-input v-model="termForm.term" placeholder="标准术语" size="small" style="width: 130px" />
          <el-input v-model="termForm.aliases" placeholder="禁用别称(逗号分隔)" size="small" style="width: 180px" />
          <el-input v-model="termForm.category" placeholder="分类" size="small" style="width: 95px" />
          <el-input v-model="termForm.definition" placeholder="释义说明" size="small" style="flex: 1" />
          <el-button type="primary" size="small" @click="addGlossary">新增术语</el-button>
        </div>
        <el-table :data="glossaries" size="small" border style="margin-top: 10px">
          <el-table-column prop="term" label="标准术语" width="130" />
          <el-table-column prop="aliases" label="检测别称/误写" width="170" />
          <el-table-column prop="category" label="分类" width="90" />
          <el-table-column prop="definition" label="术语释义" />
          <el-table-column label="操作" width="75">
            <template #default="{ row }">
              <el-button type="danger" link size="small" @click="removeGlossary(row.id)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- 敏感词库 -->
      <el-tab-pane label="敏感词库" name="sensitive">
        <div class="inline-form">
          <el-input v-model="swForm.word" placeholder="敏感词" size="small" style="width: 150px" />
          <el-select v-model="swForm.level" size="small" style="width: 110px">
            <el-option label="严禁 (HIGH)" value="HIGH" />
            <el-option label="警告 (MEDIUM)" value="MEDIUM" />
            <el-option label="提示 (LOW)" value="LOW" />
          </el-select>
          <el-input v-model="swForm.category" placeholder="分类" size="small" style="width: 110px" />
          <el-input v-model="swForm.replacement" placeholder="建议替换词" size="small" style="flex: 1" />
          <el-button type="primary" size="small" @click="addSensitiveWord">新增敏感词</el-button>
        </div>
        <el-table :data="sensitiveWords" size="small" border style="margin-top: 10px">
          <el-table-column prop="word" label="敏感词" width="160" />
          <el-table-column prop="level" label="级别" width="100">
            <template #default="{ row }">
              <el-tag :type="row.level === 'HIGH' ? 'danger' : row.level === 'MEDIUM' ? 'warning' : 'info'" size="small">
                {{ row.level }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="category" label="分类" width="100" />
          <el-table-column prop="replacement" label="建议替换词" />
          <el-table-column label="操作" width="75">
            <template #default="{ row }">
              <el-button type="danger" link size="small" @click="removeSensitiveWord(row.id)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </el-dialog>
</template>

<script setup>
import {
  ElButton, ElDialog, ElInput, ElOption, ElSelect, ElTabPane, ElTable, ElTableColumn, ElTabs,
  ElTag, ElMessage
} from '../ui.js'
import { ref, reactive, watch } from 'vue'
import CharacterLibrary from './CharacterLibrary.vue'
import ItemLibrary from './ItemLibrary.vue'
import { assetApi } from '../api/dialogueApi'

const props = defineProps({
  modelValue: Boolean,
  initialTab: { type: String, default: 'characters' },
  projectId: Number,
  projectName: String,
  nodes: Array
})

const emit = defineEmits(['update:modelValue', 'updated', 'locate-node'])

const visible = ref(false)
const activeTab = ref('characters')
const characters = ref([])
const items = ref([])
const detectedDataDir = ref('')
const sorting = ref(false)
const glossaries = ref([])
const sensitiveWords = ref([])

const termForm = reactive({ term: '', aliases: '', category: '世界观', definition: '' })
const swForm = reactive({ word: '', level: 'MEDIUM', category: '通用', replacement: '***' })

watch(() => props.modelValue, (v) => {
  visible.value = v
  if (v) {
    activeTab.value = props.initialTab || 'characters'
    characters.value = []
    loadAll()
  }
})
watch(() => props.initialTab, (tab) => {
  if (visible.value && tab) activeTab.value = tab
})
watch(visible, (v) => emit('update:modelValue', v))

const loadAll = async () => {
  if (!props.projectId) return
  const project = props.projectId
  try {
    const [people, terms, words, itemPayload] = await Promise.all([
      assetApi.listCharacters(project),
      assetApi.listGlossaries(project),
      assetApi.listSensitiveWords(),
      assetApi.listItems(project)
    ])
    if (project !== props.projectId) return
    characters.value = people
    glossaries.value = terms
    sensitiveWords.value = words
    items.value = itemPayload?.items || []
    detectedDataDir.value = itemPayload?.detectedDataDir || ''
  } catch (err) { ElMessage.error(err.message) }
}

const reorderCharacters = async ordered => {
  if (sorting.value || !props.projectId) return
  const project = props.projectId
  const previous = characters.value
  const byId = new Map(previous.map(c => [c.id, c]))
  sorting.value = true
  characters.value = ordered.map(id => byId.get(id))
  try {
    await assetApi.reorderCharacters(project, previous.map(c => c.id), ordered)
    if (props.projectId === project) emit('updated')
  } catch (err) {
    if (props.projectId !== project) return
    characters.value = previous
    ElMessage.error(err.message || '排序保存失败')
    await refreshCharacters()
  } finally { sorting.value = false }
}

const refreshCharacters = async () => {
  emit('updated')
  await loadAll()
}

const refreshItems = async () => {
  emit('updated')
  await loadAll()
}

const onLocateNode = (target) => {
  visible.value = false
  emit('locate-node', target)
}

const addGlossary = async () => {
  if (!termForm.term) return ElMessage.warning('请输入标准术语')
  await assetApi.createGlossary({ ...termForm, projectId: props.projectId })
  termForm.term = ''
  termForm.aliases = ''
  termForm.definition = ''
  await loadAll()
  ElMessage.success('术语已添加')
}

const removeGlossary = async (id) => {
  await assetApi.deleteGlossary(id)
  await loadAll()
}

const addSensitiveWord = async () => {
  if (!swForm.word) return ElMessage.warning('请输入敏感词')
  await assetApi.createSensitiveWord({ ...swForm })
  swForm.word = ''
  await loadAll()
  ElMessage.success('敏感词已添加')
}

const removeSensitiveWord = async (id) => {
  await assetApi.deleteSensitiveWord(id)
  await loadAll()
}
</script>

<style scoped>
.inline-form {
  display: flex;
  gap: 8px;
  align-items: center;
}
</style>

<style>
.worldbook.el-dialog { padding: 20px 24px 24px; border-radius: 15px; margin-bottom: 3vh; }
.worldbook .el-dialog__header { padding-bottom: 4px; }
.worldbook .el-dialog__title { font-size: 20px; font-weight: 700; color: #192c4a; }
.worldbook .el-tabs__item { font-size: 15px; }
.worldbook .el-tabs__header { margin-bottom: 12px; }
.worldbook .el-tabs__nav-wrap::after { height: 1px; }
.worldbook .el-tab-pane { overflow-x: auto; }
</style>
