<template>
  <div class="rm-item-db">
    <!-- 顶部工具栏：RPG Maker 数据库总览 + 一键从游戏目录同步 / 手动浏览导入 / 新建道具 -->
    <div class="rm-toolbar">
      <div class="rm-toolbar-left">
        <strong>{{ projectName || '当前项目' }}</strong>
        <span class="rm-count-pill">共 {{ items.length }} 件道具</span>
        <span v-if="detectedDataDir" class="rm-dir-hint" :title="detectedDataDir">
          已识别数据目录：<code>{{ shortPath(detectedDataDir) }}</code>
        </span>
      </div>
      <div class="rm-toolbar-actions">
        <el-button
          v-if="detectedDataDir"
          size="small"
          type="success"
          plain
          :loading="importing"
          @click="syncBoundDirectory"
        >
          同步游戏目录全部道具
        </el-button>
        <el-button size="small" plain :loading="importing" @click="openImportBox">
          导入道具表 / 目录…
        </el-button>
        <el-button size="small" type="primary" :icon="Plus" @click="startCreate">
          新建道具
        </el-button>
      </div>
    </div>

    <!-- RPG Maker 风格五大分类切页 -->
    <div class="rm-cat-tabs" role="tablist">
      <button
        v-for="t in ITEM_CATEGORY_TABS"
        :key="t.key"
        type="button"
        class="rm-cat-tab"
        :class="{ active: activeCategoryTab === t.key }"
        @click="activeCategoryTab = t.key"
      >
        <span>{{ t.label }}</span>
        <small>{{ tabCounts[t.key] || 0 }}</small>
      </button>
    </div>

    <!-- 主体：左列表 (Master) + 右详情表单 (Detail) -->
    <div class="rm-split">
      <!-- 左栏：RPG Maker 编号列表 -->
      <aside class="rm-master">
        <div class="rm-filter-bar">
          <el-input
            v-model="searchQuery"
            size="small"
            clearable
            placeholder="搜定名 / ID / 说明 / 套装…"
            :prefix-icon="Search"
          />
          <el-select
            v-if="sourceFileOptions.length > 1"
            v-model="sourceFilter"
            size="small"
            placeholder="全部来源表"
            style="width: 100%; margin-top: 6px"
          >
            <el-option label="全部来源文件" value="" />
            <el-option v-for="sf in sourceFileOptions" :key="sf" :label="sf" :value="sf" />
            <el-option label="仅工作台本地新建" value="__LOCAL__" />
          </el-select>
        </div>

        <div
          v-if="filteredList.length"
          class="rm-list"
          tabindex="0"
          @keydown.up.prevent="stepSelect(-1)"
          @keydown.down.prevent="stepSelect(1)"
        >
          <button
            v-for="(it, idx) in filteredList"
            :key="it.id"
            type="button"
            class="rm-list-row"
            :class="{ active: !creating && selectedId === it.id }"
            @click="selectItem(it)"
          >
            <span class="rm-idx">{{ formatRpgMakerIndex(globalIndexMap.get(it.id) ?? idx) }}</span>
            <span class="rm-icon-cell" :style="{ '--cat-color': categoryMeta(it.category).color }">
              <img v-if="itemMediaUrl(it, 'icon')" :src="itemMediaUrl(it, 'icon')" alt="" loading="lazy" />
              <i v-else>{{ categoryMeta(it.category).badge }}</i>
            </span>
            <span class="rm-row-main">
              <b>{{ it.name }}</b>
              <small>{{ it.itemCode }}<template v-if="it.subCategory"> · {{ it.subCategory }}</template></small>
            </span>
            <span
              class="rm-sync-dot"
              :class="(it.lastSyncStatus || 'LOCAL').toLowerCase()"
              :title="it.lastSyncMessage || syncStatusLabel(it)"
            ></span>
          </button>
        </div>

        <div v-else class="rm-empty-list">
          <p>{{ items.length ? '没有匹配的道具条目' : '当前项目尚未收录游戏道具' }}</p>
          <el-button v-if="items.length" size="small" link type="primary" @click="resetFilters">
            清空筛选条件
          </el-button>
          <el-button
            v-else-if="detectedDataDir"
            size="small"
            type="success"
            :loading="importing"
            @click="syncBoundDirectory"
          >
            一键导入已绑定目录道具
          </el-button>
          <el-button v-else size="small" type="primary" plain @click="openImportBox">
            选择游戏 data 目录导入
          </el-button>
        </div>
      </aside>

      <!-- 右栏：RPG Maker 数据库结构化编辑区 -->
      <section class="rm-detail">
        <div v-if="!creating && !currentItem" class="rm-empty-detail">
          <el-empty description="在左侧选择一件道具查看或编辑定名与说明，或点击右上角导入 / 新建" :image-size="76" />
        </div>

        <form v-else class="rm-form" @submit.prevent="saveCurrent">
          <!-- 详情页眉：编号 + 图标预览与自定义上传 + 来源状态 + 操作按钮 -->
          <header class="rm-detail-header">
            <div class="rm-icon-showcase">
              <div class="rm-big-icon" :style="{ '--cat-color': categoryMeta(draft.category).color }">
                <img v-if="previewIconSrc" :src="previewIconSrc" alt="" />
                <span v-else>{{ categoryMeta(draft.category).badge }}</span>
              </div>
              <div class="rm-icon-btns">
                <label class="rm-upload-btn">
                  上传图标
                  <input type="file" accept="image/png,image/jpeg" hidden @change="onPickIconFile" />
                </label>
                <button
                  v-if="draft.iconUpload || currentItem?.hasCustomIcon"
                  type="button"
                  class="rm-link-btn"
                  @click="clearCustomIcon"
                >
                  恢复默认
                </button>
                <button
                  v-if="!creating && currentItem?.hasIllustration"
                  type="button"
                  class="rm-link-btn"
                  @click="showIllustration = true"
                >
                  查看插画
                </button>
              </div>
            </div>

            <div class="rm-title-meta">
              <div class="rm-title-row">
                <span class="rm-badge-no">
                  {{ creating ? 'NEW' : '#' + formatRpgMakerIndex(globalIndexMap.get(currentItem.id) ?? 0) }}
                </span>
                <h3>{{ draft.name || '未命名道具' }}</h3>
                <el-tag size="small" :type="syncTagType(currentItem)" effect="plain">
                  {{ creating ? '新建草稿' : syncStatusLabel(currentItem) }}
                </el-tag>
              </div>
              <div class="rm-source-line">
                <template v-if="!creating && currentItem?.sourceFile">
                  <span>绑定文件：<code>{{ sourceFileName(currentItem.sourceFile) }}</code></span>
                  <template v-if="currentItem.shopSourceFile">
                    <span> + <code>{{ sourceFileName(currentItem.shopSourceFile) }}</code></span>
                  </template>
                  <span class="rm-auto-wb">
                    自动写回
                    <el-switch v-model="draft.autoWritebackBool" size="small" />
                  </span>
                </template>
                <template v-else-if="creating && detectedDataDir">
                  <span class="rm-auto-wb">
                    <el-switch v-model="draft.appendToSource" size="small" />
                    保存时同步追加写入 <code>{{ draft.category === 'collectible' ? 'collectibles.json' : 'items.json' }}</code>
                  </span>
                </template>
                <span v-else>工作台独立道具条目（可随时导出或供剧情引用）</span>
              </div>
            </div>

            <div class="rm-header-actions">
              <el-button
                v-if="!creating && currentItem?.sourceFile"
                size="small"
                type="success"
                plain
                :loading="writingBack"
                @click="forceWriteBack"
              >
                立即写回
              </el-button>
              <el-button
                v-if="!creating && currentItem"
                size="small"
                type="danger"
                plain
                :icon="Delete"
                @click="confirmRemove"
              >
                删除
              </el-button>
              <el-button size="small" type="primary" native-type="submit" :loading="saving">
                {{ creating ? '创建道具' : '保存修改' }}
              </el-button>
            </div>
          </header>

          <!-- 改名联动提示条 -->
          <div v-if="renamedFrom" class="rm-rename-banner">
            <span>
              定名变更：<b>「{{ renamedFrom }}」</b> → <b>「{{ draft.name.trim() }}」</b>。
              保存后可将旧名记入别称，或一键替换全项目台词中的旧名称。
            </span>
            <label class="rm-inline-chk">
              <input v-model="autoReplaceOnSave" type="checkbox" />
              保存时同步替换剧本中的旧道具名
            </label>
          </div>

          <!-- 第一区：基本设置（仿 RPG Maker 基本设置框） -->
          <fieldset class="rm-box">
            <legend>基本设置（定名与分类标识）</legend>
            <div class="rm-grid-4">
              <label class="rm-field span-2">
                <span>道具定名 (Name) <em>*</em></span>
                <el-input v-model="draft.name" size="small" maxlength="120" placeholder="如 旅人短剑 / 星光露珠石" />
              </label>

              <label class="rm-field span-2">
                <span>
                  道具编码 (ID) <em>*</em>
                  <button
                    v-if="!creating && currentItem?.sourceFile"
                    type="button"
                    class="rm-unlock-btn"
                    @click="unlockCodeEdit = !unlockCodeEdit"
                  >
                    {{ unlockCodeEdit ? '锁定ID' : '解锁修改' }}
                  </button>
                </span>
                <el-input
                  v-model="draft.itemCode"
                  size="small"
                  maxlength="100"
                  :disabled="!creating && !!currentItem?.sourceFile && !unlockCodeEdit"
                  placeholder="如 traveler_sword"
                />
              </label>

              <label class="rm-field">
                <span>道具大类</span>
                <el-select v-model="draft.category" size="small" style="width: 100%">
                  <el-option
                    v-for="opt in ITEM_CATEGORY_OPTIONS"
                    :key="opt.value"
                    :label="opt.label"
                    :value="opt.value"
                  />
                </el-select>
              </label>

              <label class="rm-field">
                <span>子槽位 / 细类</span>
                <el-input v-model="draft.subCategory" size="small" maxlength="60" placeholder="如 武器 / 防具 / 回忆 / 印章" />
              </label>

              <label class="rm-field">
                <span>参考价格 / 金币</span>
                <el-input
                  v-model="draft.priceGoldInput"
                  size="small"
                  type="number"
                  placeholder="留空或填数字"
                />
              </label>

              <label class="rm-field">
                <span>曾用名 / 校验别称</span>
                <el-input
                  v-model="draft.aliases"
                  size="small"
                  maxlength="255"
                  placeholder="逗号分隔，剧本误用时自动告警"
                />
              </label>
            </div>
          </fieldset>

          <!-- 第二区：双层道具说明 + 策划 <Note> 备注（RPG Maker 核心说明区） -->
          <fieldset class="rm-box">
            <legend>道具说明与世界观物语</legend>

            <label class="rm-field">
              <span>
                功能 / 外观说明 (Description)
                <small>客观描述道具外观、用途或效果（对应 RPG Maker 顶部说明栏 / JSON <code>description</code>）</small>
              </span>
              <el-input
                v-model="draft.description"
                type="textarea"
                :rows="2"
                maxlength="5000"
                placeholder="例如：在晨露草叶间拾到的半透明小石子，在暗处会透出极淡的微光。"
              />
            </label>

            <label class="rm-field" style="margin-top: 10px">
              <span>
                风味寄语 / 剧情物语 (Flavor Text)
                <small>角色视角吐槽、回忆或文学化寄语（对应游戏背包与图鉴中的 <code>flavor_text</code>）</small>
              </span>
              <el-input
                v-model="draft.flavorText"
                type="textarea"
                :rows="2"
                maxlength="5000"
                placeholder="例如：剑柄上的皮绳已经磨旧，握起来却很顺手。"
              />
            </label>

            <label
              v-if="currentItem?.shopSourceFile || draft.shopFlavorText"
              class="rm-field"
              style="margin-top: 10px"
            >
              <span>
                补给铺货架专属寄语 (Shop Shelf Flavor)
                <small>对应 <code>travel_shop.json</code> 货架陈列台词，保存时同步无损写回商店表</small>
              </span>
              <el-input
                v-model="draft.shopFlavorText"
                type="textarea"
                :rows="2"
                maxlength="2000"
                placeholder="货架陈列时的专属风味说明…"
              />
            </label>

            <label class="rm-field" style="margin-top: 10px">
              <span>
                策划备注 (&lt;Note&gt; 标签栏)
                <small>仿 RPG Maker 备注框，仅保存在编辑器数据库，绝不写入游戏运行 JSON</small>
              </span>
              <el-input
                v-model="draft.noteTags"
                type="textarea"
                :rows="2"
                maxlength="5000"
                placeholder="如 <获取途径:试炼之塔第5层> <伏笔:结局B信物>"
              />
            </label>
          </fieldset>

          <!-- 第三区：游戏数值只读参考卡片 -->
          <fieldset v-if="!creating && statChips.length" class="rm-box rm-readonly-box">
            <legend>程序数值只读参考（写回时 100% 原样保留，防误改）</legend>
            <div class="rm-chip-wrap">
              <span v-for="(chip, i) in statChips" :key="i" class="rm-stat-chip">{{ chip }}</span>
            </div>
          </fieldset>

          <!-- 第四区：跨章节出场追踪与一键定位 -->
          <fieldset v-if="!creating && currentItem" class="rm-box">
            <legend>
              剧本出场与引用追踪（全项目命中 {{ references.length }} 处）
            </legend>
            <div v-if="loadingRefs" class="rm-ref-empty">正在扫描全项目章节台词与分支条件…</div>
            <div v-else-if="!references.length" class="rm-ref-empty">
              当前项目的剧情台词与分支条件中暂未提及「{{ currentItem.name }}」或 <code>{{ currentItem.itemCode }}</code>。
            </div>
            <div v-else class="rm-ref-list">
              <div v-for="(refItem, rIdx) in references" :key="rIdx" class="rm-ref-row">
                <div class="rm-ref-meta">
                  <el-tag size="small" effect="plain">{{ refItem.chapterCode }} · {{ refItem.chapterTitle }}</el-tag>
                  <b>[{{ refItem.nodeKey }}] {{ refItem.speaker }}</b>
                  <span class="rm-ref-loc">{{ refItem.matchLocation }}命中「{{ refItem.matchTerm }}」</span>
                </div>
                <div class="rm-ref-snippet">{{ refItem.snippet }}</div>
                <el-button
                  size="small"
                  type="primary"
                  link
                  @click="$emit('locate-node', { chapterId: refItem.chapterId, nodeId: refItem.nodeId })"
                >
                  跳转到该节点 →
                </el-button>
              </div>
            </div>
          </fieldset>
        </form>
      </section>
    </div>

    <!-- 拾遗物高清插画预览弹窗 -->
    <el-dialog
      v-model="showIllustration"
      append-to-body
      destroy-on-close
      width="min(680px, 92vw)"
      :title="(currentItem?.name || '') + ' · 详情插画预览'"
    >
      <img
        v-if="currentItem"
        :src="itemMediaUrl(currentItem, 'illustration')"
        :alt="currentItem.name"
        style="width: 100%; max-height: 70vh; object-fit: contain; display: block; margin: 0 auto"
      />
    </el-dialog>

    <!-- 导入外部道具目录或 JSON/CSV 弹窗（内置跨平台目录浏览） -->
    <el-dialog
      v-model="importBoxVisible"
      append-to-body
      title="导入游戏道具数据目录或 JSON / CSV 表"
      width="560px"
    >
      <p style="margin: 0 0 10px; font-size: 12.5px; color: #475569; line-height: 1.6">
        可选择游戏项目的 <code>data</code> 文件夹（自动扫描 <code>items.json</code>、<code>collectibles.json</code>、<code>travel_shop.json</code>、<code>fake_shop.json</code> 与小游戏印章表并关联图标），也可选择任意单个 <code>.json / .csv</code> 道具表。修改定名与说明后将无损写回原文件并自动留存 <code>.bak</code> 备份。
      </p>
      <div style="display: flex; gap: 6px; margin-bottom: 10px">
        <el-input
          v-model="importPathInput"
          size="small"
          placeholder="输入或浏览选择本机文件夹 / .json / .csv 路径"
        />
        <el-button size="small" plain @click="toggleFsBrowser">
          {{ fsOpen ? '收起浏览' : '浏览本机…' }}
        </el-button>
      </div>

      <div v-if="fsOpen" class="rm-fs-box">
        <div style="display: flex; gap: 5px; flex-wrap: wrap; margin-bottom: 6px">
          <el-button size="small" plain :disabled="!fsState.parentPath || fsState.loading" @click="browseDir(fsState.parentPath)">
            上一级
          </el-button>
          <el-button
            v-for="r in fsState.roots"
            :key="r"
            size="small"
            plain
            :type="fsState.currentPath.startsWith(r) ? 'primary' : ''"
            @click="browseDir(r)"
          >
            {{ r }}
          </el-button>
          <el-button
            v-if="fsState.currentPath"
            size="small"
            type="success"
            plain
            style="margin-left: auto"
            @click="importPathInput = fsState.currentPath"
          >
            选用当前目录
          </el-button>
        </div>
        <div class="rm-fs-entries">
          <div v-if="fsState.loading" style="padding: 20px; text-align: center; color: #94a3b8">正在读取…</div>
          <div
            v-else
            v-for="entry in fsState.entries"
            :key="entry.path"
            class="rm-fs-entry"
            :class="{ selected: importPathInput === entry.path }"
            @click="importPathInput = entry.path"
            @dblclick="entry.isDirectory ? browseDir(entry.path) : (importPathInput = entry.path)"
          >
            <span>{{ entry.isDirectory ? '📁' : '📄' }} {{ entry.name }}</span>
            <el-button
              v-if="entry.isDirectory"
              size="small"
              link
              type="primary"
              @click.stop="browseDir(entry.path)"
            >
              进入
            </el-button>
          </div>
        </div>
      </div>

      <template #footer>
        <el-button size="small" @click="importBoxVisible = false">取消</el-button>
        <el-button size="small" type="primary" :loading="importing" @click="submitImportPath">
          开始导入道具
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch } from 'vue'
import { Plus, Search, Delete } from '@element-plus/icons-vue'
import {
  ElButton, ElDialog, ElEmpty, ElInput, ElOption, ElSelect, ElSwitch, ElTag, ElMessage, ElMessageBox
} from '../ui.js'
import { assetApi, externalApi } from '../api/dialogueApi.js'
import {
  ITEM_CATEGORY_TABS,
  ITEM_CATEGORY_OPTIONS,
  categoryMeta,
  formatRpgMakerIndex,
  filterItems,
  countByCategoryTab,
  itemMediaUrl,
  sourceFileName,
  splitStatChips
} from '../domain/itemDatabase.js'

const props = defineProps({
  projectId: Number,
  projectName: String,
  items: { type: Array, default: () => [] },
  detectedDataDir: { type: String, default: '' }
})

const emit = defineEmits(['updated', 'locate-node'])

const activeCategoryTab = ref('all')
const searchQuery = ref('')
const sourceFilter = ref('')
const selectedId = ref(null)
const creating = ref(false)
const unlockCodeEdit = ref(false)
const autoReplaceOnSave = ref(true)

const saving = ref(false)
const writingBack = ref(false)
const importing = ref(false)
const showIllustration = ref(false)

const references = ref([])
const loadingRefs = ref(false)

const importBoxVisible = ref(false)
const importPathInput = ref('')
const fsOpen = ref(false)
const fsState = reactive({
  loading: false,
  roots: [],
  currentPath: '',
  parentPath: null,
  entries: []
})

const draft = reactive({
  id: null,
  itemCode: '',
  name: '',
  aliases: '',
  category: 'consumable',
  subCategory: '',
  priceGoldInput: '',
  description: '',
  flavorText: '',
  shopFlavorText: '',
  noteTags: '',
  autoWritebackBool: true,
  appendToSource: false,
  iconUpload: null
})

const globalIndexMap = computed(() => {
  const m = new Map()
  props.items.forEach((it, i) => m.set(it.id, i))
  return m
})

const tabCounts = computed(() => countByCategoryTab(props.items))

const sourceFileOptions = computed(() => {
  const set = new Set()
  for (const it of props.items) {
    const fn = sourceFileName(it.sourceFile)
    if (fn) set.add(fn)
  }
  return Array.from(set)
})

const filteredList = computed(() =>
  filterItems(props.items, {
    tab: activeCategoryTab.value,
    query: searchQuery.value,
    source: sourceFilter.value
  })
)

const currentItem = computed(() =>
  props.items.find((it) => it.id === selectedId.value) || null
)

const statChips = computed(() => splitStatChips(currentItem.value?.statsSummary || ''))

const previewIconSrc = computed(() => {
  if (draft.iconUpload && draft.iconUpload !== '__CLEAR__') return draft.iconUpload
  if (draft.iconUpload === '__CLEAR__') {
    if (currentItem.value?.hasFileIcon) {
      return `/api/items/${currentItem.value.id}/media/icon?projectId=${props.projectId}&v=file`
    }
    return ''
  }
  return currentItem.value ? itemMediaUrl(currentItem.value, 'icon') : ''
})

const renamedFrom = computed(() => {
  if (creating.value || !currentItem.value) return ''
  const oldNm = (currentItem.value.name || '').trim()
  const newNm = (draft.name || '').trim()
  return oldNm && newNm && oldNm !== newNm ? oldNm : ''
})

function fillDraftFromItem(it) {
  unlockCodeEdit.value = false
  if (!it) return
  Object.assign(draft, {
    id: it.id,
    itemCode: it.itemCode || '',
    name: it.name || '',
    aliases: it.aliases || '',
    category: it.category || 'consumable',
    subCategory: it.subCategory || '',
    priceGoldInput: it.priceGold === null || it.priceGold === undefined ? '' : String(it.priceGold),
    description: it.description || '',
    flavorText: it.flavorText || '',
    shopFlavorText: it.shopFlavorText || '',
    noteTags: it.noteTags || '',
    autoWritebackBool: it.autoWriteback !== 0,
    appendToSource: false,
    iconUpload: null
  })
}

async function loadReferencesFor(it) {
  if (!it?.id || !props.projectId) {
    references.value = []
    return
  }
  const targetId = it.id
  loadingRefs.value = true
  try {
    const res = await assetApi.findItemReferences(targetId, props.projectId)
    if (selectedId.value === targetId) references.value = res || []
  } catch {
    if (selectedId.value === targetId) references.value = []
  } finally {
    if (selectedId.value === targetId) loadingRefs.value = false
  }
}

watch(
  () => props.items,
  (list) => {
    if (creating.value) return
    if (!list.length) {
      selectedId.value = null
      references.value = []
      return
    }
    const stillExists = list.find((it) => it.id === selectedId.value)
    if (stillExists) {
      fillDraftFromItem(stillExists)
    } else {
      selectedId.value = list[0].id
      fillDraftFromItem(list[0])
      loadReferencesFor(list[0])
    }
  },
  { immediate: true }
)

function selectItem(it) {
  creating.value = false
  selectedId.value = it.id
  fillDraftFromItem(it)
  loadReferencesFor(it)
}

function stepSelect(delta) {
  if (!filteredList.value.length) return
  const curIdx = filteredList.value.findIndex((it) => it.id === selectedId.value)
  const nextIdx = Math.min(filteredList.value.length - 1, Math.max(0, (curIdx < 0 ? 0 : curIdx) + delta))
  selectItem(filteredList.value[nextIdx])
}

function startCreate() {
  creating.value = true
  unlockCodeEdit.value = true
  references.value = []
  const defaultCat = activeCategoryTab.value === 'equipment' ? 'equipment'
    : activeCategoryTab.value === 'key_collectible' ? 'key_item'
    : activeCategoryTab.value === 'stamp' ? 'stamp'
    : 'consumable'
  Object.assign(draft, {
    id: null,
    itemCode: `item_${String(props.items.length + 1).padStart(3, '0')}`,
    name: '',
    aliases: '',
    category: defaultCat,
    subCategory: defaultCat === 'equipment' ? '武器' : defaultCat === 'key_item' ? '剧情关键道具' : '可使用道具',
    priceGoldInput: '',
    description: '',
    flavorText: '',
    shopFlavorText: '',
    noteTags: '',
    autoWritebackBool: true,
    appendToSource: !!props.detectedDataDir && (defaultCat !== 'stamp'),
    iconUpload: null
  })
}

function resetFilters() {
  activeCategoryTab.value = 'all'
  searchQuery.value = ''
  sourceFilter.value = ''
}

function onPickIconFile(e) {
  const file = e.target.files?.[0]
  e.target.value = ''
  if (!file) return
  if (!['image/png', 'image/jpeg'].includes(file.type)) {
    ElMessage.warning('仅支持上传 PNG 或 JPEG 图标')
    return
  }
  if (file.size > 3 * 1024 * 1024) {
    ElMessage.warning('图标文件请控制在 3MB 以内')
    return
  }
  const reader = new FileReader()
  reader.onload = () => {
    draft.iconUpload = String(reader.result || '')
  }
  reader.readAsDataURL(file)
}

function clearCustomIcon() {
  draft.iconUpload = '__CLEAR__'
}

async function saveCurrent() {
  if (!draft.name.trim()) return ElMessage.warning('请填写道具定名')
  if (!draft.itemCode.trim()) return ElMessage.warning('请填写道具编码 (ID)')
  saving.value = true
  const oldName = renamedFrom.value
  try {
    // 若发生改名，自动将旧名追加进曾用名别称以便一致性检查追踪（若尚未包含）
    let aliases = draft.aliases.trim()
    if (oldName && !autoReplaceOnSave.value) {
      const existingAliases = aliases ? aliases.split(/[,，]/).map((s) => s.trim()).filter(Boolean) : []
      if (!existingAliases.includes(oldName)) {
        existingAliases.push(oldName)
        aliases = existingAliases.join(',')
      }
    }

    const payload = {
      projectId: props.projectId,
      itemCode: draft.itemCode.trim(),
      name: draft.name.trim(),
      aliases,
      category: draft.category,
      subCategory: draft.subCategory.trim(),
      priceGold: draft.priceGoldInput === '' ? null : Number(draft.priceGoldInput),
      description: draft.description,
      flavorText: draft.flavorText,
      shopFlavorText: draft.shopFlavorText,
      noteTags: draft.noteTags,
      autoWriteback: draft.autoWritebackBool ? 1 : 0,
      appendToSource: creating.value ? draft.appendToSource : false,
      iconUpload: draft.iconUpload
    }

    let saved
    if (creating.value) {
      saved = await assetApi.createItem(payload)
      creating.value = false
      selectedId.value = saved.id
      ElMessage.success(saved.lastSyncStatus === 'SYNCED' ? '新道具已创建并写入外部道具表' : '新道具已创建')
    } else {
      saved = await assetApi.updateItem(currentItem.value.id, payload)
      if (oldName && autoReplaceOnSave.value) {
        const rep = await assetApi.replaceItemName(props.projectId, oldName, saved.name)
        const hitTotal = (rep.updatedNodes || 0) + (rep.updatedEdges || 0)
        if (hitTotal > 0) {
          ElMessage.success(`道具已保存，并已同步替换剧本中 ${hitTotal} 处「${oldName}」`)
        } else {
          ElMessage.success(saved.lastSyncMessage || '道具已保存')
        }
      } else if (saved.lastSyncStatus === 'ERROR') {
        ElMessage.warning(saved.lastSyncMessage || '工作台已保存，但写回原文件失败')
      } else {
        ElMessage.success(saved.lastSyncMessage || '道具修改已保存')
      }
    }
    emit('updated')
    await loadReferencesFor(saved)
  } catch (err) {
    ElMessage.error(err.message || '保存道具失败')
  } finally {
    saving.value = false
  }
}

async function forceWriteBack() {
  if (!currentItem.value) return
  writingBack.value = true
  try {
    const res = await assetApi.writeBackItem(currentItem.value.id)
    ElMessage.success(res.lastSyncMessage || '已写回外部文件')
    emit('updated')
  } catch (err) {
    ElMessage.error(err.message || '写回失败')
  } finally {
    writingBack.value = false
  }
}

async function confirmRemove() {
  if (!currentItem.value) return
  const target = currentItem.value
  const ok = await ElMessageBox.confirm(
    `确定从工作台移除道具「${target.name} (${target.itemCode})」吗？（不会删除磁盘上的原始游戏 JSON 文件）`,
    '删除道具条目',
    { confirmButtonText: '确认移除', cancelButtonText: '取消', type: 'warning' }
  ).then(() => true, () => false)
  if (!ok) return
  await assetApi.deleteItem(target.id)
  ElMessage.success('已从工作台道具库移除')
  emit('updated')
}

async function syncBoundDirectory() {
  if (!props.projectId) return
  importing.value = true
  try {
    const res = await assetApi.importItems(props.projectId, props.detectedDataDir || '')
    ElMessage.success(`已同步 ${res.totalParsed} 件游戏道具（新增 ${res.created} / 更新 ${res.updated}）`)
    emit('updated')
  } catch (err) {
    ElMessage.error(err.message || '同步游戏目录道具失败')
  } finally {
    importing.value = false
  }
}

function openImportBox() {
  importPathInput.value = props.detectedDataDir || ''
  fsOpen.value = false
  importBoxVisible.value = true
}

async function toggleFsBrowser() {
  fsOpen.value = !fsOpen.value
  if (fsOpen.value && !fsState.currentPath) {
    await browseDir(importPathInput.value || '')
  }
}

async function browseDir(path = '') {
  fsState.loading = true
  try {
    const res = await externalApi.listFs(path)
    fsState.roots = res.roots || []
    fsState.currentPath = res.currentPath || ''
    fsState.parentPath = res.parentPath ?? null
    fsState.entries = res.entries || []
  } catch (err) {
    ElMessage.error(err.message || '读取目录失败')
  } finally {
    fsState.loading = false
  }
}

async function submitImportPath() {
  if (!importPathInput.value.trim()) return ElMessage.warning('请输入或选择目录 / 文件路径')
  importing.value = true
  try {
    const res = await assetApi.importItems(props.projectId, importPathInput.value.trim())
    importBoxVisible.value = false
    ElMessage.success(`成功导入 ${res.totalParsed} 件道具（扫描：${(res.scannedFiles || []).join(', ')}）`)
    emit('updated')
  } catch (err) {
    ElMessage.error(err.message || '导入道具失败')
  } finally {
    importing.value = false
  }
}

function syncStatusLabel(it) {
  if (!it) return '本地'
  if (it.lastSyncStatus === 'SYNCED') return '已无损写回'
  if (it.lastSyncStatus === 'IMPORTED') return '已绑定外部表'
  if (it.lastSyncStatus === 'ERROR') return '写回异常'
  return '工作台本地'
}

function syncTagType(it) {
  if (!it) return 'info'
  if (it.lastSyncStatus === 'SYNCED') return 'success'
  if (it.lastSyncStatus === 'ERROR') return 'danger'
  if (it.lastSyncStatus === 'IMPORTED') return 'primary'
  return 'info'
}

function shortPath(p) {
  const s = String(p || '')
  return s.length > 38 ? '…' + s.slice(-36) : s
}
</script>

<style scoped>
.rm-item-db {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-height: 560px;
}

.rm-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding: 8px 12px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
}

.rm-toolbar-left {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 13.5px;
  color: #1e293b;
}

.rm-count-pill {
  background: #e0f2fe;
  color: #0369a1;
  font-size: 12px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
}

.rm-dir-hint {
  font-size: 12px;
  color: #64748b;
}
.rm-dir-hint code {
  background: #f1f5f9;
  padding: 1px 5px;
  border-radius: 4px;
  color: #334155;
}

.rm-toolbar-actions {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.rm-cat-tabs {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.rm-cat-tab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border: 1px solid #cbd5e1;
  background: #ffffff;
  color: #334155;
  border-radius: 7px;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.15s;
}
.rm-cat-tab:hover {
  border-color: #3b82f6;
  color: #1d4ed8;
}
.rm-cat-tab.active {
  background: #1e3a8a;
  border-color: #1e3a8a;
  color: #ffffff;
}
.rm-cat-tab small {
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 999px;
  background: rgba(148, 163, 184, 0.22);
}
.rm-cat-tab.active small {
  background: rgba(255, 255, 255, 0.22);
  color: #ffffff;
}

.rm-split {
  display: grid;
  grid-template-columns: 270px 1fr;
  gap: 12px;
  min-height: 490px;
}

.rm-master {
  border: 1px solid #cbd5e1;
  border-radius: 8px;
  background: #f8fafc;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.rm-filter-bar {
  padding: 8px;
  border-bottom: 1px solid #e2e8f0;
  background: #ffffff;
}

.rm-list {
  flex: 1;
  max-height: 510px;
  overflow-y: auto;
  padding: 4px;
  outline: none;
}

.rm-list-row {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 8px;
  border: 1px solid transparent;
  background: transparent;
  border-radius: 6px;
  text-align: left;
  cursor: pointer;
  transition: background 0.12s;
}
.rm-list-row:hover {
  background: #eef2ff;
}
.rm-list-row.active {
  background: #dbeafe;
  border-color: #93c5fd;
}

.rm-idx {
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  font-size: 11.5px;
  color: #64748b;
  flex-shrink: 0;
}

.rm-icon-cell {
  width: 30px;
  height: 30px;
  border-radius: 6px;
  background: #ffffff;
  border: 1px solid #cbd5e1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  overflow: hidden;
}
.rm-icon-cell img {
  width: 26px;
  height: 26px;
  object-fit: contain;
  image-rendering: auto;
}
.rm-icon-cell i {
  font-style: normal;
  font-size: 11px;
  font-weight: 700;
  color: var(--cat-color, #3b82f6);
}

.rm-row-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.rm-row-main b {
  font-size: 13px;
  color: #0f172a;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.rm-row-main small {
  font-size: 11px;
  color: #64748b;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.rm-sync-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex-shrink: 0;
  background: #94a3b8;
}
.rm-sync-dot.synced {
  background: #10b981;
}
.rm-sync-dot.imported {
  background: #3b82f6;
}
.rm-sync-dot.error {
  background: #ef4444;
}

.rm-empty-list {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 24px 14px;
  text-align: center;
  font-size: 12.5px;
  color: #64748b;
}

.rm-detail {
  border: 1px solid #cbd5e1;
  border-radius: 8px;
  background: #ffffff;
  padding: 14px 16px;
  max-height: 580px;
  overflow-y: auto;
}

.rm-empty-detail {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
}

.rm-detail-header {
  display: flex;
  align-items: center;
  gap: 14px;
  padding-bottom: 12px;
  border-bottom: 1px solid #e2e8f0;
  flex-wrap: wrap;
}

.rm-icon-showcase {
  display: flex;
  align-items: center;
  gap: 8px;
}

.rm-big-icon {
  width: 54px;
  height: 54px;
  border-radius: 10px;
  border: 1px solid #cbd5e1;
  background: #f8fafc;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}
.rm-big-icon img {
  width: 46px;
  height: 46px;
  object-fit: contain;
}
.rm-big-icon span {
  font-size: 14px;
  font-weight: 700;
  color: var(--cat-color, #3b82f6);
}

.rm-icon-btns {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.rm-upload-btn,
.rm-link-btn {
  font-size: 11.5px;
  color: #2563eb;
  background: none;
  border: none;
  padding: 0;
  cursor: pointer;
  text-align: left;
}
.rm-upload-btn:hover,
.rm-link-btn:hover {
  text-decoration: underline;
}

.rm-title-meta {
  flex: 1;
  min-width: 200px;
}

.rm-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.rm-title-row h3 {
  margin: 0;
  font-size: 17px;
  color: #0f172a;
}

.rm-badge-no {
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  font-size: 12px;
  font-weight: 700;
  background: #1e293b;
  color: #f8fafc;
  padding: 2px 7px;
  border-radius: 5px;
}

.rm-source-line {
  margin-top: 4px;
  font-size: 12px;
  color: #64748b;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.rm-source-line code {
  background: #f1f5f9;
  padding: 1px 5px;
  border-radius: 4px;
  color: #334155;
}

.rm-auto-wb {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.rm-header-actions {
  display: flex;
  gap: 6px;
  align-items: center;
}

.rm-rename-banner {
  margin-top: 10px;
  padding: 8px 12px;
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 7px;
  font-size: 12.5px;
  color: #92400e;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.rm-inline-chk {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-weight: 600;
  cursor: pointer;
}

.rm-box {
  margin: 12px 0 0;
  padding: 10px 12px 12px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #fcfdff;
}
.rm-box legend {
  padding: 0 6px;
  font-size: 12.5px;
  font-weight: 700;
  color: #1e3a8a;
}

.rm-readonly-box {
  background: #f8fafc;
}

.rm-grid-4 {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 10px;
}

.rm-field {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12.5px;
  font-weight: 600;
  color: #334155;
}
.rm-field.span-2 {
  grid-column: span 2;
}
.rm-field em {
  color: #dc2626;
  font-style: normal;
}
.rm-field small {
  font-weight: 400;
  font-size: 11.5px;
  color: #64748b;
  margin-left: 6px;
}

.rm-unlock-btn {
  margin-left: 6px;
  border: none;
  background: none;
  color: #2563eb;
  font-size: 11.5px;
  cursor: pointer;
  padding: 0;
}

.rm-chip-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.rm-stat-chip {
  font-size: 12px;
  background: #ffffff;
  border: 1px solid #cbd5e1;
  color: #334155;
  padding: 3px 9px;
  border-radius: 6px;
}

.rm-ref-empty {
  font-size: 12px;
  color: #64748b;
  padding: 4px 0;
}

.rm-ref-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 170px;
  overflow-y: auto;
}

.rm-ref-row {
  padding: 7px 10px;
  border-radius: 6px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
}

.rm-ref-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.rm-ref-loc {
  color: #64748b;
}

.rm-ref-snippet {
  flex: 1;
  min-width: 180px;
  color: #334155;
}

.rm-fs-box {
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 8px;
  background: #f8fafc;
}

.rm-fs-entries {
  max-height: 220px;
  overflow-y: auto;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 5px;
  padding: 4px;
}

.rm-fs-entry {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 5px 8px;
  border-radius: 4px;
  font-size: 12.5px;
  cursor: pointer;
}
.rm-fs-entry:hover {
  background: #f1f5f9;
}
.rm-fs-entry.selected {
  background: #dbeafe;
  color: #1d4ed8;
}

@media (max-width: 860px) {
  .rm-split {
    grid-template-columns: 1fr;
  }
  .rm-grid-4 {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
