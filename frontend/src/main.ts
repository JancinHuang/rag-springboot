import { createPinia } from 'pinia'
import { createApp } from 'vue'
import TDesign from 'tdesign-vue-next'
import 'tdesign-vue-next/es/style/index.css'

import App from './App.vue'
import router from './router'
import { useThemeStore } from './stores/theme'
import './styles/index.css'

const app = createApp(App)

const pinia = createPinia()
app.use(pinia)
// Apply the stored theme before mount so the first paint is not light-then-dark.
// The pinia instance is passed explicitly because this runs outside a component.
useThemeStore(pinia).init()
app.use(router)
app.use(TDesign)

app.mount('#app')
