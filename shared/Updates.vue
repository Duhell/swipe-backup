<script setup>
import { ref } from 'vue'
import { checkRelease } from './releases.mjs'

const props = defineProps({ version: String, openReleases: Function })
const checking = ref(false)
const result = ref(null)

async function check() {
  if (checking.value) return
  checking.value = true
  result.value = await checkRelease(props.version)
  checking.value = false
}

async function open() {
  try {
    await props.openReleases()
  } catch {
    result.value = { message: 'Open github.com/Duhell/swipe-backup/releases/latest in your browser.', showLink: true }
  }
}
</script>

<template>
  <div class="updates">
    <h3>App updates <small>v{{ version }}</small></h3>
    <p role="status" aria-live="polite">{{ checking ? 'Checking GitHub…' : result?.message || 'Checks GitHub only when you ask.' }}</p>
    <div>
      <button :aria-disabled="checking" @click="check">Check for updates</button>
      <button v-if="!checking && result?.showLink" @click="open">View release on GitHub ↗</button>
    </div>
  </div>
</template>

<style scoped>
.updates h3 { display:flex; align-items:baseline; flex-wrap:wrap; gap:6px 12px }
.updates small { margin-left:auto; font-weight:600; letter-spacing:0 }
.updates p { font-size:14px }
.updates div { display:flex; flex-wrap:wrap; gap:6px 16px }
.updates button { color:#006653; background:transparent; border:0; box-shadow:none; padding:0; margin:0; font-size:14px; font-weight:750 }
.updates button:hover { text-decoration:underline }
.updates button[aria-disabled=true] { opacity:.65; cursor:wait }
</style>
