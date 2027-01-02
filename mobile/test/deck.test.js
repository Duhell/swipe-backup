import test from 'node:test'
import assert from 'node:assert/strict'
import { pollDelay, transferStats, lowSpace, albumLabel, groupSkipped, recordReview, advance, currentCard, rewind, mediaTap, direction, verifiedIds, shouldClean, transferLabel, size } from '../src/deck.js'

test('taps, short drags and vertical scrolling cannot send a file', () => {
  assert.equal(direction(0, 0, 320), null)
  assert.equal(direction(68, 4, 320), null)
  assert.equal(direction(90, 120, 320), null)
  assert.equal(direction(-130, 10, 360), 'keep')
  assert.equal(direction(130, 10, 360), 'move')
})

test('automatic cleanup requires eligible receipts, opt-in and a free foreground deck', () => {
  const base = { enabled: true, automatic: 2, idle: true }
  assert.equal(shouldClean(base), true)
  for (const change of [{ enabled: false }, { automatic: 0 }, { hidden: true }, { idle: false },
    { confirming: true }, { dragging: true }]) {
    assert.equal(shouldClean({ ...base, ...change }), false)
  }
})

test('queue reports progress, failures, and verified backups separately', () => {
  assert.equal(transferLabel({ queued: 4, active: 6, progress: 33 }), '4 queued · 33%')
  assert.equal(transferLabel({ failed: 2, saved: 5 }), '2 failed')
  assert.equal(transferLabel({ saved: 2 }), 'Queue · 2')
})

test('labels include sizes beyond the 32-bit boundary', () => {
  assert.equal(size(45), '45 B')
  assert.equal(size(12 * 1024 * 1024), '12.0 MB')
  assert.equal(size(5 * 1024 ** 3), '5.0 GB')
})

test('manual removal freezes only the verified items seen at confirmation', () => {
  const jobs = ['queued', 'saved', 'failed', 'saved'].map((state, id) => ({ state, id }))
  const confirmed = verifiedIds(jobs, 100)
  jobs[0].state = 'saved'
  assert.deepEqual(confirmed, [1, 3])
  assert.deepEqual(verifiedIds(jobs, 2), [0, 1])
})

test('tap opens media but a drag cannot open the viewer', () => {
  assert.equal(mediaTap(1, 2), true)
  assert.equal(mediaTap(7, 8), false)
  assert.equal(mediaTap(-145, 5), false)
  assert.equal(mediaTap(145, 5), false)
  assert.equal(mediaTap(0, 50), false)
})

test('down requires deliberate vertical movement and rejects diagonals and upward flicks', () => {
  assert.equal(direction(4, 85, 360), 'rewind')
  assert.equal(direction(0, 44, 360), null)
  assert.equal(direction(0, -115, 360), null)
  assert.equal(direction(97, 98, 360), null)
  assert.equal(direction(98, 97, 360), null)
  assert.equal(direction(8, 105, 800), 'rewind')
})

function review(keys) {
  return { cards: Array.from(keys, key => ({ key })), skipped: [], cursor: -1 }
}

test('rewind D, C and B, queue only B, then resume at E', () => {
  const deck = review('ABCDE')
  for (const key of 'ABCD') assert.equal(advance(deck, 'keep').key, key)
  for (const key of 'DCB') {
    assert.ok(rewind(deck))
    assert.equal(currentCard(deck).key, key)
  }
  assert.equal(advance(deck, 'move').key, 'B')
  assert.equal(currentCard(deck).key, 'E')
  assert.deepEqual(deck.skipped.map(item => item.key), ['D', 'C', 'A'])
})

test('returning from rewind preserves skips and never replays a queued item', () => {
  const deck = review('ABC')
  assert.equal(rewind(deck), false)
  advance(deck, 'keep')
  advance(deck, 'move')
  assert.ok(rewind(deck))
  assert.equal(currentCard(deck).key, 'A')
  assert.equal(rewind(deck), false)
  assert.equal(advance(deck, 'keep'), undefined)
  assert.equal(currentCard(deck).key, 'C')
  assert.equal(deck.skipped.length, 1)
})

test('last 50 skips work after a page refill and on the empty deck', () => {
  const deck = review(Array.from({length: 50}, (_, i) => i))
  while (deck.cards.length) advance(deck, 'keep')
  deck.cards = [{key: 50}, {key: 51}]
  advance(deck, 'keep')
  advance(deck, 'move')
  assert.equal(currentCard(deck), undefined)
  for (let i = 50; i >= 1; i--) {
    assert.ok(rewind(deck))
    assert.equal(currentCard(deck).key, i)
  }
  assert.equal(rewind(deck), false)
  assert.equal(advance(deck, 'move').key, 1)
  assert.equal(currentCard(deck), undefined)
  assert.equal(deck.skipped.length, 49)
})

test('album labels distinguish all, one folder and multiple selected folders', () => {
  assert.equal(albumLabel([]), 'All albums')
  assert.equal(albumLabel(['external_primary:DCIM/Camera/']), 'Camera')
  assert.equal(albumLabel(['sd:Pictures/Screenshots/', 'external_primary:Download/']), '2 albums')
})

test('gallery groups skips by local modification day in library order', () => {
  const fmt = new Intl.DateTimeFormat('en-US', { timeZone: 'Asia/Manila', dateStyle: 'medium' })
  const files = ['2027-01-02T01:00Z', '2027-01-01T16:00Z', '2027-01-01T15:59Z']
    .map(value => ({ modified: Date.parse(value) }))
  assert.deepEqual(groupSkipped(files, fmt), [
    ['Jan 2, 2027', files.slice(0, 2)], ['Jan 1, 2027', files.slice(2)]
  ])
})

test('remaining count spans pages and rewind does not count the same card twice', () => {
  const stats = { remaining: 51, kept: 0 }
  for (let i = 0; i < 50; i++) recordReview(stats, false, 'keep')
  recordReview(stats, true, 'keep')
  assert.deepEqual(stats, { remaining: 1, kept: 50 })
  recordReview(stats, true, 'move')
  recordReview(stats, false, 'move')
  assert.deepEqual(stats, { remaining: 0, kept: 49 })
})

test('transfer estimates handle connection, file verification and slow uploads', () => {
  assert.equal(transferStats({ speed: 0 }), 'Connecting…')
  assert.equal(transferStats({ progress: 100, speed: 0 }), 'Verifying…')
  assert.equal(transferStats({ speed: 1024, remaining: 1300 }), '1.0 KB/s · 2s left')
  assert.equal(transferStats({ speed: 1024, remaining: 61000 }), '1.0 KB/s · 1 min left')
  assert.equal(transferLabel({ waiting: 3 }), '3 paused')
})

test('unknown capacity is distinct from a full disk', () => {
  assert.equal(lowSpace(-1), false)
  assert.equal(lowSpace(undefined), false)
  assert.equal(lowSpace(0), true)
  assert.equal(lowSpace(1024 ** 3 - 1), true)
  assert.equal(lowSpace(1024 ** 3), false)
  assert.equal(size(1024 ** 4), '1.0 TB')
})

test('idle queues back off while transfers and automatic cleanup stay responsive', () => {
  assert.equal(pollDelay({ saved: 10 }), 4000)
  assert.equal(pollDelay({ waiting: 1 }), 1500)
  for (const key of ['queued', 'active', 'automatic']) {
    assert.equal(pollDelay({ waiting: 1, [key]: 1 }), 700)
  }
})

test('cleanup selects only saved jobs for the paired PC, while Keep copies can clear all', () => {
  const jobs = Array.from({ length: 250 }, (_, id) => ({ id, state: 'saved', paired: id % 2 === 1 }))
  jobs[1].state = 'failed'
  const batch = verifiedIds(jobs, 100, true)
  assert.equal(batch.length, 100)
  assert.equal(batch[0], 3)
  assert.equal(batch.at(-1), 201)
  assert.equal(verifiedIds(jobs, Infinity).length, 249)
})
