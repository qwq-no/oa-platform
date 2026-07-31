import request from '@/api/request'

export function getDashboardSummary() {
  return request({ url: '/dashboard/summary', method: 'get' })
}
