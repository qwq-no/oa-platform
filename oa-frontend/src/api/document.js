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

/**
 * 带 token 下载：<a href> 与 window.open 都是浏览器原生请求，不会带 Authorization，
 * 直连会 401——必须用 axios 取 blob 再触发保存。
 */
export function fetchFileBlob(fileId) {
  return request.get(`/document/files/${fileId}/download`, { responseType: 'blob' })
}

/** 文件页预览 PNG（docx 会先转 PDF 再渲染） */
export function fetchPreviewBlob(fileId, page = 1) {
  return request.get(`/document/files/${fileId}/preview`, { params: { page }, responseType: 'blob' })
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

// ---------- 印章与签章 ----------

export function createSeal(file, name) {
  const form = new FormData()
  form.append('file', file)
  form.append('name', name)
  return request.post('/document/seals', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

export function listSeals() {
  return request.get('/document/seals')
}

/** 印章图需要带 token 取，不能直接放到 img src（浏览器原生请求不会带 Authorization） */
export function sealImage(id) {
  return request.get(`/document/seals/${id}/image`, { responseType: 'blob' })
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

// ---------- 用印申请与审批 ----------

export function createSealApply({ fileId, sealId, reason, copies = 1 }) {
  return request.post('/document/seal-applies', null, { params: { fileId, sealId, reason, copies } })
}

export function listMyApplies() {
  return request.get('/document/seal-applies/my')
}

export function listPendingApplies() {
  return request.get('/document/seal-applies/pending')
}

export function approveApply(id) {
  return request.post(`/document/seal-applies/${id}/approve`)
}

export function rejectApply(id, reason) {
  return request.post(`/document/seal-applies/${id}/reject`, null, { params: { reason } })
}
