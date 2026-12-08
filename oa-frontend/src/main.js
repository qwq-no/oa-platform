import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import './styles/page-fill.css'
import './styles/mobile.css'

import App from './App.vue'
import router from './router'
import permission from './directives/permission'

const app = createApp(App)

app.use(ElementPlus)
app.directive('permission', permission)
app.use(createPinia())
app.use(router)

app.mount('#app')
