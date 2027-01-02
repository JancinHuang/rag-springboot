import { createPinia } from 'pinia'
import { createApp } from 'vue'
import TDesign from 'tdesign-vue-next'
import 'tdesign-vue-next/es/style/index.css'

import App from './App.vue'
import router from './router'
import { useAuthStore } from './stores/auth'
import { useThemeStore } from './stores/theme'
import './styles/index.css'

const app = createApp(App)

const pinia = createPinia()
app.use(pinia)
// Apply the stored theme and restore the persisted auth session before the router runs,
// so the first navigation guard already sees the current user.
// The pinia instance is passed explicitly because this runs outside a component.
useThemeStore(pinia).init()
useAuthStore(pinia).init()
app.use(router)
app.use(TDesign)

app.mount('#app')
