<template>
  <div class="art-box" :class="{ dragging }" @dragover.prevent="dragging = true" @dragleave="dragging = false"
       @drop.prevent="drop">
    <button type="button" class="preview" :class="kind" :aria-label="'选择' + label" :disabled="disabled" @click="input.click()">
      <img v-if="src" :src="src" :alt="label + '预览'" />
      <slot v-else><el-icon :size="29"><Picture /></el-icon></slot>
    </button>
    <div class="info">
      <b>{{ label }}</b>
      <small>PNG / JPG · ≤ {{ limit }} MB</small>
      <div>
        <el-button link type="primary" :disabled="disabled" @click="input.click()">{{ src ? '更换' : '上传' }}{{ label }}</el-button>
        <el-button v-if="src" link :aria-label="'移除' + label" :disabled="disabled" @click="emit('change', '')">移除</el-button>
      </div>
    </div>
    <input ref="input" type="file" :name="kind" accept="image/png,image/jpeg,.jpg,.jpeg,.png" hidden
      :disabled="disabled" @change="choose" />
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { Picture } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElMessage } from '../ui.js'
import { previewImage } from '../domain/characterImages.js'

const props = defineProps({ kind: String, label: String, limit: Number, src: String, disabled: Boolean })
const emit = defineEmits(['change', 'reading'])
const input = ref()
const dragging = ref(false)
function choose(e) {
  const file = e.target.files[0]
  e.target.value = ''
  read(file)
}
function drop(e) {
  dragging.value = false
  if (e.dataTransfer.files.length !== 1) return ElMessage.warning('每次请选择一张图片')
  read(e.dataTransfer.files[0])
}
async function read(file) {
  if (!file || props.disabled) return
  emit('reading', true)
  try {
    emit('change', await previewImage(file, props.limit))
  } catch (e) { ElMessage.error(e.message) }
  finally { emit('reading', false) }
}
</script>

<style scoped>
.art-box { display:flex; gap:14px; align-items:center; padding:12px; border:1px dashed #bfcee1; border-radius:10px; background:#f7faff; }
.art-box.dragging { border-color:#3273e6; background:#e9f1ff; }
.preview { display:grid; place-items:center; position:relative; flex:none; overflow:hidden; cursor:pointer; color:#7d97ba;
  width:82px; height:82px; border-radius:9px; border:1px solid #dde6ef;
  background:repeating-conic-gradient(#eaf0f6 0 25%, white 0 50%) 0 0 / 16px 16px; }
.preview img { width:100%;height:100%;position:absolute;object-fit:contain; }
.preview.avatar img { object-fit:cover; }
.info { display:grid; gap:4px; }
small { color:#65758d; font-size:12px; }
.el-button+.el-button { margin-left:9px; }
</style>