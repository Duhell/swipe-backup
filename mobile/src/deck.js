export function direction(dx, dy, width) {
  if (Math.abs(dx) < Math.max(54, width * 0.24) || Math.abs(dx) < Math.abs(dy)) return null
  return dx > 0 ? 'move' : 'keep'
}

export function size(bytes) {
  const unit = Math.min(3, Math.max(0, Math.floor(Math.log2(bytes) / 10)))
  return (bytes / 1024 ** unit).toFixed(unit ? 1 : 0) + ' ' + ['B', 'KB', 'MB', 'GB'][unit]
}

export function verifiedIds(items, limit) {
  return items.filter(item => item.state === 'saved').slice(0, limit).map(item => item.id)
}

export function shouldClean({ enabled, automatic, hidden, dragging, idle, confirming }) {
  return enabled && automatic > 0 && !hidden && !dragging && idle && !confirming
}

export function transferLabel({ queued, failed, saved, progress, active }) {
  if (queued) return active ? `${queued} queued · ${progress}%` : `${queued} queued`
  if (failed) return `${failed} failed`
  if (saved) return `Queue · ${saved}`
  return 'Queue'
}

// A small tap can play a video. A cancelled swipe always leaves it alone.
export function videoTap(dx, dy, video) {
  return !!video && Math.hypot(dx, dy) < 10
}
