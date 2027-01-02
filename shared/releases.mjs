const endpoint = 'https://api.github.com/repos/Duhell/swipe-backup/releases/latest'

function parts(version) {
  if (typeof version !== 'string' || !/^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/.test(version))
    throw Error('Invalid version')
  const numbers = version.split('.').map(Number)
  if (!numbers.every(Number.isSafeInteger)) throw Error('Invalid version')
  return numbers
}

export function newerVersion(installed, release) {
  if (release?.draft !== false || release.prerelease !== false || !release.tag_name?.startsWith('v'))
    throw Error('Expected a stable release')
  const current = parts(installed)
  const latest = parts(release.tag_name.slice(1))
  for (let i = 0; i < 3; i++) {
    if (latest[i] !== current[i]) return latest[i] > current[i] ? release.tag_name : null
  }
  return null
}

// Manual checks only. Never follow URLs from the response or send local app state.
export async function checkRelease(installed, request = fetch, timeout = 10000) {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), timeout)
  try {
    const response = await request(endpoint, {
      signal: controller.signal, credentials: 'omit', redirect: 'error',
      referrerPolicy: 'no-referrer', cache: 'no-store'
    })
    if ([403, 429].includes(response.status))
      return { message: 'GitHub limited update checks. Try again later.', showLink: true }
    if (!response.ok) throw Error('GitHub unavailable')
    const next = newerVersion(installed, await response.json())
    return next
      ? { message: 'Swipe Backup ' + next + ' is available.', showLink: true }
      : { message: 'You’re up to date.', showLink: false }
  } catch {
    return { message: 'Couldn’t check GitHub. Check your connection and try again.', showLink: true }
  } finally {
    clearTimeout(timer)
  }
}
