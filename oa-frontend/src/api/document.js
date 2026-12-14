import request from '@/api/request'

/** 上传单证 docx */
export function uploadDoc(file) {
  const form = new FormData()
  form.append('file', file)
  return request.post('/document/files', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

/** 上传模板 docx，占位符形如 ${contractNo} */
export function createTemplate(file, { code, name, docType = 'CONTRACT' }) {
  const form = new FormData()
  form.append('file', file)
  form.append('code', code)
  form.append('name', name)
  form.append('docType', docType)
  return request.post('/document/templates', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

export function listTemplates(docType) {
  return request.get('/document/templates', { params: { docType } })
}

/**
 * 删模板：方案/布局字段/抽取任务级联删；`withFile=true` 才连底稿文件一起物理删。
 * 默认 false —— 底稿可能被别处引用，后端会拒绝并给中文原因。
 */
export function deleteTemplate(id, withFile = false) {
  return request.delete(`/document/templates/${id}`, { params: { withFile } })
}

// ---------- 模板字段绑定（定位框） ----------

/** 底稿所有单元格的 t/r/c 与文本，供"字段标注"点选 */
export function getTemplateGrid(templateId) {
  return request.get(`/document/templates/${templateId}/grid`)
}

export function getLayoutFields(templateId) {
  return request.get(`/document/templates/${templateId}/layout-fields`)
}

/** 规则自动识别模板字段（不调用模型） */
export function detectLayoutFields(templateId) {
  return request.post(`/document/templates/${templateId}/layout-fields/detect`)
}

export function saveLayoutFields(templateId, fields) {
  return request.put(`/document/templates/${templateId}/layout-fields`, fields)
}

/** 按绑定生成（docx 只写单元格；pdf 额外画坐标框） */
export function renderLayout(taskId, format = 'pdf') {
  return request.post('/document/layout/render', null, { params: { taskId, format } })
}

// ---------- 模板级印章位置 ----------

export function getSealPosition(templateId) {
  return request.get('/document/seals/position', { params: { templateId } })
}

export function saveSealPosition({ templateId, sealId, page = 1, xPct, yPct, diameterPct, diameterMm, opacity = 0.9 }) {
  return request.post('/document/seals/position', null, {
    params: { templateId, sealId, page, xPct, yPct, diameterPct, diameterMm, opacity },
  })
}

/** 发起抽取（幂等：同文件同模板返回同一任务） */
export function extract(fileId, templateId) {
  return request.post('/document/extract', null, { params: { fileId, templateId } })
}

export function getExtract(taskId) {
  return request.get(`/document/extract/${taskId}`)
}

/** 校对：改某个字段的值，传空串表示清空 */
export function updateItem(taskId, fieldKey, quote) {
  return request.put(`/document/extract/${taskId}/items`, { fieldKey, quote })
}

/** 渲染生成 docx，返回文件记录 */
export function render(taskId, format = 'docx') {
  return request.post('/document/render', null, { params: { taskId, format } })
}

export function downloadUrl(fileId) {
  return `/api/document/files/${fileId}/download`
}

/** 拦截器已把 response.data 返回；blob 响应时它就是 Blob 本身 */
function toBlob(res) {
  return res instanceof Blob ? res : res?.data
}

/**
 * 带 token 下载：<a href> 与 window.open 都是浏览器原生请求，不会带 Authorization，
 * 直连会 401——必须用 axios 取 blob 再触发保存。
 */
export async function fetchFileBlob(fileId) {
  const res = await request.get(`/document/files/${fileId}/download`, { responseType: 'blob' })
  return toBlob(res)
}

/** 文件页预览 PNG（docx 会先转 PDF 再渲染） */
export async function fetchPreviewBlob(fileId, page = 1) {
  const res = await request.get(`/document/files/${fileId}/preview`, { params: { page }, responseType: 'blob' })
  return toBlob(res)
}

/** 文件总页数（B12 契约；未上线时调用方按 1 页兜底） */
export function getFilePageCount(fileId) {
  return request.get(`/document/files/${fileId}/page-count`)
}

/** 触发浏览器保存 */
export function saveBlob(blob, fileName) {
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = fileName || 'download'
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

// ---------- 档案台账（`63`/`64` 后端 / `81` 页面）----------

/** 台账列表：默认只查 archived；`keyword` 同时匹配档案号与题名，分页参数是 `page` / `size` */
export function getArchiveList(params) {
  return request.get('/document/archive', { params })
}

export function getArchiveDetail(id) {
  return request.get(`/document/archive/${id}`)
}

/** 统计：total / byCategory / byYear / byTemplate（没有「本月新增」「即将到期」聚合） */
export function getArchiveStats() {
  return request.get('/document/archive/stats')
}

/** 撤销归档（`archived → void`，需 `document:archive:manage`，`remark` 必填） */
export function voidArchive(id, remark) {
  return request.put(`/document/archive/${id}/void`, { remark })
}

/** 到期扫描：给 90 天内到期的档案发提醒（幂等，需 `document:archive:manage`） */
export function scanArchiveDue(days = 90) {
  return request.post('/document/archive/scan-due', null, { params: { days } })
}

/**
 * 台账下载也要带 token：`<a href>` / `window.open` 是浏览器原生请求，不会带 Authorization，
 * 直连 `/document/archive/{id}/download` 会 401 —— 与工作台的 `fetchFileBlob` 同一套做法。
 */
export async function fetchArchiveBlob(id) {
  const res = await request.get(`/document/archive/${id}/download`, { responseType: 'blob' })
  return toBlob(res)
}

// ---------- 印章与签章 ----------

export function createSeal(file, name, { shape, widthMm, heightMm } = {}) {
  const form = new FormData()
  // 裁剪结果是 Blob（没有文件名），必须显式给个 .png，否则后端校验后缀会拦
  form.append('file', file, file.name || 'seal.png')
  form.append('name', name)
  if (shape) form.append('shape', shape)
  if (widthMm) form.append('widthMm', widthMm)
  if (heightMm) form.append('heightMm', heightMm)
  return request.post('/document/seals', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

export function listSeals() {
  return request.get('/document/seals')
}

/** 印章图需要带 token 取，不能直接放到 img src（浏览器原生请求不会带 Authorization） */
export async function sealImage(id) {
  const res = await request.get(`/document/seals/${id}/image`, { responseType: 'blob' })
  return toBlob(res)
}

/** 按百分比坐标盖章；无免审权限时必须带 applyId */
export function stamp({ fileId, sealId, page = 1, xPct, yPct, diameterPct, opacity = 0.9, applyId }) {
  return request.post('/document/stamp', null, {
    params: { fileId, sealId, page, xPct, yPct, diameterPct, opacity, applyId },
  })
}

export function signDoc(fileId, reason) {
  return request.post('/document/sign', null, { params: { fileId, reason } })
}

export function verifySign(signedId) {
  return request.get(`/document/verify/${signedId}`)
}

/** 无源录入：把一段文本按模板字段识别成值（只读，零写库） */
export function parseText(templateId, text) {
  return request.post('/document/parse-text', { templateId, text })
}

/** 无源渲染：不传单证、不建任务，直接把 fieldKey → 值写进模板（docx / pdf） */
export function renderValues({ templateId, format = 'docx', values }) {
  return request.post('/document/render-values', { templateId, format, values })
}

/**
 * 一键生成（B38）：渲染 → PDF →（盖章）→ 签名 → 验签，一次调用拿正式件。
 * `schemeId: null` = 不盖章；失败回 400，body 里的 `steps` 指出停在哪一步。
 */
export function generate({ templateId, values, schemeId = null, sign = true, format = 'pdf' }) {
  return request.post('/document/generate', { templateId, values, schemeId, sign, format })
}

// ---------- 字段字典（别名由用户维护）----------

export function listFieldDict(params) {
  return request.get('/document/field-dict', { params })
}

/** B26：把源模板里勾选的字典条目复制到目标模板（confirm 必须为 true） */
export function copyTemplateDict(templateId, sourceId, payload) {
  return request.post(`/document/templates/${templateId}/dict/copy-from/${sourceId}`, payload)
}

export function saveFieldDict(payload) {
  return request.post('/document/field-dict', payload)
}

export function addFieldAlias(id, alias) {
  return request.post(`/document/field-dict/${id}/aliases`, { alias })
}

export function deleteFieldDict(id) {
  return request.delete(`/document/field-dict/${id}`)
}

// ---------- 印章方案（一个模板多套印章组合） ----------

export function listSealSchemes(templateId) {
  return request.get('/document/seal-schemes', { params: { templateId } })
}

export function saveSealScheme(payload) {
  return request.post('/document/seal-schemes', payload)
}

export function deleteSealScheme(id) {
  return request.delete(`/document/seal-schemes/${id}`)
}

/** 按方案盖章：一次把所有章盖完 */
export function stampByScheme(fileId, schemeId) {
  return request.post('/document/stamp-scheme', null, { params: { fileId, schemeId } })
}
