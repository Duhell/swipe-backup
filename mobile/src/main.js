import { createApp } from 'vue'
import { Quasar } from 'quasar'
import 'quasar/dist/quasar.css'
import App from './App.vue'
import './style.css'

createApp(App).use(Quasar, { config: { brand: { primary: '#104638' } } }).mount('#app')
