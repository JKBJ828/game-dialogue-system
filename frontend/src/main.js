import { createApp, h } from 'vue'
import { ElConfigProvider, ElMessage } from './ui.js'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import App from './App.vue'
import './style.css'

const app = createApp({
  render: () => h(ElConfigProvider, { locale: zhCn }, () => h(App))
})
app.config.errorHandler = (error) => {
  console.error(error)
  ElMessage.error(error?.message || '操作失败，请刷新后重试')
}
app.mount('#app')
