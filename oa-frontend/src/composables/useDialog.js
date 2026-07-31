import { ref, reactive } from 'vue'

/**
 * 弹窗状态管理 — 只暴露状态，API 调用和成功提示由页面自行处理
 *
 * @param {Object} formDefaults  表单初始值
 * @returns {{ visible, title, loading, isEdit, editId, formRef, form, open, validate, close }}
 */
export function useDialog(formDefaults = {}) {
  const visible = ref(false)
  const title = ref('')
  const loading = ref(false)
  const isEdit = ref(false)
  const editId = ref('')
  const formRef = ref(null)
  const form = reactive({ ...formDefaults })

  /**
   * 打开弹窗
   * @param {'add'|'edit'} mode
   * @param {Object} [data]  编辑时传入现有数据，自动回填 formDefaults 中存在的字段
   */
  function open(mode, data) {
    // 先重置所有字段为默认值，避免上次编辑的残留数据
    Object.assign(form, formDefaults)
    if (mode === 'edit') {
      isEdit.value = true
      editId.value = data?.id || ''
      title.value = '编辑'
      if (data) {
        for (const key of Object.keys(formDefaults)) {
          if (data[key] !== undefined) {
            form[key] = data[key]
          }
        }
      }
    } else {
      isEdit.value = false
      editId.value = ''
      title.value = '新增'
    }
    visible.value = true
  }

  /** 校验表单，返回 true/false */
  async function validate() {
    if (!formRef.value) return true
    try {
      await formRef.value.validate()
      return true
    } catch {
      return false
    }
  }

  function close() {
    visible.value = false
  }

  return { visible, title, loading, isEdit, editId, formRef, form, open, validate, close }
}
