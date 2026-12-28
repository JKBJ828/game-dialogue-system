// 编辑中优先显示本地预览，空字符串表示用户已明确移除。
export function imageSrc(card, kind) {
  if (!card) return ''
  const upload = card[kind + 'Upload']
  if (upload !== undefined) return upload
  const version = card[kind + 'Version']
  if (!version) return ''
  return '/api/characters/' + card.id + '/images/' + kind + '?projectId=' + card.projectId + '&v=' + encodeURIComponent(version)
}

export async function previewImage(file, mb) {
  if (!file || !['image/png', 'image/jpeg'].includes(file.type)) throw new Error('请使用 PNG 或 JPG 图片')
  if (!file.size || file.size > mb * 1024 * 1024) throw new Error('请选择非空且不超过 ' + mb + ' MB 的图片')
  const src = await new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onerror = () => reject(new Error('图片读取失败'))
    reader.onload = () => resolve(reader.result)
    reader.readAsDataURL(file)
  })
  const img = new Image()
  img.src = src
  try { await img.decode() } catch { throw new Error('无法打开图片，请检查文件内容') }
  const { naturalWidth: w, naturalHeight: h } = img
  if (w > 8192 || h > 8192 || w * h > 16000000) throw new Error('图片单边最多 8192 像素，总像素最多 1600 万')
  return src
}

const defaults = ['林夜', '莉拉', '古代守卫', '旁白', '战士', '魔法师', '牧师', '魔王', '你']
export function portraitOf(c) {
  if (Number.isInteger(c.portrait)) return c.portrait
  const i = defaults.indexOf(c.name)
  return i >= 0 ? i : (c.id || 0) % defaults.length
}
export function face(i) {
  return { backgroundPosition: (i % 3 * 50) + '% ' + Math.floor(i / 3) * 50 + '%' }
}
