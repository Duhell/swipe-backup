<script setup>
import { computed, onUnmounted, ref, watch } from 'vue'
import { registerPlugin } from '@capacitor/core'
import { groupSkipped } from './deck.js'
import Icon from './Icon.vue'

const props = defineProps({ total: Number, label: String, paired: Boolean, busy: Boolean, revision: Number })
const emit = defineEmits(['back', 'pair', 'queue'])
const phone = registerPlugin('Backup')
const offset = ref(0)
const items = ref([])
const selected = ref(new Set())
const loading = ref(false)
const error = ref('')
const date = new Intl.DateTimeFormat(undefined, { dateStyle: 'long' })
const groups = computed(() => groupSkipped(items.value, date))
let request = 0
onUnmounted(() => { request++ })

watch([offset, () => props.revision], async () => {
  if (offset.value && offset.value >= props.total) {
    offset.value = 0
    return
  }
  const token = ++request
  loading.value = true
  error.value = ''
  items.value = []
  try {
    const page = await phone.gallery({ offset: offset.value })
    if (token !== request) return
    items.value = page.items
    // Limit outstanding native decodes so leaving the gallery never stalls Review.
    for (const item of items.value) {
      if (token !== request) break
      try {
        item.url = (await phone.preview({ key: item.key, small: true })).url
      } catch { item.missing = true }
    }
  } catch (e) {
    error.value = e.message
  } finally {
    if (token === request) loading.value = false
  }
}, { immediate: true })

function toggle(key) {
  if (!selected.value.delete(key)) selected.value.add(key)
}
</script>

<template>
  <div class="gallery">
    <div class="library-heading">
      <button aria-label="Back to Review" :disabled="busy" @click="emit('back')"><Icon name="left"/></button>
      <div><h2>Skipped</h2><small>{{ label }} · {{ total }}</small></div>
      <button v-if="selected.size" :disabled="busy" @click="selected.clear()">Clear</button>
    </div>
    <div class="page" :key="offset">
      <p v-if="error" role="alert">{{ error }}</p>
      <div v-else-if="!total" class="empty">
        <Icon name="deck"/><h3>No skips here</h3><p>Swipe left in Review to keep a file here.</p>
      </div>
      <template v-for="[day, files] in groups" :key="day">
        <h3>{{ day }}</h3>
        <div class="tiles">
          <button v-for="item in files" :key="item.key" :aria-label="item.name"
                  :aria-pressed="selected.has(item.key)" :disabled="busy" @click="toggle(item.key)">
            <img v-if="item.url" :src="item.url" alt="">
            <small v-else-if="item.missing">{{ item.name }}</small>
            <Icon v-if="item.video" name="play"/>
            <span><Icon v-if="selected.has(item.key)" name="check"/></span>
          </button>
        </div>
      </template>
      <q-spinner v-if="loading && !items.length" size="28px"/>
      <div v-if="items.length && (offset || offset + items.length < total)" class="pager">
        <button :disabled="busy || !offset" @click="offset = Math.max(0, offset - 36)">Newer</button>
        <small>{{ offset + 1 }}–{{ offset + items.length }} of {{ total }}</small>
        <button :disabled="busy || !items.length || offset + items.length >= total" @click="offset += items.length">Older</button>
      </div>
    </div>
    <div v-if="total" class="gallery-footer">
      <q-btn v-if="!paired" unelevated no-caps color="primary" label="Pair PC to back up" @click="emit('pair')"/>
      <q-btn v-else unelevated no-caps color="primary" :disable="!selected.size" :loading="busy"
             :label="selected.size ? 'Back up selected (' + selected.size + ')' : 'Select photos or videos'"
             @click="emit('queue', [...selected])"/>
    </div>
  </div>
</template>
