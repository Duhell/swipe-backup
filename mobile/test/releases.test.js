import test from 'node:test'
import assert from 'node:assert/strict'
import { checkRelease, newerVersion } from '../../shared/releases.mjs'

const stable = tag_name => ({ tag_name, draft: false, prerelease: false })
test('release checks compare all three numbers and never suggest a downgrade', () => {
  for (const tag of ['v0.9.1','v0.10.0','v1.0.0'])
    assert.equal(newerVersion('0.9.0', stable(tag)), tag)
  for (const tag of ['v0.9.0','v0.8.99','v0.0.1'])
    assert.equal(newerVersion('0.9.0', stable(tag)), null)
})

test('unexpected responses cannot become updates', () => {
  for (const release of [null, {}, { ...stable('v1.0.0'), prerelease: true },
    { ...stable('v1.0.0'), draft: true }, ...['v2.0.0-rc','1.0','v1.00.0','v1.0.0/path','v999999999999999999.0.0'].map(stable)])
    assert.throws(() => newerVersion('0.9.0', release))
})

test('checks only the public release endpoint and ignores remote links', async () => {
  let url, options
  const result = await checkRelease('0.9.0', async (endpoint, config) => {
    url = endpoint
    options = config
    return Response.json({ ...stable('v1.0.0'), html_url: 'https://example.org' })
  })
  assert.equal(url, 'https://api.github.com/repos/Duhell/swipe-backup/releases/latest')
  assert.equal(options.credentials, 'omit')
  assert.equal(options.referrerPolicy, 'no-referrer')
  assert.equal(options.redirect, 'error')
  assert.equal(options.body, undefined)
  assert.deepEqual(result, { message: 'Swipe Backup v1.0.0 is available.', showLink: true })
  assert.equal((await checkRelease('1.0.0', async () => Response.json(stable('v1.0.0')))).showLink, false)
})

test('timeouts, invalid responses, rate limits and outages allow manual retry', async () => {
  for (const request of [async () => new Response('oops'), async () => new Response('', {status: 503}),
    async () => { throw Error('offline') },
    (_, { signal }) => new Promise((_, reject) => signal.addEventListener('abort', reject))]) {
    const result = await checkRelease('0.9.0', request, 5)
    assert.match(result.message, /try again/)
    assert.equal(result.showLink, true)
  }
  const limited = await checkRelease('0.9.0', async () => new Response('', {status: 429}))
  assert.match(limited.message, /limited/)
})
