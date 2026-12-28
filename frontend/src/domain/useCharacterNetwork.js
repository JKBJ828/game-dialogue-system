import { ref, shallowRef, onMounted, onBeforeUnmount, computed } from 'vue'
import { networkApi, assetApi } from '../api/dialogueApi.js'

export function useCharacterNetwork(project, onLoaded) {
  const people = ref([])
  const graph = shallowRef({ nodes: [], edges: [] })
  const loading = ref(true), saving = ref(false), failed = ref(''), conflict = ref(false)
  const history = shallowRef([]), future = shallowRef([])
  const status = computed(() => loading.value ? '加载中' : failed.value ? '未保存' : saving.value ? '保存中…' : '已保存')
  let revision = 0, dirty = false

  async function load() {
    if (saving.value) return
    loading.value = true
    try {
      const [list, data] = await Promise.all([assetApi.listCharacters(project), networkApi.load(project)])
      people.value = list
      const ids = new Set(list.map(c => c.id))
      graph.value = { nodes: data.nodes.filter(n => ids.has(n.id)), edges: data.edges.filter(e => ids.has(e.from) && ids.has(e.to)) }
      revision = data.revision
      history.value = []
      future.value = []
      dirty = false
      failed.value = ''
      conflict.value = false
      loading.value = false
      onLoaded()
    } catch (err) {
      failed.value = err.message || '无法加载关系网'
    }
  }

  // 同时只发送一个版本，连续拖动时下一次直接提交最新快照。
  async function save() {
    if (saving.value || conflict.value || loading.value) return
    saving.value = true
    failed.value = ''
    try {
      while (dirty) {
        dirty = false
        revision = await networkApi.save(project, { ...graph.value, revision })
      }
    } catch (err) {
      dirty = true
      conflict.value = err.code === 409
      failed.value = err.message || '保存失败'
    } finally { saving.value = false }
  }

  function replace(next) {
    graph.value = next
    dirty = true
    if (!failed.value) save()
  }
  function commit(next) {
    if (loading.value || conflict.value) return
    history.value = [...history.value.slice(-39), graph.value]
    future.value = []
    replace(next)
  }
  function step(back) {
    const [src, dest] = back ? [history, future] : [future, history]
    if (!src.value.length || loading.value || conflict.value) return
    dest.value = [...dest.value, graph.value]
    const next = src.value.at(-1)
    src.value = src.value.slice(0, -1)
    replace(next)
  }
  function warn(e) {
    if (dirty || saving.value) { e.preventDefault(); e.returnValue = '' }
  }
  onMounted(() => { load(); window.addEventListener('beforeunload', warn) })
  onBeforeUnmount(() => window.removeEventListener('beforeunload', warn))
  return { people, graph, loading, saving, failed, conflict, status, load, save, commit, step, history, future }
}
