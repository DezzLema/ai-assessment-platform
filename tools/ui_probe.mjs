// Простейший CDP-пробник: логинится в веб и обходит экраны, собирая текст и ошибки.
// Запуск: node tools/ui_probe.mjs http://localhost:3000 admin@ulstu.ru Admin12345

const base = process.argv[2] || 'http://localhost:3000'
const email = process.argv[3] || 'admin@ulstu.ru'
const password = process.argv[4] || 'Admin12345'

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

const list = await (await fetch('http://127.0.0.1:9222/json/list')).json()
const target = list.find((item) => item.type === 'page')

if (!target) {
  console.error('no page target; запустите Edge с --remote-debugging-port=9222')
  process.exit(1)
}

const ws = new WebSocket(target.webSocketDebuggerUrl)
const pending = new Map()
const errors = []
let nextId = 0

ws.onmessage = (event) => {
  const message = JSON.parse(event.data)

  if (message.id && pending.has(message.id)) {
    const { resolve, reject } = pending.get(message.id)
    pending.delete(message.id)

    if (message.error) reject(new Error(message.error.message))
    else resolve(message.result)

    return
  }

  if (message.method === 'Runtime.exceptionThrown') {
    errors.push('exception: ' + (message.params.exceptionDetails?.text || 'unknown'))
  }

  if (message.method === 'Runtime.consoleAPICalled' && message.params.type === 'error') {
    errors.push('console: ' + message.params.args.map((arg) => arg.value ?? arg.description ?? '').join(' '))
  }
}

await new Promise((resolve) => (ws.onopen = resolve))

function send(method, params = {}) {
  return new Promise((resolve, reject) => {
    const id = ++nextId
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params }))
  })
}

async function evaluate(expression) {
  const result = await send('Runtime.evaluate', {
    expression,
    returnByValue: true,
    awaitPromise: true,
    userGesture: true,
  })

  if (result.exceptionDetails) {
    return { error: result.exceptionDetails.text }
  }

  return result.result.value
}

await send('Runtime.enable')
await send('Page.enable')
await send('Network.enable')
await send('Network.clearBrowserCookies')
await send('Page.navigate', { url: base })
await sleep(4000)

console.log('=== initial ===')
console.log((await evaluate('document.body.innerText')).slice(0, 600))

const submitted = await evaluate(`(() => {
  const emailInput = document.querySelector('input[type="email"]')
  const passwordInput = document.querySelector('input[type="password"]')

  if (!emailInput || !passwordInput) return 'no login form'

  const setValue = (element, value) => {
    element.value = value
    element.dispatchEvent(new Event('input', { bubbles: true }))
    element.dispatchEvent(new Event('change', { bubbles: true }))
  }

  setValue(emailInput, ${JSON.stringify(email)})
  setValue(passwordInput, ${JSON.stringify(password)})

  const form = emailInput.closest('form')
  if (form?.requestSubmit) form.requestSubmit()
  else form?.querySelector('button[type="submit"]')?.click()

  return 'submitted'
})()`)

console.log('login:', submitted)
await sleep(6000)

console.log('=== after login ===')
console.log((await evaluate('document.body.innerText')).slice(0, 900))

const apiStatuses = await evaluate(`(async () => {
  const paths = {
    me: '/api/mobile/me',
    subjects: '/api/mobile/subjects',
    ai: '/api/mobile/ai',
    directions: '/api/mobile/directions',
    stats: '/api/admin/stats',
  }
  const result = {}

  for (const [key, path] of Object.entries(paths)) {
    try {
      const response = await fetch('http://localhost:8000' + path, {
        credentials: 'include',
        headers: { Accept: 'application/json' },
      })
      result[key] = response.status
    } catch (error) {
      result[key] = 'error'
    }
  }

  return result
})()`)

console.log('\n=== api statuses (session) ===')
console.log(JSON.stringify(apiStatuses))

const scenario = process.argv[5] || ''

if (scenario === 'admin-edit') {
  await evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes('Вопросы и ИИ'))
    button?.click()
  })()`)
  await sleep(1500)

  const chosen = await evaluate(`(() => {
    const select = [...document.querySelectorAll('select')]
      .find((item) => [...item.options].some((option) => option.textContent.includes('Демонстрационный предмет')))

    if (!select) return 'no select'

    const option = [...select.options].find((item) => item.textContent.includes('Демонстрационный предмет'))
    select.value = option.value
    select.dispatchEvent(new Event('change', { bubbles: true }))
    return option.value
  })()`)

  console.log('subject select:', chosen)
  await sleep(2500)

  const history = await evaluate(`(() => ({
    present: document.body.innerText.includes('История генерации'),
    rows: [...document.querySelectorAll('.generation-history li')].map((item) => item.textContent.trim()).slice(0, 5),
    kpi: [...document.querySelectorAll('.home-kpi .kpi-value')].map((item) => item.textContent.trim()),
  }))()`)

  console.log('history:', JSON.stringify(history))

  const editClicked = await evaluate(`(() => {
    const item = [...document.querySelectorAll('.admin-item')]
      .find((element) => element.textContent.includes('Пунктов'))

    if (!item) return 'no question item'

    const button = [...item.querySelectorAll('button')]
      .find((element) => element.textContent.trim() === 'Изменить')

    if (!button) return 'no edit button'

    button.click()
    return true
  })()`)

  await sleep(1200)
  const state = await evaluate(`(() => {
    const forms = [...document.querySelectorAll('.subject-form')]
    const form = forms.find((element) => element.querySelector('h3')?.textContent.includes('вопрос'))
      || forms[forms.length - 1]

    return {
      textarea: form?.querySelector('textarea')?.value || '',
      heading: form?.querySelector('h3')?.textContent || '',
      questionText: [...document.querySelectorAll('.admin-item')]
        .find((element) => element.textContent.includes('Пунктов'))
        ?.querySelector('p')?.textContent || '',
    }
  })()`)

  console.log('\n=== admin-edit ===')
  console.log(JSON.stringify({ editClicked, ...state }).slice(0, 1800))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'student-exam') {
  const started = await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')]
      .find((item) => /^(Начать|Продолжить)/.test(item.textContent.trim()))

    if (!button) return false

    button.click()
    return button.textContent.trim()
  })()`)

  console.log('start exam:', started)
  await sleep(4000)

  const text = await evaluate('document.body.innerText')
  console.log('\n=== exam screen ===')
  console.log(String(text).replace(/\n{2,}/g, '\n').slice(0, 1600))

  const controls = await evaluate(`(() => ({
    textarea: Boolean(document.querySelector('#exam-answer')),
    buttons: [...document.querySelectorAll('button')].map((item) => item.textContent.trim()).filter(Boolean).slice(0, 40),
    navCells: document.querySelectorAll('.nav-cell').length,
  }))()`)

  console.log('\n=== exam controls ===')
  console.log(JSON.stringify(controls))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'student-draft') {
  const started = await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')]
      .find((item) => /^(Начать|Продолжить)/.test(item.textContent.trim()))

    if (!button) return false

    button.click()
    return true
  })()`)

  await sleep(3500)

  const typed = await evaluate(`(() => {
    const textarea = document.querySelector('#exam-answer')

    if (!textarea) return 'no textarea'

    textarea.value = 'Черновик ответа 12345'
    textarea.dispatchEvent(new Event('input', { bubbles: true }))

    const key = Object.keys(localStorage).find((item) => item.startsWith('aiplat.exam.drafts.'))

    return { key: key || null, saved: key ? localStorage.getItem(key) : null }
  })()`)

  console.log('started:', started)
  console.log('typed:', JSON.stringify(typed))

  await send('Page.reload')
  await sleep(4500)

  const restored = await evaluate(`(() => {
    const textarea = document.querySelector('#exam-answer')
    return {
      visible: Boolean(document.querySelector('#exam-shell')),
      value: textarea?.value ?? null,
    }
  })()`)

  console.log('after reload:', JSON.stringify(restored))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

const screens = ['Обзор', 'Предметы', 'Вопросы и ИИ', 'Пользователи', 'Результаты', 'Профиль']

for (const screen of screens) {
  const clicked = await evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes(${JSON.stringify(screen)}))

    if (!button) return false

    button.click()
    return true
  })()`)

  await sleep(1200)
  const text = await evaluate('document.body.innerText')

  console.log(`\n=== ${screen} (clicked=${clicked}) ===`)
  console.log(String(text).replace(/\n{2,}/g, '\n').slice(0, 700))

  if (screen === 'Результаты') {
    const cards = await evaluate(`[...document.querySelectorAll('.stats-card h3')].map((item) => item.textContent.trim())`)

    console.log('stats cards:', JSON.stringify(cards))
  }

  if (screen === 'Пользователи') {
    const users = await evaluate(`(() => ({
      search: document.body.innerText.includes('Поиск по ФИО'),
      accounts: document.querySelectorAll('.user-management .item').length,
    }))()`)

    console.log('users screen:', JSON.stringify(users))
  }
}

const detail = await evaluate(`(() => {
  const button = [...document.querySelectorAll('button')]
    .find((item) => item.textContent.trim() === 'Подробнее')

  if (!button) return false

  button.click()
  return true
})()`)

if (detail) {
  await sleep(1500)
  const text = await evaluate('document.body.innerText')

  console.log('\n=== discipline detail ===')
  console.log(String(text).replace(/\n{2,}/g, '\n').slice(0, 1200))
}

if (detail) {
  const html = await evaluate(`(() => {
    const index = document.body.innerHTML.indexOf('Server Error')
    return index === -1 ? '' : document.body.innerHTML.slice(Math.max(0, index - 400), index + 200)
  })()`)

  if (html) {
    console.log('\n=== server error context ===')
    console.log(html)
    console.log('url:', await evaluate('location.href'))
  }
}

console.log('\n=== runtime errors ===')
console.log(errors.length === 0 ? 'none' : errors.join('\n'))

ws.close()
