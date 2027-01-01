import { readFileSync, writeFileSync } from 'node:fs'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import { parseArgs } from 'node:util'

process.chdir(fileURLToPath(new URL('..', import.meta.url)))
const read = path => readFileSync(path, 'utf8')
const { positionals: [command, arg] } = parseArgs({ allowPositionals: true })
const current = JSON.parse(read('mobile/package.json')).version
const changelog = read('CHANGELOG.md')
const files = new Map()
function requireValid(condition, message) {
  if (!condition) throw Error(message)
}
const semver = /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/
requireValid(semver.test(current), 'Expected major.minor.patch in mobile/package.json')
const version = command === 'prepare' ? arg : current
requireValid(semver.test(version), 'Use prepare X.Y.Z or notes vX.Y.Z')

for (const app of ['mobile', 'desktop']) {
  for (const file of ['package.json', 'package-lock.json']) {
    const path = app + '/' + file
    const data = JSON.parse(read(path))
    for (const item of file === 'package.json' ? [data] : [data, data.packages['']]) {
      requireValid(item.version === current, 'Version mismatch in ' + path)
      item.version = version
    }
    files.set(path, JSON.stringify(data, null, 2) + '\n')
  }
}

function replace(path, pattern) {
  const text = read(path)
  requireValid(text.match(pattern)?.[2] === current, 'Version mismatch in ' + path)
  files.set(path, text.replace(pattern, (_, prefix) => prefix + version))
}
replace('desktop/src-tauri/tauri.conf.json', /("version": ")([^"]+)/)
replace('desktop/src-tauri/Cargo.toml', /(^version = ")([^"]+)/m)
replace('desktop/src-tauri/Cargo.lock', /(name = "swipe-backup"\r?\nversion = ")([^"]+)/)
const gradle = 'mobile/android/app/build.gradle'
replace(gradle, /(versionName ")([^"]+)/)
const heading = /^## (\d+\.\d+\.\d+) - \d{4}-\d{2}-\d{2}$/gm
const entries = [...changelog.matchAll(heading)]
requireValid(entries[0]?.[1] === current, 'Add a dated CHANGELOG.md section for ' + current)
if (command === 'notes') {
  requireValid(arg === 'v' + current, 'Tag must match v' + current)
  const body = changelog.slice(entries[0].index + entries[0][0].length, entries[1]?.index).trim()
  requireValid(body && !body.includes('TODO'), 'Complete the changelog before tagging')
  console.log(body)
} else if (command === 'prepare') {
  const change = version.split('.').map((n, i) => Number(n) - Number(current.split('.')[i]))
  requireValid(change.find(n => n !== 0) > 0, 'Choose a newer version')
  const code = /versionCode (\d+)/
  requireValid(code.test(files.get(gradle)), 'Missing Android version code')
  files.set(gradle, files.get(gradle).replace(code, (_, n) => 'versionCode ' + (Number(n) + 1)))
  const git = (...args) => execFileSync('git', args, { encoding: 'utf8' }).trim()
  requireValid(!git('status', '--porcelain'), 'Commit pending changes before preparing a release')
  const tag = 'v' + current
  const changes = git('log', '--no-merges', '--format=- %s', tag + '..HEAD') || '- TODO Describe the changes.'
  const date = new Date().toISOString().slice(0, 10)
  const entry = '## ' + version + ' - ' + date + '\n\n' + changes + '\n\n'
  const at = entries[0].index
  files.set('CHANGELOG.md', changelog.slice(0, at) + entry + changelog.slice(at))
  for (const [path, text] of files) writeFileSync(path, text)
  console.log('Review CHANGELOG.md and the version changes before committing and tagging v' + version)
} else {
  throw Error('Use prepare X.Y.Z or notes vX.Y.Z')
}
