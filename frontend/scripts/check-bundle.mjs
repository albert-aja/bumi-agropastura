// Run after `npm run build`. Fails if what loads at start grows past its limits.
import { readFileSync, readdirSync, statSync } from 'node:fs'

const dist = new URL('../dist/', import.meta.url)
const read = (path) => readFileSync(new URL(path, dist))

const SCRIPT_LIMIT = 430_000
const IMAGE_LIMIT = 400_000

const manifest = JSON.parse(read('.vite/manifest.json'))
const start = new Set()
const walk = (key) => {
  if (start.has(key)) return
  start.add(key)
  for (const next of manifest[key].imports ?? []) walk(next)
}
walk('index.html')

const problems = []
let total = 0
for (const key of start) {
  const { file } = manifest[key]
  const body = read(file)
  total += body.length
  if (body.includes('recharts-surface')) problems.push(`${file} loads at start and contains the chart library`)
}
if (total > SCRIPT_LIMIT) problems.push(`scripts loaded at start are ${total} bytes, limit ${SCRIPT_LIMIT}`)

for (const name of readdirSync(new URL('assets/', dist))) {
  if (!/\.(jpe?g|png|webp|avif)$/.test(name)) continue
  const size = statSync(new URL(`assets/${name}`, dist)).size
  if (size > IMAGE_LIMIT) problems.push(`${name} is ${size} bytes, limit ${IMAGE_LIMIT}`)
}

for (const problem of problems) console.error(problem)
if (!problems.length) console.log(`bundle ok: ${total} bytes of script at start`)
process.exit(problems.length ? 1 : 0)
