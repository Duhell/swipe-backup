export function direction(dx, dy, width) {
  // A diagonal pull should never accidentally queue a file.
  if (dy >= Math.min(90, Math.max(58, width * 0.18)) && dy > Math.abs(dx) * 1.5) return 'rewind'
  if (Math.abs(dx) < Math.max(54, width * 0.24) || Math.abs(dx) < Math.abs(dy) * 1.2) return null
  return dx > 0 ? 'move' : 'keep'
}

export function size(bytes) {
  const unit = Math.min(4, Math.max(0, Math.floor(Math.log2(bytes) / 10)))
  return (bytes / 1024 ** unit).toFixed(unit ? 1 : 0) + ' ' + ['B', 'KB', 'MB', 'GB', 'TB'][unit]
}

export function verifiedIds(items, limit, pairedOnly = false) {
  return items.filter(item => item.state === 'saved' && (!pairedOnly || item.paired)).slice(0, limit).map(item => item.id)
}

export function shouldClean({ enabled, automatic, hidden, dragging, idle, confirming }) {
  return enabled && automatic > 0 && !hidden && !dragging && idle && !confirming
}

export function transferLabel({ queued, failed, saved, progress, active, waiting }) {
  if (queued) return active ? `${queued} queued · ${progress}%` : `${queued} queued`
  if (waiting) return `${waiting} paused`
  if (failed) return `${failed} failed`
  if (saved) return `Queue · ${saved}`
  return 'Queue'
}

export function mediaTap(dx, dy) {
  return Math.hypot(dx, dy) < 10
}

// Rewind is a cursor over skipped items. The forward deck stays at the resume point.
export function currentCard(deck) {
  return deck.skipped[deck.cursor] ?? deck.cards[0]
}

export function rewind(deck) {
  if (deck.cursor + 1 >= deck.skipped.length) return false
  deck.cursor++
  return true
}

export function advance(deck, action) {
  const item = currentCard(deck)
  if (!item || !['move', 'keep'].includes(action)) return
  if (deck.cursor >= 0) {
    if (action === 'move') deck.skipped.splice(deck.cursor, 1)
    deck.cursor = -1
    if (action === 'keep') return // Already marked as kept in the library.
  } else {
    deck.cards.shift()
    if (action === 'keep') {
      deck.skipped.unshift(item)
      if (deck.skipped.length > 50) deck.skipped.pop()
    }
  }
  return item
}

export function albumTitle(id) {
  const path = id.slice(id.indexOf(':') + 1).split('/').filter(Boolean)
  return path.at(-1) || 'Storage root'
}

export function albumLabel(ids) {
  return ids.length === 0 ? 'All albums' : ids.length === 1 ? albumTitle(ids[0]) : ids.length + ' albums'
}

export function groupSkipped(items, formatter) {
  const days = new Map()
  for (const item of items) {
    const day = formatter.format(item.modified)
    if (!days.has(day)) days.set(day, [])
    days.get(day).push(item)
  }
  return [...days]
}

export function recordReview(stats, recovered, action) {
  if (!recovered) stats.remaining--
  if (!recovered && action === 'keep') stats.kept++
  if (recovered && action === 'move') stats.kept--
}


export function transferStats({ speed, remaining, progress }) {
  if (progress === 100) return 'Verifying…'
  if (!speed) return 'Connecting…'
  const seconds = Math.ceil(remaining / speed)
  return size(speed) + '/s · ' + (seconds < 60 ? seconds + 's' : Math.ceil(seconds / 60) + ' min') + ' left'
}

export function lowSpace(bytes) {
  return Number.isFinite(bytes) && bytes >= 0 && bytes < 1024 ** 3
}

// Active jobs and pending cleanup need quick feedback. Idle queues rarely change.
export function pollDelay(queue) {
  if (queue.active || queue.queued || queue.automatic) return 700
  return queue.waiting ? 1500 : 4000
}
