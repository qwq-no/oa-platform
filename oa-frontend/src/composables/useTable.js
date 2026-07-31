import { ref, reactive, onMounted } from 'vue'

/**
 * 通用列表页组合式函数 — 抽离 loading / 分页 / 搜索逻辑
 *
 * @param {Function} fetchFn  请求函数，接收 { page, size, ...searchForm }
 * @param {Object}   options  可选配置 { pageSize, defaultSearch }
 */
export function useTable(fetchFn, options = {}) {
  const data = ref([])
  const loading = ref(false)
  const pagination = reactive({
    page: 1,
    size: options.pageSize || 10,
    total: 0,
  })
  const searchForm = reactive({ ...options.defaultSearch })

  async function fetch(extraParams = {}) {
    loading.value = true
    try {
      const res = await fetchFn({
        page: pagination.page,
        pageSize: pagination.size,
        ...searchForm,
        ...extraParams,
      })
      // 兼容分页响应 { records, total } 和普通数组响应
      if (res.data?.records) {
        data.value = res.data.records
        pagination.total = res.data.total ?? 0
      } else if (Array.isArray(res.data)) {
        data.value = res.data
        pagination.total = res.data.length
      } else {
        data.value = res.data ?? []
        pagination.total = 0
      }
    } catch {
      /* 错误由 request 拦截器统一处理 */
    } finally {
      loading.value = false
    }
  }

  function search() {
    pagination.page = 1
    fetch()
  }

  function reset() {
    Object.assign(searchForm, options.defaultSearch || {})
    search()
  }

  function handleSizeChange(size) {
    pagination.size = size
    pagination.page = 1
    fetch()
  }

  function handlePageChange(page) {
    pagination.page = page
    fetch()
  }

  if (!options.skipAutoFetch) {
    onMounted(fetch)
  }

  return {
    data,
    loading,
    pagination,
    searchForm,
    fetch,
    search,
    reset,
    handleSizeChange,
    handlePageChange,
  }
}
