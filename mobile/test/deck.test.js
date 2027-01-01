import test from 'node:test'
import assert from 'node:assert/strict'
import { videoTap, direction, verifiedIds, shouldClean, transferLabel, size } from '../src/deck.js'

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

test('only a tap on a video opens playback', () => {
  assert.equal(videoTap(1, 2, true), true)
  assert.equal(videoTap(1, 2, false), false)
  assert.equal(videoTap(7, 8, true), false)
  assert.equal(videoTap(-145, 5, true), false)
  assert.equal(videoTap(145, 5, true), false)
})
