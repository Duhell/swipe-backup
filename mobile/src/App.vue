<script setup>
import Updates from '../../shared/Updates.vue'
import { version } from '../package.json'
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { Capacitor, registerPlugin } from '@capacitor/core'
import { pollDelay, transferStats, lowSpace, albumLabel, albumTitle, recordReview, advance, currentCard, rewind, mediaTap, direction, verifiedIds, shouldClean, size, transferLabel } from './deck.js'
import Gallery from './Gallery.vue'
import Icon from './Icon.vue'
import icon from './icon.png'

const phone = registerPlugin('Backup')
const status = ref({})
const screen = ref('start')
const reviewButtons = ref(localStorage.getItem('reviewButtons') === 'true')
watch(reviewButtons, value => localStorage.setItem('reviewButtons', String(value)))
const busy = ref(false)
const stats = reactive({ remaining: 0, kept: 0 })
const albums = ref([])
const filters = ref(JSON.parse(localStorage.getItem('albums') || '[]'))
const draft = ref([])
const revision = ref(0)
const deck = reactive({ cards: [], skipped: [], cursor: -1 })
const card = computed(() => currentCard(deck))
const canRewind = computed(() => deck.cursor + 1 < deck.skipped.length)
const pull = ref(0)
const intent = ref(null)
const hint = computed(() => ({ keep: 'Keep', move: 'Back up', rewind: 'Rewind' })[intent.value])
const address = ref('')
const pin = ref('')
const fingerprint = ref('')
const matches = ref(false)
const notice = ref('')
const error = ref('')
const denied = ref(false)
const delta = ref(0)
const dragging = ref(false)
const playing = ref(false)
const queue = ref({ items: [], saved: 0, queued: 0, failed: 0 })
const storage = ref({})
const connection = computed(() => {
  if (!status.value.address) return 'Pair PC'
  if (storage.value.issue) return 'Pair again'
  return storage.value.online == null ? 'Paired' : storage.value.online ? 'Secure' : 'Offline'
})
let nextProbe = 0, probing = false
async function probe() {
  if (probing || document.hidden || Date.now() < nextProbe || (storage.value.issue && !storage.value.checkAgain)) return
  const previous = storage.value
  probing = true
  try {
    const result = await phone.probe()
    if (storage.value === previous) {
      storage.value = result
      nextProbe = Date.now() + (result.issue ? 60000 : result.online === false || queue.value.waiting ? 8000 : 15000)
    }
  } catch {
    nextProbe = Date.now() + 15000
  } finally { probing = false }
}

const native = Capacitor.isNativePlatform()
const retryable = computed(() => queue.value.items.some(job => job.state === 'failed' && job.paired))
const removable = computed(() => verifiedIds(queue.value.items, 100, true))
const photos = computed(() => deck.cursor < 0
  ? deck.cards.slice(0, 3)
  : [card.value, ...deck.cards.slice(0, 2)])
const previews = computed(() => [...photos.value, deck.skipped[deck.cursor + 1]].filter(Boolean))
const exitDirection = new Map()
const dialog = ref('')
const selection = ref([])
const cleaning = ref(false)
const queueLabel = computed(() => transferLabel(queue.value))
const date = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })
let pairLink, pendingLink, pointer, timer, polling, pollAgain, lastSwipe = 0, messageTimer

function message(text) {
  notice.value = text
  clearTimeout(messageTimer)
  messageTimer = setTimeout(() => { notice.value = '' }, 4500)
}

function navigate(page) {
  error.value = notice.value = ''
  resetDrag()
  screen.value = page
  if (page === 'queue' || page === 'deck') poll()
}

async function refresh(request = false) {
  if (busy.value || cleaning.value) return
  busy.value = true
  error.value = ''
  try {
    status.value = request ? await phone.requestMedia() : await phone.state()
    if (!status.value.access) {
      denied.value = request
      screen.value = 'permission'
      Object.assign(deck, { cards: [], skipped: [], cursor: -1 })
      return
    }
    const recovered = deck.cursor >= 0 ? card.value?.key : null
    const previous = new Map(previews.value.map(item => [item.key, item]))
    const { items, skipped, remaining, kept, albums: available } = await phone.list({ albums: filters.value })
    albums.value = available
    stats.remaining = remaining
    stats.kept = kept
    revision.value++
    const reuse = item => previous.get(item.key) || item
    deck.cards = items.map(reuse)
    deck.skipped = skipped.map(reuse)
    deck.cursor = skipped.findIndex(item => item.key === recovered)
    if (['start', 'permission'].includes(screen.value)) screen.value = 'deck'
    return true
  } catch (e) {
    error.value = e.message
    screen.value = 'permission'
  } finally {
    busy.value = false
    if (pendingLink) {
      showPair(pendingLink)
      pendingLink = null
    }
  }
}

async function applyAlbums() {
  if (busy.value) return
  filters.value = [...draft.value]
  localStorage.setItem('albums', JSON.stringify(filters.value))
  deck.cursor = -1
  navigate('deck')
  await refresh()
}

async function openGallery() {
  if (await refresh() && screen.value === 'deck') navigate('gallery')
}

async function queueSkipped(keys) {
  if (busy.value || !keys.length) return
  if (status.value.auto && dialog.value !== 'batch') {
    selection.value = keys
    dialog.value = 'batch'
    return
  }
  dialog.value = ''
  busy.value = true
  let queued = 0
  for (const key of keys) {
    try {
      await phone.review({ key, backup: true })
      queued++
    } catch { /* Unavailable files stay out of the transfer queue. */ }
  }
  busy.value = false
  navigate('deck')
  await refresh()
  message(queued === keys.length ? queued + ' queued for backup' : queued + ' queued · ' + (keys.length - queued) + ' unavailable')
  poll()
}

function showPair(details) {
  if (busy.value) {
    pendingLink = details || {}
    return
  }
  address.value = details?.address || status.value.address || status.value.hint || ''
  pin.value = fingerprint.value = ''
  matches.value = false
  navigate('pair')
}

async function pair() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    if (!fingerprint.value) {
      const pc = await phone.inspectPc({ address: address.value.trim() })
      if (!pc.reconnected) {
        fingerprint.value = pc.fingerprint
        return
      }
      status.value = await phone.state()
    } else {
      if (!matches.value) return
      status.value = await phone.pair({ address: address.value.trim(), pin: pin.value, fingerprint: fingerprint.value })
    }
    pin.value = ''
    storage.value = {}
    nextProbe = 0
    probe()
    navigate(status.value.access ? 'deck' : 'permission')
    busy.value = false
    if (status.value.access) await refresh()
    if (!error.value) message('PC paired')
  } catch (e) {
    error.value = e.message
  } finally { busy.value = false }
}

// Predecode the next cards and the previous skip. Keep only metadata for older skips.
watch(previews, (items, previous) => {
  for (const item of previous) {
    if (!items.includes(item)) delete item.preview
  }
  for (const item of items) {
    if (item.preview || item.loading) continue
    item.loading = true
    phone.preview({ key: item.key }).then(async result => {
      if (!previews.value.includes(item)) return
      const image = new Image()
      image.src = result.url
      await image.decode()
      if (previews.value.includes(item)) {
        item.preview = result.url
        item.missing = false
      }
    }).catch(() => { item.missing = true }).finally(() => { item.loading = false })
  }
})

function goBack() {
  if (busy.value || playing.value || dialog.value || screen.value !== 'deck') return
  lastSwipe = Date.now()
  error.value = notice.value = ''
  if (!rewind(deck)) message(deck.cursor < 0 ? 'No skipped items yet' : 'Oldest available skip')
}

async function decide(action) {
  if (!card.value || playing.value || busy.value || dialog.value || screen.value !== 'deck') return
  if (action === 'move' && !status.value.address) return showPair()
  const item = card.value
  if (!item.preview && !item.missing) return
  lastSwipe = Date.now()
  error.value = notice.value = ''
  const recovered = deck.cursor >= 0
  const reviewed = advance(deck, action)
  recordReview(stats, recovered, action)
  const album = albums.value.find(entry => entry.id === item.album)
  if (!recovered && album) album.remaining--
  if (card.value) exitDirection.set(item.key, action === 'move' ? 1 : -1)
  if (!reviewed) return
  try {
    await phone.review({ key: item.key, backup: action === 'move' })
    if (action === 'move') poll()
  } catch (e) {
    await refresh()
    error.value = e.message
    return
  }
  if (!deck.cards.length) await refresh()
}

// Advance the deck immediately while the previous card finishes its animation.
function leave(element, done) {
  const key = element.dataset.key
  const sign = exitDirection.get(key)
  exitDirection.delete(key)
  if (!sign || matchMedia('(prefers-reduced-motion: reduce)').matches) return done()
  element.style.zIndex = 3
  element.setAttribute('aria-hidden', 'true')
  const motion = element.animate([
    { transform: element.style.transform },
    { transform: 'translateX(' + sign * 115 + '%) rotate(' + sign * 9 + 'deg)' }
  ], { duration: 165, easing: 'cubic-bezier(.22,.72,.4,1)' })
  motion.onfinish = motion.oncancel = done
}

async function poll() {
  clearTimeout(timer)
  if (document.hidden) return
  if (polling) {
    pollAgain = true
    return
  }
  pollAgain = false
  polling = true
  try {
    // A tab change during a native query can otherwise replace visible rows with counts.
    let details, snapshot
    do {
      details = screen.value === 'queue'
      snapshot = await phone.transfers({ details })
    } while (details !== (screen.value === 'queue') && !document.hidden)
    if ((!queue.value.waiting && snapshot.waiting) || (queue.value.active && !snapshot.active)) nextProbe = 0
    queue.value = snapshot
    probe()
    if (shouldClean({
      enabled: status.value.auto, automatic: snapshot.automatic, hidden: document.hidden,
      dragging: dragging.value, idle: !busy.value && Date.now() - lastSwipe > 750 && screen.value === 'deck',
      confirming: playing.value || cleaning.value || !!dialog.value
    })) cleanup(true)
  } catch (e) {
    error.value = e.message
  } finally {
    polling = false
    if (!document.hidden) timer = setTimeout(poll, pollAgain ? 0 : pollDelay(queue.value))
  }
}

async function cleanup(automatic) {
  if (cleaning.value) return
  cleaning.value = true
  try {
    const result = await phone.removeSaved({ automatic, ids: automatic ? [] : selection.value })
    if (result?.removed && !automatic) message('Removed ' + result.count + ' backed-up ' + (result.count === 1 ? 'file' : 'files'))
    else if (result && !result.removed) message('Originals kept on your phone')
  } catch (e) {
    error.value = e.message
  } finally {
    cleaning.value = false
    if (!deck.cards.length && stats.remaining && screen.value === 'deck') await refresh()
    if (!automatic) poll()
  }
}

function reviewSaved(action) {
  selection.value = action === 'delete' ? removable.value : verifiedIds(queue.value.items, Infinity)
  if (selection.value.length) dialog.value = action
}

async function confirm() {
  const action = dialog.value
  if (action === 'batch') return queueSkipped(selection.value)
  dialog.value = ''
  error.value = ''
  try {
    if (action === 'forget') {
      status.value = await phone.forget()
      storage.value = {}
      nextProbe = 0
      message('PC forgotten on this phone')
    } else if (action === 'delete') await cleanup(false)
    else if (action === 'keep') await phone.keep({ ids: selection.value })
    else {
      status.value = await phone.setAutomatic({ enabled: action === 'enable' })
      if (action === 'enable' && !status.value.auto) message('Automatic deletion remains off')
    }
    poll()
  } catch (e) { error.value = e.message }
}

async function queueAction(id) {
  try {
    if (id) await phone.keep({ id })
    else await phone.retry()
    await poll()
  } catch (e) { error.value = e.message }
}

async function openMedia() {
  if (!card.value || playing.value || busy.value || dialog.value) return
  playing.value = true
  error.value = ''
  try {
    await phone.openMedia({ key: card.value.key })
  } catch (e) {
    error.value = e.message
  } finally {
    playing.value = false
  }
}

function resetDrag() {
  dragging.value = false
  delta.value = pull.value = 0
  intent.value = null
  pointer = null
}

function start(event) {
  if (!event.isPrimary) return resetDrag()
  if (playing.value || busy.value || dialog.value) return
  if (!card.value && event.target.closest('button')) return
  event.currentTarget.setPointerCapture(event.pointerId)
  pointer = { id: event.pointerId, x: event.clientX, y: event.clientY, key: card.value?.key }
  dragging.value = true
}

function drag(event) {
  if (event.pointerId !== pointer?.id) return
  const dx = event.clientX - pointer.x
  const dy = event.clientY - pointer.y
  const vertical = Math.abs(dy) > Math.abs(dx)
  delta.value = vertical ? 0 : dx
  pull.value = vertical ? Math.min(64, Math.max(0, dy * .4)) : 0
  const action = direction(dx, dy, event.currentTarget.clientWidth)
  const ready = action === 'rewind' ? canRewind.value : card.value?.preview || card.value?.missing
  intent.value = ready ? action : null
  if (intent.value && !pointer.ticked) {
    pointer.ticked = true
    phone.threshold().catch(() => {}) // Optional, respects device haptics settings.
  }
}

function finish(event) {
  if (event.pointerId !== pointer?.id) return
  const { x, y, key } = pointer
  resetDrag()
  if (event.type !== 'pointerup' || key !== card.value?.key) return
  const dx = event.clientX - x
  const dy = event.clientY - y
  const action = direction(dx, dy, event.currentTarget.clientWidth)
  if (action === 'rewind') goBack()
  else if (action) decide(action)
  else if (mediaTap(dx, dy)) openMedia()
}

async function visibility() {
  if (document.hidden) {
    clearTimeout(timer)
    resetDrag()
    return
  }
  nextProbe = 0
  if (screen.value !== 'pair' && !cleaning.value) await refresh()
  poll()
}

onMounted(async () => {
  if (!native) return
  document.addEventListener('visibilitychange', visibility)
  await refresh()
  pairLink = await phone.addListener('pairLink', showPair)
  await poll()
})
onUnmounted(() => {
  clearTimeout(timer)
  clearTimeout(messageTimer)
  pairLink?.remove()
  document.removeEventListener('visibilitychange', visibility)
})
</script>

<template>
  <main>
    <header v-if="screen !== 'start'">
      <img :src="icon" width="31" height="31" alt="">
      <h1>Swipe Backup</h1>
      <button v-if="status.access && screen !== 'pair'" class="pair-link" :disabled="busy" :class="{ connected: storage.online }" @click="showPair()">
        <Icon name="pc"/>{{ connection }}
      </button>
    </header>
    <p v-if="screen === 'deck' && (lowSpace(storage.free) || lowSpace(storage.phone))" role="alert">
      Low space on {{ lowSpace(storage.free) ? 'PC' : 'phone' }} · {{ size(lowSpace(storage.free) ? storage.free : storage.phone) }} free
    </p>
    <p v-if="error" role="alert" @click="error = ''">{{ error }}</p>
    <p v-if="notice" role="status">{{ notice }}</p>

    <section v-if="screen === 'start'" class="intro startup">
      <div class="mark" :class="{ loading: native }"><img :src="icon" width="68" height="68" alt=""></div>
      <h1>Swipe Backup</h1>
      <p role="status">{{ native ? 'Opening your library…' : 'Open the Android app to review your photos and videos.' }}</p>
    </section>

    <section v-else-if="screen === 'permission'" class="intro">
      <div class="mark"><Icon name="deck"/></div>
      <h2>Make room for more</h2>
      <p>Swipe left to keep a photo or video. Swipe right to back it up. Swipe down to revisit a skip.</p>
      <b v-if="status.address">Paired with {{ status.address }}</b>
      <p>Allow access to preview your library and copy original files, including location metadata.</p>
      <q-btn unelevated color="primary" no-caps :loading="busy" label="Choose photos and videos" @click="refresh(true)" />
      <q-btn v-if="denied || error" flat no-caps label="Open app settings" @click="phone.settings()" />
    </section>

    <form v-else-if="screen === 'pair'" @submit.prevent="pair">
      <div class="mark"><Icon name="pc"/></div>
      <h2>{{ fingerprint ? 'Verify your PC' : 'Pair your PC' }}</h2>
      <template v-if="!fingerprint">
        <p>Open Swipe Backup on your PC. Use the address shown on the same Wi-Fi network.</p>
        <q-input v-model="address" outlined label="PC address" placeholder="192.168.1.10:47821"
                 autocomplete="off" autocapitalize="none" :disable="busy" />
        <q-btn unelevated no-caps color="primary" type="submit" label="Check fingerprint" :loading="busy" />
      </template>
      <template v-else>
        <p>Compare these four groups with the fingerprint on your PC. Cancel if any differ.</p>
        <strong class="fingerprint">{{ fingerprint }}</strong>
        <label class="verify"><input type="checkbox" v-model="matches" :disabled="busy">The fingerprints match</label>
        <q-input v-model="pin" outlined type="password" inputmode="numeric" maxlength="6"
                 autocomplete="off" label="One-time PIN" :disable="busy || !matches" />
        <q-btn unelevated no-caps color="primary" type="submit" label="Trust this PC" :loading="busy"
               :disable="!matches || !/^[0-9]{6}$/.test(pin)" />
      </template>
      <q-btn flat no-caps label="Cancel" :disable="busy" @click="pin = ''; navigate(status.access ? 'deck' : 'permission')" />
    </form>

    <section v-else-if="screen === 'albums'" class="gallery">
      <div class="library-heading">
        <button aria-label="Back to Review" @click="navigate('deck')"><Icon name="left"/></button>
        <h2>Choose albums</h2>
      </div>
      <div class="page">
        <p>Choose one or more folders. Counts show files left to review.</p>
        <div class="panel">
          <button class="rowlink" :aria-pressed="!draft.length" @click="draft = []">
            <Icon name="deck"/><span>All albums<small>Include new folders automatically</small></span>
            <Icon v-if="!draft.length" name="check"/>
          </button>
          <label v-for="album in albums" :key="album.id" class="rowlink">
            <input type="checkbox" v-model="draft" :value="album.id">
            <span>{{ albumTitle(album.id) }}<small>{{ album.id.replace('external_primary:', '') }}</small></span>
            <b>{{ album.remaining }}</b>
          </label>
        </div>
      </div>
      <div class="gallery-footer"><q-btn unelevated no-caps color="primary" :label="'Review · ' + albumLabel(draft)" @click="applyAlbums"/></div>
    </section>

    <Gallery v-else-if="screen === 'gallery'" :total="stats.kept" :label="albumLabel(filters)"
             :paired="!!status.address" :busy="busy" :revision="revision"
             @back="navigate('deck')" @pair="showPair()" @queue="queueSkipped"/>

    <section v-else-if="screen === 'deck'" class="deck" aria-label="Review">
      <span class="review-announcement" role="status" aria-atomic="true">
        {{ card ? (deck.cursor >= 0 ? 'Rewound. ' : '') + (card.video ? 'Video ' : 'Photo ') + card.name + '. ' + stats.remaining + ' left.' : busy ? 'Loading' : 'All caught up' }}
      </span>
      <div class="library-bar">
        <button :disabled="busy || cleaning" @click="draft = filters.filter(id => albums.some(a => a.id === id)); navigate('albums')">
          <span>{{ albumLabel(filters) }}</span><Icon name="next"/>
        </button>
        <small>{{ stats.remaining }} left</small>
        <button :disabled="busy || cleaning" @click="openGallery"><Icon name="grid"/>Skipped {{ stats.kept }}</button>
      </div>
      <template v-if="card">
        <div class="stage" role="group" tabindex="0" aria-label="Swipe left to keep, right to back up, down to rewind. Tap to open."
            @keydown.down.self.prevent="!$event.repeat && goBack()" @keydown.enter.self.prevent="!$event.repeat && openMedia()"
            @keydown.left.self.prevent="!$event.repeat && decide('keep')" @keydown.right.self.prevent="!$event.repeat && decide('move')"
            @pointerdown="start" @pointermove="drag" @pointerup="finish" @pointercancel="finish" @lostpointercapture="finish">
          <TransitionGroup :css="false" @leave="leave">
            <article v-for="(item, i) in photos.slice(0,2)" :key="item.key" :data-key="item.key"
                :class="[{ dragging: dragging && !i, behind: i, recovered: !i && deck.cursor >= 0 }, !i && intent]" :aria-hidden="!!i"
                :style="i ? {} : { transform: 'translate('+delta+'px,'+pull+'px) rotate('+delta/42+'deg)' }">
              <div class="media">
                <img v-if="item.preview" :src="item.preview" :alt="item.name" draggable="false">
                <span v-else-if="item.missing && !item.video">Preview unavailable</span>
                <div v-else-if="!item.video" class="mark loading" aria-label="Loading preview"><Icon name="deck"/></div>
                <button v-if="!i && !item.video" class="open-photo" :aria-label="'Open photo ' + item.name" @click.stop="openMedia"></button>
                <button v-if="!i && item.video" class="play" aria-label="Play video" @click.stop="openMedia">
                  <Icon name="play"/>
                </button>
              </div>
              <div class="meta">
                <div><h2>{{ date.format(item.modified) }}</h2><bdi>{{ item.name }}</bdi></div>
                <button v-if="!i && deck.cursor >= 0" class="resume" @pointerdown.stop @click.stop="decide('keep')">
                  <Icon name="refresh"/> Resume
                </button>
                <small v-else><Icon :name="item.video ? 'video' : 'deck'"/>{{ size(item.bytes) }}</small>
              </div>
              <strong v-if="!i && intent" :class="intent">
                <Icon :name="intent === 'rewind' ? 'down' : intent === 'move' ? 'pc' : 'deck'"/>{{ hint }}
              </strong>
            </article>
          </TransitionGroup>
        </div>
        <div class="hints" :class="{ tappable: reviewButtons }">
          <button v-if="reviewButtons" :disabled="busy || playing || !(card.preview || card.missing)" @click="decide('keep')">
            <Icon name="left"/>Keep
          </button>
          <span v-else><Icon name="left"/>Keep</span>
          <button :disabled="!canRewind" @click="goBack"><Icon name="down"/>Rewind</button>
          <button v-if="reviewButtons" :disabled="busy || playing || !(card.preview || card.missing)" @click="decide('move')">
            Back up<Icon name="right"/>
          </button>
          <span v-else>Back up<Icon name="right"/></span>
        </div>
      </template>
      <div v-else class="empty end" @pointerdown="start" @pointermove="drag"
           @pointerup="finish" @pointercancel="finish" @lostpointercapture="finish">
        <q-spinner v-if="busy" size="32px" />
        <template v-else>
          <Icon name="check"/>
          <h2>All caught up</h2>
          <p>{{ queue.waiting ? 'Backups paused. Check Queue.' : queue.queued ? 'Backups are still running.' : 'No more files to review.' }}</p>
          <button v-if="canRewind" class="last-skip" :class="{ ready: intent }" @click="goBack">
            <Icon name="down"/> Rewind last skip
          </button>
          <q-btn flat no-caps label="Refresh library" @click="refresh()" />
        </template>
      </div>
    </section>

    <section v-else-if="screen === 'settings'" class="page">
      <h2>Settings</h2>
      <div class="panel">
        <button class="rowlink" @click="showPair()"><Icon name="pc"/><span>Backup PC<small>{{ status.address || 'Pair this phone' }}</small></span><Icon name="next"/></button>
        <button v-if="status.device" class="rowlink" @click="dialog = 'forget'">
          <Icon name="pc"/><span>Forget PC<small>Phone ID · {{ status.device }}</small></span>
        </button>
        <button class="rowlink" @click="refresh(true)"><Icon name="deck"/><span>Photo access<small>{{ status.limited ? 'Selected photos and videos' : 'All photos and videos' }}</small></span><Icon name="next"/></button>
        <button class="rowlink" @click="refresh().then(ok => ok && message('Library refreshed'))"><Icon name="refresh"/>Refresh library</button>
      </div>
      <div class="panel">
        <label class="switch">Review buttons
          <q-toggle v-model="reviewButtons" color="primary" aria-label="Review buttons"/>
        </label>
        <p>Turn the Keep and Back up hints into buttons. You can still swipe.</p>
      </div>
      <h3>After backup</h3>
      <div class="panel">
        <label class="switch">Delete automatically
          <q-toggle color="primary" :disable="!status.supportsAuto" :model-value="!!status.auto"
             aria-label="Delete automatically" @update:model-value="value => { dialog = value ? 'enable' : 'disable'; if (!value) confirm() }" />
        </label>
        <p v-if="!status.supportsAuto">Android 11 requires confirmation. Remove verified originals together from Queue.</p>
        <p v-else>{{ status.auto ? 'New backups, including button taps and gallery selections, permanently remove the original after the app compares both copies again. Return to Review to finish pending removals.' : 'Keep originals until you choose to remove verified backups in Queue.' }}</p>
      </div>
      <details class="panel privacy">
        <summary>Permissions and privacy<Icon name="down"/></summary>
        <p>Photo access lets you review and send selected files. Original files may include GPS coordinates and camera details. The app does not track your live location.</p>
        <p>The paired PC receives original files, names, album labels, dates and phone free space. Protect the backup folder. Files are encrypted in transit and saved in their original format.</p>
        <p>Media management is optional. Turn off Delete automatically to cancel pending automatic removals. Choose Keep copies to clear saved entries without deleting files.</p>
      </details>
      <Updates class="panel" :version="version" :open-releases="() => phone.openReleases()" />
    </section>

    <section v-else class="page">
      <h2>Backup queue</h2>
      <p>{{ queue.queued }} pending · {{ queue.saved }} saved · {{ queue.failed }} failed</p>
      <div class="panel capacity">
        <div v-for="(bytes, label) in { Phone: storage.phone, PC: storage.free }" :key="label" :class="{ warning: lowSpace(bytes) }">
          <small>{{ label }} · {{ lowSpace(bytes) ? 'Low space' : 'Free space' }}</small>
          <strong>{{ bytes >= 0 ? size(bytes) : '—' }}</strong>
        </div>
      </div>
      <p v-if="storage.issue" role="alert">{{ storage.issue }}</p>
      <p v-if="queue.waiting" class="paused">{{ queue.waiting }} paused · Backups resume when the original PC reconnects. Pair again if access was revoked.</p>
      <div v-if="queue.active" class="live">
        <strong>{{ transferStats(queue) }}</strong>
        <span>{{ queue.progress }}%</span>
        <q-linear-progress aria-label="Backup progress" :value="queue.progress/100" />
      </div>
      <p v-if="cleaning" role="status">Checking originals and PC copies…</p>
      <div class="panel" v-if="queue.saved">
        <h3>Saved on PC</h3>
        <p v-if="queue.legacy" class="warning">“Size only” entries have older receipts. Removal requires a fresh checksum match.</p>
        <p>{{ queue.saved }} {{ queue.saved === 1 ? 'original is' : 'originals are' }} still on your phone.</p>
        <p v-if="!removable.length">Pair with the original PC to check and remove originals.</p>
        <p v-else>Keep the paired PC connected. Both copies must match before removal.</p>
        <div class="tools">
          <q-btn no-caps outline color="negative" :disable="cleaning || !removable.length" :label="removable.length < queue.saved ? 'Remove ' + removable.length + ' for this PC' : 'Remove originals'" @click="reviewSaved('delete')" />
          <q-btn no-caps flat color="primary" :disable="cleaning" label="Keep copies" @click="reviewSaved('keep')" />
        </div>
      </div>
      <p v-if="queue.failed && !retryable">Pair with the original PC to retry these backups.</p>
      <q-btn v-if="retryable" no-caps outline color="primary" label="Retry failed on paired PC" @click="queueAction()" />
      <div v-if="!queue.items.length && !queue.queued && !queue.failed && !queue.saved" class="empty">
        <Icon name="queue"/><h3>Queue is empty</h3><p>Swipe right on a photo or video to back it up.</p>
      </div>
      <div class="job" v-for="job in queue.items" :key="job.id">
        <div><bdi>{{ job.name }}</bdi><small>{{ job.pc }}</small></div>
        <span class="job-status" :class="job.legacy ? 'legacy' : job.state">{{ job.duplicate ? 'Already on PC' : job.legacy ? 'Size only' : job.id === queue.active ? queue.progress+'%' : {saved:'Verified',queued:'Queued',waiting:'Paused',failed:'Failed'}[job.state] }}</span>
        <q-btn v-if="job.state === 'waiting'" flat no-caps label="Keep on phone" @click="queueAction(job.id)" />
        <template v-if="job.error"><p>{{ job.error }} Original kept.</p>
          <q-btn flat no-caps label="Dismiss" @click="queueAction(job.id)" />
        </template>
      </div>
    </section>
    <nav aria-label="Main" v-if="['deck','queue','settings'].includes(screen)">
      <button v-for="page in ['deck','queue','settings']" :key="page" @click="navigate(page)"
           :aria-current="screen === page ? 'page' : undefined">
        <span class="nav-icon"><Icon :name="page"/></span>
        <span>{{ page === 'deck' ? 'Review' : page === 'queue' ? queueLabel : 'Settings' }}</span>
      </button>
    </nav>

    <q-dialog aria-labelledby="confirm-title" :model-value="!!dialog" @hide="dialog = ''">
      <div class="confirm">
        <template v-if="dialog === 'forget'">
          <h3 id="confirm-title">Forget this PC?</h3>
          <p>This removes the pairing on this phone and disables automatic deletion. For full revocation, also remove phone {{ status.device }} in desktop Settings.</p>
        </template>
        <template v-else-if="dialog === 'enable'">
          <h3 id="confirm-title">Delete after verification?</h3>
          <p>For new swipes, button taps and gallery backups, permanently delete the phone original only after both copies pass a fresh size and checksum check. Keep the PC connected. Allow media management in Android settings to skip individual prompts.</p>
          <p>Transfers are encrypted. Make sure you trust the paired PC.</p>
        </template>
        <template v-else-if="dialog === 'batch'">
          <h3 id="confirm-title">Back up {{ selection.length }} and remove originals?</h3>
          <p>Automatic deletion is on. Each original will be permanently removed from this phone after verification on the PC.</p>
        </template>
        <template v-else-if="dialog === 'delete'">
          <h3 id="confirm-title">Remove {{ selection.length }} originals?</h3>
          <p>The app will compare each original with the paired PC before permanently deleting it from your phone. If a check fails, the entire batch stays on your phone.</p>
        </template>
        <template v-else><h3 id="confirm-title">Keep copies on this phone?</h3><p>Clear {{ selection.length }} saved backups from the list without deleting any files.</p></template>
        <div class="tools">
          <q-btn flat no-caps label="Cancel" @click="dialog = ''"/>
          <q-btn unelevated no-caps :color="dialog === 'delete' ? 'negative' : 'primary'" :label="dialog === 'forget' ? 'Forget' : dialog === 'batch' ? 'Back up' : dialog === 'enable' ? 'Enable' : dialog === 'delete' ? 'Remove' : 'Keep copies'" @click="confirm"/>
        </div>
      </div>
    </q-dialog>
  </main>
</template>
