<template>
  <div class="book">
    <div class="tools">
      <strong>{{ projectName }} <small>{{ people.length }} 位角色</small></strong>
      <el-input v-model="query" clearable placeholder="搜索角色、编码或关键词" :prefix-icon="Search" />
      <el-select v-model="role" placeholder="全部定位" aria-label="筛选角色定位">
        <el-option label="全部定位" value="" />
        <el-option v-for="r in roles" :key="r" :label="r" :value="r" />
      </el-select>
      <el-button type="primary" :icon="Plus" :disabled="sorting" @click="edit()">新增角色</el-button>
    </div>
    <div v-if="filtered.length > 1" class="sort-hint" role="status">
      <el-icon><Rank /></el-icon>
      {{ sorting ? '正在保存顺序…' : filtered.length === people.length ? '拖动头像调整顺序' : '拖动头像调整顺序，未显示的角色位置不变' }}
    </div>
    <div v-if="filtered.length" ref="shelf" class="shelf"
         @dragover.prevent="onDragOver" @drop.prevent="onDrop" @dragleave="onDragLeave" :style="{ '--columns': Math.min(5, Math.max(4, filtered.length)) }">
      <button v-for="(c, index) in filtered" :key="c.id" class="card" :aria-pressed="c.id === active.id"
              :class="{ dragging: dragId === c.id, before: overId === c.id && dragIndex > index,
                        after: overId === c.id && dragIndex < index }"
              :draggable="canSort" :data-id="c.id" :aria-label="c.name"
              :title="canSort ? '拖动排序，或用 Alt + 左右方向键移动' : c.name"
              @dragstart="startDrag($event, c.id)" @dragend="clearDrag"
              @keydown.alt.left.prevent="moveCard(c.id, filtered[index-1]?.id)"
              @keydown.alt.right.prevent="moveCard(c.id, filtered[index+1]?.id)"
              @click="selected = c.id">
        <img v-if="imageSrc(c, 'avatar')" :src="imageSrc(c, 'avatar')" loading="lazy" draggable="false" class="custom-avatar" alt="" />
        <i v-else class="portrait" :style="face(portraitOf(c))"></i>
        <span class="badge">{{ c.roleType || 'NPC' }}</span>
        <span class="identity"><b>{{ c.name }}</b><small>{{ c.charCode }}</small></span>
        <span v-if="c.id === active.id" class="check"><el-icon><Check /></el-icon></span>
      </button>
    </div>
    <div v-else class="no-result">
      {{ people.length ? '没有匹配的角色' : '当前项目还没有角色卡' }}
      <el-button v-if="people.length" link type="primary" @click="resetFilter">清空筛选</el-button>
      <el-button v-else link type="primary" @click="edit()">创建第一张角色卡</el-button>
    </div>
    <article v-if="active" class="profile">
      <header>
        <i class="dot" :style="{ backgroundColor: active.avatarColor }"></i>
        <h3>{{ active.name }}</h3>
        <span class="count">本章 {{ dialogue.length }} 条台词</span>
        <el-button :icon="EditPen" :disabled="sorting" @click="edit(active)">编辑角色卡</el-button>
        <el-button :icon="Delete" :disabled="busy || sorting" aria-label="删除角色" title="删除角色" @click="remove(active)" />
      </header>
      <div v-if="imageSrc(active, 'sprite') || imageSrc(active, 'avatar')" class="gallery">
        <template v-for="item in artwork" :key="item.kind">
          <button v-if="imageSrc(active, item.kind)" type="button" @click="showArt(item)">
            <img :src="imageSrc(active, item.kind)" :alt="item.label" />
            <span>查看{{ item.label }}</span>
          </button>
        </template>
      </div>
      <section>
        <div><h4><el-icon><Reading /></el-icon>背景设定</h4>
          <p>{{ active.description || '尚未填写背景设定' }}</p>
        </div>
        <div><h4><el-icon><ChatDotRound /></el-icon>性格与口癖</h4>
          <p>{{ active.personality || '尚未填写性格与口癖' }}</p>
        </div>
        <div v-if="active.relationships"><h4>人物关系</h4><p>{{ active.relationships }}</p></div>
        <div v-if="keys.length"><h4>关键词</h4>
          <button v-for="k in keys" :key="k" class="keyword" @click="query = k">{{ k }}</button>
        </div>
      </section>
      <div class="quote" v-if="active.sampleDialogue || dialogue.length">
        <strong>{{ active.sampleDialogue ? '示例台词' : '本章台词 · ' + dialogue[0].nodeKey }}</strong>
        <p>{{ active.sampleDialogue || dialogue[0].content }}</p>
      </div>
      <details v-if="matches.length">
        <summary>本章有 {{ matches.length }} 个节点提及角色名或关键词</summary>
        <p v-for="n in matches" :key="n.id">{{ n.nodeKey }} · {{ n.speaker }}　{{ n.content }}</p>
      </details>
    </article>

    <el-dialog v-model="viewing" append-to-body destroy-on-close width="min(860px, 94vw)" top="4vh" :title="viewTitle">
      <img class="full-art" :src="viewSrc" :alt="viewTitle" />
    </el-dialog>
    <el-dialog v-model="editing" append-to-body destroy-on-close width="min(740px, 96vw)" top="3vh"
               :close-on-click-modal="false" :before-close="closeEditor" :title="draft.id ? '编辑角色卡' : '新增角色'">
      <form class="editor" @submit.prevent="save">
        <div class="form-scroll">
          <div class="pair">
            <CharacterArtwork v-for="item in artwork" :key="item.kind" v-bind="item" :src="source(item.kind)"
              :disabled="busy || reading" @reading="reading = $event" @change="draft[item.kind + 'Upload'] = $event">
              <i v-if="item.kind === 'avatar'" class="portrait" :style="face(draft.portrait)"></i>
              <el-icon v-else :size="29"><Picture /></el-icon>
            </CharacterArtwork>
          </div>
          <div class="preset-title">预设头像 <small>选择预设可替换自定义头像，图片随角色卡一起保存</small></div>
          <div class="portraits">
            <button v-for="(name,i) in faces" :key="i" type="button" :aria-label="name" :title="name"
              :disabled="busy || reading" :aria-pressed="!source('avatar') && draft.portrait === i" @click="choosePreset(i)">
              <i class="portrait" :style="face(i)"></i>
            </button>
          </div>
          <div class="fields">
            <label>角色名称 *<el-input v-model="draft.name" maxlength="80" placeholder="如 林夜" /></label>
            <label>角色编码 *<el-input v-model="draft.charCode" maxlength="50" placeholder="如 CHAR_01" /></label>
            <label>定位<el-select v-model="draft.roleType">
              <el-option v-for="r in roles" :key="r" :label="r" :value="r" />
            </el-select></label>
            <label>标识色<input v-model="draft.avatarColor" type="color" /></label>
          </div>
          <label>关键词<el-input v-model="draft.keywords" maxlength="255" placeholder="别称、称号或关键物品，用逗号分隔，可匹配本章台词" /></label>
          <label>背景设定<el-input v-model="draft.description" type="textarea" :rows="3" maxlength="15000" placeholder="身世、身份、经历与当前目标" /></label>
          <div class="pair">
            <label>性格与口癖<el-input v-model="draft.personality" type="textarea" :rows="2" maxlength="255" placeholder="说话习惯、用词和语气" /></label>
            <label>人物关系<el-input v-model="draft.relationships" type="textarea" :rows="2" maxlength="4000" placeholder="与其他角色的关联" /></label>
          </div>
          <label>示例台词<el-input v-model="draft.sampleDialogue" type="textarea" :rows="2" maxlength="4000" placeholder="留空时展示当前章节中该角色的首条非空台词" /></label>
        </div>
        <footer>
          <el-button :disabled="busy" @click="closeEditor(() => editing = false)">取消</el-button>
          <el-button :loading="busy || reading" type="primary" native-type="submit">保存角色卡</el-button>
        </footer>
      </form>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, nextTick, watch } from 'vue'
import CharacterArtwork from './CharacterArtwork.vue'
import { imageSrc, face, portraitOf } from '../domain/characterImages.js'
import { reorderVisible } from '../domain/characterOrder.js'
import { Rank, Picture, EditPen, Delete, Plus, Check, Search, Reading, ChatDotRound } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElInput, ElSelect, ElOption, ElDialog, ElMessage, ElMessageBox } from '../ui.js'
import { assetApi } from '../api/dialogueApi'

const props = defineProps({ people: Array, sorting: Boolean, projectId: Number, projectName: String, nodes: Array })
const emit = defineEmits(['updated', 'reorder'])
const query = ref(''), role = ref(''), selected = ref(null), shelf = ref(null)
const roles = ['主角', '同伴', 'NPC', '反派', '旁白']
const faces = ['星象学徒', '机关师', '守卫', '讲述者', '战士', '魔法师', '牧师', '魔王', '旅人']
const filtered = computed(() => props.people.filter(c =>
  (!role.value || c.roleType === role.value) &&
  [c.charCode, c.name, c.keywords, c.roleType, c.description, c.relationships, c.personality]
    .some(v => (v || '').toLowerCase().includes(query.value.trim().toLowerCase()))))
const active = computed(() => filtered.value.find(c => c.id === selected.value) || filtered.value[0])
const dragId = ref(null), overId = ref(null)
const dragIndex = computed(() => filtered.value.findIndex(c => c.id === dragId.value))
const canSort = computed(() => filtered.value.length > 1 && !busy.value && !props.sorting)
function startDrag(event, id) {
  if (!canSort.value) return event.preventDefault()
  dragId.value = id
  event.dataTransfer.effectAllowed = 'move'
  event.dataTransfer.setData('application/x-character-order', String(id))
}
function clearDrag() {
  dragId.value = overId.value = null
}
function onDragLeave(event) {
  if (!shelf.value?.contains(event.relatedTarget)) overId.value = null
}
function destination(event) {
  const card = event.target.closest('.card')
  if (card) return Number(card.dataset.id)
  // 允许在网格的行间和列间松手，取最近的可见卡片。
  let best = Infinity, target = null
  for (const el of shelf.value.querySelectorAll('.card')) {
    const r = el.getBoundingClientRect()
    const distance = Math.hypot(event.clientX - r.left - r.width/2, event.clientY - r.top - r.height/2)
    if (distance < best) { best = distance; target = Number(el.dataset.id) }
  }
  return target
}
function onDragOver(event) {
  if (!dragId.value) return
  event.dataTransfer.dropEffect = 'move'
  overId.value = destination(event)
}
function onDrop(event) {
  const from = dragId.value
  const to = destination(event)
  clearDrag()
  if (from && event.dataTransfer.getData('application/x-character-order') === String(from)) moveCard(from, to)
}
function moveCard(from, to) {
  if (!canSort.value || !to || from === to) return
  const ids = props.people.map(c => c.id)
  const ordered = reorderVisible(ids, filtered.value.map(c => c.id), from, to)
  if (ordered === ids) return
  selected.value = active.value.id
  emit('reorder', ordered)
}
watch([query, role, () => props.people], clearDrag)

const keys = computed(() => [...new Set((active.value?.keywords || '').split(/[,，、;；\n]/).map(s => s.trim()).filter(Boolean))])
const dialogue = computed(() => props.nodes.filter(n => n.speaker === active.value?.name && n.content?.trim()))
const matches = computed(() => {
  const terms = [active.value?.name, ...keys.value].filter(Boolean).map(t => t.toLowerCase())
  return props.nodes.filter(n => terms.some(t => n.content?.toLowerCase().includes(t)))
})
function resetFilter() { query.value = ''; role.value = '' }
watch(() => active.value?.id, async () => {
  await nextTick()
  shelf.value?.querySelector('[aria-pressed=true]')?.scrollIntoView({ block: 'nearest' })
})
const editing = ref(false), draft = ref({}), busy = ref(false)
const artwork = [
  { kind: 'avatar', label: '头像', limit: 3 },
  { kind: 'sprite', label: '立绘', limit: 8 }
]
const reading = ref(false), viewing = ref(false), viewTitle = ref(''), viewSrc = ref('')
function showArt(item) {
  viewTitle.value = active.value.name + ' · ' + item.label
  viewSrc.value = imageSrc(active.value, item.kind)
  viewing.value = true
}
function choosePreset(i) {
  draft.value.portrait = i
  if (source('avatar')) draft.value.avatarUpload = ''
}
let original, previous
function source(kind) {
  return draft.value[kind + 'Upload'] ?? imageSrc(previous, kind)
}
function edit(c = {}) {
  previous = c
  draft.value = { id: c.id, name: c.name || '', charCode: c.charCode || '', roleType: c.roleType || 'NPC',
    portrait: portraitOf(c), avatarColor: c.avatarColor || '#386aca', keywords: c.keywords || '',
    personality: c.personality || '', description: c.description || '', relationships: c.relationships || '',
    sampleDialogue: c.sampleDialogue || '' }
  original = JSON.stringify(draft.value)
  editing.value = true
}
async function confirm(text, action) {
  try {
    await ElMessageBox.confirm(text, action, { confirmButtonText: action, cancelButtonText: '取消', type: 'warning' })
    return true
  } catch { return false }
}
async function closeEditor(done) {
  if (!reading.value && !busy.value && (original === JSON.stringify(draft.value) || await confirm('未保存的修改将丢失。', '放弃修改'))) done()
}
async function save() {
  if (busy.value || reading.value) return
  const data = { ...draft.value, projectId: props.projectId }
  data.name = data.name.trim()
  data.charCode = data.charCode.trim()
  if (!data.name || !data.charCode) return ElMessage.warning('请填写名称和角色编码')
  busy.value = true
  try {
    if (data.id && data.name !== JSON.parse(original).name &&
        !await confirm('现有节点仍保留原说话人名称，改名后需要手动调整对应节点。', '确认改名')) return
    const saved = data.id ? await assetApi.updateCharacter(data.id, data) : await assetApi.createCharacter(data)
    resetFilter()
    selected.value = saved.id
    editing.value = false
    emit('updated')
    ElMessage.success('角色卡已保存')
  } catch (e) { ElMessage.error(e.message) } finally { busy.value = false }
}
async function remove(c) {
  if (!await confirm('删除「' + c.name + '」的角色卡？已有台词与说话人名称会保留。', '删除角色')) return
  busy.value = true
  try {
    await assetApi.deleteCharacter(c.id)
    emit('updated')
    ElMessage.success('角色卡已删除')
  } catch (e) { ElMessage.error(e.message) } finally { busy.value = false }
}
</script>
<style scoped>
.book,.editor { color:#213351; font:14px/1.55 'Microsoft YaHei',sans-serif; }
.tools,header,footer,.portraits,h4 { display:flex; align-items:center; gap:10px; }
.tools strong { margin-right:auto; font-size:15px; }
.tools small,.count { margin-left:6px; font-size:13px; font-weight:400; color:#65758d; }
.tools .el-input { width:238px; }
.tools .el-select { width:114px; }
button { cursor:pointer; font:inherit; }
.shelf { display:grid; grid-template-columns:repeat(var(--columns),minmax(0,1fr)); gap:16px; padding:5px;
  margin:12px 0; max-height: min(46vh,450px); overflow:auto; }
.sort-hint { display:flex; align-items:center; gap:5px; color:#64748b; font-size:12px; margin-top:10px; }
.sort-hint + .shelf { margin-top:4px; }
.card[draggable=true] { cursor:grab; user-select:none; }
.card[draggable=true]:active { cursor:grabbing; }
.card.dragging { opacity:.48; }
.card.before::before,.card.after::before { content:''; position:absolute; top:5%; bottom:5%; width:5px; z-index:3;
  background:#4792ff; border-radius:5px; box-shadow:0 0 0 2px #fff; }
.card.before::before { left:4px; }
.card.after::before { right:4px; }
.card,.portraits button { position:relative; aspect-ratio:1.14; overflow:hidden;
  background:#162238; border:0; border-radius:12px; isolation:isolate; color:#fff; text-align:left; }
.portrait { position:absolute; width:101.6%; aspect-ratio:1; left:-.8%; top:-.8%;
  background:url('../assets/portraits.png') no-repeat; background-size:300% 300%; transition:transform .2s; }
.custom-avatar { position:absolute;inset:0;width:100%;height:100%;object-fit:cover;object-position:center 35%;transition:transform .2s; }
.card:hover .custom-avatar, .card:hover .portrait { transform:scale(1.05); }
.card::after { content:''; position:absolute; inset:0; background:linear-gradient(0deg,#081225fa 0%,#09122c99 25%,transparent 59%); }
.badge,.identity,.check { position:absolute; z-index:1; }
.badge { left:10px; top:10px; padding:2px 10px; border-radius:6px; font-size:12px;
 background:#101931bf; backdrop-filter:blur(6px); border:1px solid #ffffff55; }
.identity { bottom:10px; left:15px; right:9px; text-shadow:0 1px 3px #0a112a; }
.identity b,.identity small { display:block; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.identity b { font-size:20px; letter-spacing:1px; }
.identity small { font:12px/1.6 Consolas,monospace; letter-spacing:.7px; color:#e1eafb; }
.check { top:10px;right:10px; width:22px;height:22px; background:#296ae9; border-radius:50%;display:grid;place-items:center; }
[aria-pressed=true] { outline:2px solid #326fed; outline-offset:2px; }
.profile { padding:15px 19px; border:1px solid #dbe3ee; border-radius:12px; overflow-wrap:anywhere; }
header { gap:8px; }
.dot { width:10px; height:10px; border-radius:50%; flex-shrink:0; }
h3 { font-size:19px; }
header .el-button { margin-left:auto; }
header .el-button+.el-button { margin:0; padding:8px; color:#8a5260; }
section { display:grid; grid-template-columns:1.25fr 1fr; gap:14px 25px; margin:12px 0; }
h4 { font-size:13px; gap:6px; color:#506684; margin-bottom:4px; }
h4 i { color:#306de3; font-size:16px; }
p { white-space:pre-wrap; line-height:1.65; }
.keyword { border:none; border-radius:5px; padding:2px 7px; margin:2px 5px 2px 0; color:#2454a2;background:#edf4ff;overflow-wrap:anywhere; }
.quote { padding:11px 16px; background:#f1f6ff; border-radius:7px; display:flex; align-items:baseline; gap:15px; }
.quote strong { font:600 13px 'Microsoft YaHei'; color:#335fbc; flex-shrink:0; }
summary { cursor:pointer;color:#315eaf;font-size:13px;margin-top:10px; }
details p { padding-top:7px; }
.no-result { padding:65px 0; text-align:center; }
.gallery { display:flex; flex-wrap:wrap; gap:12px; margin-top:13px; }
.gallery button { display:flex; gap:14px; align-items:center; padding:6px 18px 6px 6px; background:#f6f9ff; border:1px solid #d7e3f6; border-radius:9px; color:#295ca9; }
.gallery button:hover { border-color:#4682d9; }
.gallery img { width:66px; height:82px; object-fit:contain; }
.full-art { display:block; max-width:100%; max-height:74vh; margin:auto; object-fit:contain; }
.form-scroll { display:grid; gap:10px; max-height:calc(94vh - 145px); overflow:auto; padding:2px 6px 6px 2px; }
.preset-title { display:flex; align-items:baseline; gap:12px; }
.preset-title small { color:#61748a; }
.editor footer { padding:12px 0 0; background:white; border-top:1px solid #e4eaf1; z-index:3; }
.portraits { justify-content:space-between; gap:8px; padding:4px; }
.portraits button { width:10%;aspect-ratio:1; border-radius:9px; }
.fields,.pair { display:grid; gap:12px; grid-template-columns:1fr 1fr 105px 55px; }
.pair { grid-template-columns:1fr 1fr; }
label { display:grid; gap:4px; min-width:0; }
input[type=color] { width:100%; height:32px; background:#fff; border:1px solid #d9dfe8; padding:1px 4px; border-radius:5px; cursor:pointer; }
footer { justify-content:flex-end; }
footer .el-button { margin:0; }
@media(max-width:850px) {
  .tools { flex-wrap:wrap; }
  .tools strong { width:100%; }
  .shelf { grid-template-columns:repeat(3,minmax(0,1fr)); }
}
@media(max-width:600px) {
  .shelf,.fields { grid-template-columns:repeat(2,minmax(0,1fr)); gap:10px; }
  section,.pair { grid-template-columns:1fr; }
  .quote { display:block; }
  .tools .el-input { width:100%; }
  .portraits { flex-wrap:wrap; justify-content:flex-start; }
  .portraits button { width:16%; }
  .profile { padding:12px; }
  header { flex-wrap:wrap; }
  .count { display:none; }
}
</style>