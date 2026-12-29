import axios from 'axios'

const http = axios.create({
  baseURL: '/api',
  timeout: 15000
})

http.interceptors.response.use(
  (res) => {
    const payload = res.data
    if (payload && payload.code === 200) {
      return payload.data
    }
    return Promise.reject(Object.assign(new Error(payload?.message || '请求失败'), { code: payload?.code }))
  },
  (err) => Promise.reject(err)
)

export const projectApi = {
  list: () => http.get('/projects'),
  create: (data) => http.post('/projects', data),
  update: (id, data) => http.put(`/projects/${id}`, data),
  remove: (id, cascade = false) => http.delete(`/projects/${id}`, { params: { cascade } })
}

export const networkApi = {
  load: project => http.get('/projects/' + project + '/character-network'),
  save: (project, graph) => http.put('/projects/' + project + '/character-network', graph)
}

export const chapterApi = {
  list: (projectId) => http.get('/chapters', { params: { projectId } }),
  create: (data) => http.post('/chapters', data),
  update: (id, data) => http.put(`/chapters/${id}`, data),
  remove: (id) => http.delete(`/chapters/${id}`),
  getGraph: (id) => http.get(`/chapters/${id}/graph`),
  integrityCheck: (id) => http.get(`/chapters/${id}/integrity-check`),
  exportData: (id, format = 'json') => http.get(`/chapters/${id}/export`, { params: { format } }),
  auditText: (id, charLimit = 60) => http.get(`/chapters/${id}/audit`, { params: { charLimit } }),
  listVersions: (id) => http.get(`/chapters/${id}/versions`),
  createVersion: (id, data) => http.post(`/chapters/${id}/versions`, data),
  rollbackVersion: (id, versionId) => http.post(`/chapters/${id}/versions/${versionId}/rollback`)
}

export const graphApi = {
  createNode: (data) => http.post('/nodes', data),
  updateNode: (id, data) => http.put(`/nodes/${id}`, data),
  saveLayout: (id, positions) => http.put('/chapters/' + id + '/positions', positions),
  updatePosition: (id, posX, posY) => http.put(`/nodes/${id}/position`, { posX, posY }),
  deleteNode: (id) => http.delete(`/nodes/${id}`),
  createEdge: (data) => http.post('/edges', data),
  updateEdge: (id, data) => http.put(`/edges/${id}`, data),
  deleteEdge: (id) => http.delete(`/edges/${id}`)
}

export const assetApi = {
  listCharacters: (projectId) => http.get('/characters', { params: { projectId } }),
  reorderCharacters: (projectId, previous, ordered) =>
    http.put('/projects/' + projectId + '/character-order', { previous, ordered }),
  createCharacter: (data) => http.post('/characters', data),
  updateCharacter: (id, data) => http.put(`/characters/${id}`, data),
  deleteCharacter: (id) => http.delete(`/characters/${id}`),
  listGlossaries: (projectId) => http.get('/glossaries', { params: { projectId } }),
  createGlossary: (data) => http.post('/glossaries', data),
  updateGlossary: (id, data) => http.put(`/glossaries/${id}`, data),
  deleteGlossary: (id) => http.delete(`/glossaries/${id}`),
  listSensitiveWords: () => http.get('/sensitive-words'),
  createSensitiveWord: (data) => http.post('/sensitive-words', data),
  deleteSensitiveWord: (id) => http.delete(`/sensitive-words/${id}`),
  listItems: (projectId) => http.get('/items', { params: { projectId } }),
  createItem: (data) => http.post('/items', data),
  updateItem: (id, data) => http.put(`/items/${id}`, data),
  writeBackItem: (id) => http.post(`/items/${id}/writeback`),
  deleteItem: (id) => http.delete(`/items/${id}`),
  reorderItems: (projectId, previous, ordered) =>
    http.put(`/projects/${projectId}/item-order`, { previous, ordered }),
  importItems: (projectId, path = '') =>
    http.post(`/projects/${projectId}/items/import`, path ? { path } : {}),
  findItemReferences: (id, projectId) =>
    http.get(`/items/${id}/references`, { params: { projectId } }),
  replaceItemName: (projectId, oldName, newName) =>
    http.post(`/projects/${projectId}/items/replace-name`, { oldName, newName })
}

export const externalApi = {
  listFs: (path = '') => http.get('/external/fs-list', { params: { path } }),
  listBindings: (projectId) => http.get(`/external/projects/${projectId}`),
  importJson: (projectId, data) => http.post(`/external/projects/${projectId}/import`, data),
  reimportSource: (sourceId) => http.post(`/external/sources/${sourceId}/reimport`),
  updateSource: (sourceId, data) => http.put(`/external/sources/${sourceId}`, data),
  deleteSource: (sourceId, deleteChapters = false) =>
    http.delete(`/external/sources/${sourceId}`, { params: { deleteChapters } }),
  updateChapterMeta: (chapterId, data) => http.put(`/external/chapters/${chapterId}/meta`, data),
  writeBack: (chapterId, onlyAuto = false) =>
    http.post(`/external/chapters/${chapterId}/writeback`, null, { params: { onlyAuto } })
}
