<script setup>
import Updates from '../../shared/Updates.vue'
import { version } from '../package.json'
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { QrcodeSvg } from 'qrcode.vue'
import Transfer from './Transfer.vue'
import logo from '../src-tauri/icons/icon.png'

const state = ref(null)
const fetchError = ref('')
const folderError = ref('')
const choosing = ref(false)
const copied = ref('')
const filter = ref('All')
const settings = ref()
const zoom = ref()
const revoking = ref('')
const trustError = ref('')
async function revoke(id) {
  trustError.value = ''
  if (revoking.value !== id) {
    revoking.value = id
    return
  }
  try {
    await invoke('revoke', { id })
    await refresh()
    revoking.value = ''
  } catch {
    trustError.value = 'Could not revoke access. Check PC settings storage and try again.'
  }
}
const privacy = ref(localStorage.getItem('privacy') === 'true')
const clock24 = ref(localStorage.getItem('clock24') === 'true')
watch(privacy, value => localStorage.setItem('privacy', value))
watch(clock24, value => localStorage.setItem('clock24', value))
const clock = computed(() => new Intl.DateTimeFormat(undefined, {
  hour: 'numeric', minute: '2-digit', hour12: !clock24.value
}))
const error = computed(() => fetchError.value || state.value?.error ||
  (state.value && !state.value.address ? 'Connect this computer to your local network.' : ''))
const link = computed(() => !state.value || error.value ? '' :
  'http://' + state.value.address + '/android')
const fields = computed(() => [
  { label: 'PC address', value: state.value.address },
  { label: 'One-time PIN', value: state.value.pin }
])
const files = computed(() => (state.value?.recent || []).filter(file => {
  const video = /\.(mp4|mov|m4v|mkv|avi|webm|3gp|3gpp|mts)$/i.test(file.name)
  return filter.value === 'All' || (filter.value === 'Videos') === video
}))

let timer, copyTimer, request = 0
async function refresh() {
  const id = ++request
  clearTimeout(timer)
  if (document.hidden) return
  try {
    const next = await invoke('snapshot')
    if (id !== request) return
    state.value = next
    fetchError.value = ''
  } catch {
    if (id === request) fetchError.value = 'Unable to reach the desktop receiver.'
  } finally {
    if (id === request) timer = setTimeout(refresh, state.value?.progress ? 800 : 2500)
  }
}
onMounted(() => {
  document.addEventListener('visibilitychange', refresh)
  refresh()
})
onUnmounted(() => {
  request++
  clearTimeout(timer)
  clearTimeout(copyTimer)
  document.removeEventListener('visibilitychange', refresh)
})

async function folder(command, args) {
  choosing.value = true
  folderError.value = ''
  try {
    await invoke(command, args)
    await refresh()
  } catch (message) {
    folderError.value = String(message)
  } finally {
    choosing.value = false
  }
}

async function copy(field) {
  try {
    await navigator.clipboard.writeText(field.value)
    copied.value = field.label
  } catch {
    const input = document.createElement('textarea')
    input.value = field.value
    input.style.position = 'fixed'
    input.style.opacity = '0'
    document.body.appendChild(input)
    input.select()
    copied.value = document.execCommand('copy') ? field.label : 'failed'
    input.remove()
  }
  clearTimeout(copyTimer)
  copyTimer = setTimeout(() => { copied.value = '' }, 2000)
}

function size(bytes) {
  const index = Math.min(4, Math.max(0, Math.floor(Math.log2(bytes) / 10)))
  return (bytes / 1024 ** index).toFixed(index ? 1 : 0) + ' ' + ['B', 'KB', 'MB', 'GB', 'TB'][index]
}
function eta({ remaining, speed }) {
  if (!remaining) return 'Verifying…'
  if (!speed) return 'Starting…'
  const seconds = Math.ceil(remaining / speed)
  return size(speed) + '/s · ' + (seconds < 60 ? seconds + 's' : Math.ceil(seconds / 60) + ' min') + ' left'
}
</script>

<template>
  <main>
    <header>
      <img :src="logo" alt="" width="44" height="44">
      <h1>Swipe Backup</h1>
      <span class="status" :class="{ offline: error || !state }" role="status">
        {{ error ? 'Offline' : state ? 'Ready to receive' : 'Starting…' }}
      </span>
      <button aria-label="Settings" title="Settings" @click="settings.showModal()">
        <svg viewBox="0 0 24 24"><path d="m10 2-.6 2.8-2.1 1.1-2.6-.8-2 3.5 2.1 2v2.8l-2.1 2 2 3.5 2.6-.8 2.1 1.1L10 22h4l.6-2.8 2.1-1.1 2.6.8 2-3.5-2.1-2v-2.8l2.1-2-2-3.5-2.6.8-2.1-1.1L14 2z"/><circle cx="12" cy="12" r="3.4"/></svg>
      </button>
    </header>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <div v-if="state" class="layout">
      <section class="pair">
        <h2>Pair your phone</h2>
        <p>Scan on the same Wi-Fi. Compare the fingerprint before entering the PIN.</p>
        <Transfer />
        <div class="identity">
          <small>PC fingerprint</small>
          <strong>{{ privacy ? '•••• •••• •••• ••••' : state.fingerprint }}</strong>
        </div>
        <dl>
          <template v-for="field in fields" :key="field.label">
            <dt>{{ field.label }}</dt>
            <dd>
              <span>{{ error ? 'Unavailable' : privacy ? '••••••' : field.value }}</span>
              <button :disabled="!!error" :aria-label="'Copy ' + field.label" @click="copy(field)">
                <svg viewBox="0 0 24 24"><rect x="8" y="8" width="13" height="13" rx="2"/><path d="M5 16H4q-1 0-1-2V5q0-2 2-2h9q2 0 2 2v1"/></svg>
                {{ copied === field.label ? 'Copied' : 'Copy' }}
              </button>
            </dd>
          </template>
        </dl>
        <small role="alert" v-if="copied === 'failed'">Copy failed. Select the text to copy it.</small>
        <button v-if="privacy" class="reveal" @click="privacy = false">Show pairing details</button>
        <button v-else-if="link" class="scan" aria-label="Enlarge QR code to pair or install Swipe Backup" @click="zoom.showModal()">
          <QrcodeSvg :value="link" :size="111" :margin="4" level="M" foreground="#143d35" />
          <span>Scan to pair<small>{{ state.installer ? 'Open or download the Android app' : 'Open the Android app' }}</small></span>
        </button>
        <small class="connection" role="status" v-if="!error">{{ state.paired ? 'Secure pairing verified' : 'Waiting for connection…' }}</small>
      </section>
      <div class="activity">
        <section class="folder">
          <div class="title">
            <svg viewBox="0 0 24 24"><path id="folder-path" d="M2 6a2 2 0 0 1 2-2h5l3 3h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2ZM2 10h20"/></svg>
            <h2>Backup folder</h2>
            <div class="actions">
              <button :disabled="choosing" @click="folder('open_folder')">
                <svg viewBox="0 0 24 24"><use href="#folder-path"/></svg> Open
              </button>
              <button :disabled="choosing" @click="folder('choose_folder')">Change</button>
            </div>
          </div>
          <p>{{ state.folder }}</p>
          <label class="organize">New backups
            <select :value="state.layout" :disabled="choosing" @change="folder('set_layout', { layout: $event.target.value })">
              <option value="flat">One folder</option>
              <option value="year">By year</option>
              <option value="month">By month</option>
              <option value="album">By album</option>
            </select>
          </label>
          <div class="capacity">
            <small v-for="(bytes, device) in { PC: state.free, Phone: state.phone }" :key="device"
                   :class="{ low: bytes != null && bytes < 1073741824 }">
              {{ device }} · {{ bytes == null ? '—' : size(bytes) + ' free' }}{{ bytes != null && bytes < 1073741824 ? ' · Low space' : '' }}
            </small>
          </div>
          <div v-if="state.progress" class="meter">
            <strong>Receiving · {{ eta(state.progress) }}</strong>
            <progress aria-label="Receiving files" :max="state.progress.total" :value="state.progress.total - state.progress.remaining"/>
          </div>
          <p class="error" v-if="folderError" role="alert">{{ folderError }}</p>
        </section>
        <section class="recent">
          <div class="title">
            <div>
              <h2><svg viewBox="0 0 24 24"><path d="M3 12a9 9 0 1 0 2-6L3 8m0-5v5h5m4-1v5l3 2"/></svg>Recently received</h2>
              <small>{{ files.length }} {{ files.length === 1 ? 'file' : 'files' }}</small>
            </div>
            <div class="filters" role="group" aria-label="Filter received files">
              <button v-for="name in ['All', 'Photos', 'Videos']" :key="name" :aria-pressed="filter === name" @click="filter = name">{{ name }}</button>
            </div>
          </div>
          <div class="empty" v-if="!files.length">
            <svg viewBox="0 0 48 48"><path d="M19 11h-8L4 25v13h40V25l-7-14h-8M4 25h12l4 6h8l4-6h12M24 3v18m-6-6 6 6 6-6"/></svg>
            <strong>No {{ filter === 'All' ? 'files' : filter.toLowerCase() }} yet</strong>
            <p>{{ filter === 'All' ? 'Photos and videos you back up will appear here.' : 'Try another filter or back up a new file.' }}</p>
          </div>
          <ul v-else tabindex="0" aria-label="Recently received files">
            <li v-for="(file, index) in files" :key="index">
              <svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="m8 12 3 3 5-6"/></svg>
              <bdi>{{ file.name }}</bdi>
              <small>{{ file.duplicate ? 'Already saved' : size(file.bytes) }}</small>
              <small>{{ clock.format(file.received * 1000) }}</small>
            </li>
          </ul>
        </section>
      </div>
    </div>
    <footer>Closing this window keeps Swipe Backup running in the system tray.</footer>
    <dialog ref="zoom" aria-label="Scan to pair">
      <h2>Scan with your Android camera</h2>
      <QrcodeSvg v-if="link" :value="link" :size="333" :margin="4" level="M" foreground="#143d35" />
      <p>On the same trusted Wi-Fi, open the link to pair{{ state?.installer ? ' or download Swipe Backup from this PC' : '' }}.</p>
      <button @click="zoom.close()">Done</button>
    </dialog>
    <dialog ref="settings" aria-label="Settings" @close="revoking = trustError = ''">
      <h2>Settings</h2>
      <label><input type="checkbox" v-model="privacy"> Hide pairing details</label>
      <label><input type="checkbox" v-model="clock24"> Use 24-hour time</label>
      <Updates :version="version" :open-releases="() => invoke('open_releases')" />
      <h3>Trusted phones</h3>
      <p v-if="!state?.devices.length">Paired phones will appear here.</p>
      <p v-else>Match the ID in Android Settings. Revoking access keeps saved files and requires a new pairing.</p>
      <div class="trusted" v-for="[id,name] in state?.devices" :key="id">
        <div><strong>{{ name }}</strong><small>{{ id }}</small></div>
        <button v-if="revoking === id" @click="revoking = ''">Cancel</button>
        <button class="revoke" :aria-label="(revoking === id ? 'Confirm revocation for ' : 'Revoke access for ') + name + ' ' + id" @click="revoke(id)">{{ revoking === id ? 'Confirm' : 'Revoke' }}</button>
      </div>
      <p v-if="trustError" role="alert">{{ trustError }}</p>
      <button @click="settings.close()">Done</button>
    </dialog>
  </main>
</template>
